package com.hy.star

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.shape.CircleShape
import android.os.SystemClock
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private fun ease(t: Float) = FastOutSlowInEasing.transform(t.coerceIn(0f, 1f))

/** Identities on the left, apps on the right, joined by threads in the identity's colour. */
@Composable
fun MapScreen() {
  var focus by remember { mutableStateOf<String?>(null) }
  // 只看它: a double tap on a card shows only that card and its Apps (the focus), from the top
  var zoom by remember { mutableStateOf(false) }
  // the last tap on a card, so a second tap on it within DBL upgrades to zoom (the first one has already acted)
  var lastTap by remember { mutableStateOf<Pair<String, Long>?>(null) }
  // in zoom, a single tap on the card opens it a moment later, unless a second tap (back out) cancels it
  var pendingOpen by remember { mutableStateOf<Job?>(null) }
  val scope = rememberCoroutineScope()
  val scroll = rememberScrollState()
  val DBL = 320L
  val hap = haptics()
  // 减弱动态效果 (animator duration scale 0): jumps instead of glides
  val ctx = LocalContext.current
  val still = remember { Splash.reduceMotion(ctx) }
  // every visit replays the build-up: cards settle in, then threads draw from the cards to the apps
  val clock = remember { Animatable(0f) }
  LaunchedEffect(Unit) { clock.animateTo(3.2f, tween(3200, easing = LinearEasing)) }
  LaunchedEffect(Store.demoFocus) { Store.demoFocus?.let { focus = if (it == "none") null else it; zoom = false } }
  LaunchedEffect(focus) { if (focus != null) hap(TICK) }
  // the zoomed view starts at the top of the map: bring it into view when the page is scrolled past it
  LaunchedEffect(zoom) { if (zoom) { hap(TICK); if (still) scroll.scrollTo(0) else scroll.animateScrollTo(0) } }

  val all = Store.data.identities
  // everything the map draws comes from the data as it is now: a delete (from this map's detail sheet or anywhere
  // else) drops the node, its threads and the counts in the same frame
  val model = remember(Store.data) { MapModel(Store.data) }
  val ids = model.ids; val members = model.members; val apps = model.apps
  fun inNode(a: Account, n: String) = model.inNode(a, n)
  // the focus never outlives its node (deleting the focused card used to leave every node dimmed)
  val f = model.resolve(focus)
  LaunchedEffect(model) { if (focus != f) focus = f; if (f == null || f.startsWith(MapModel.APP)) zoom = false }
  val zoomed = zoom && f != null && !f.startsWith(MapModel.APP)
  // a picked card (one tap or 只看它) brings the map back to its top, where the card, its Apps and 详情 now are
  // (a picked App too: it and the cards it is threaded to are at the top now)
  LaunchedEffect(f) { if (f != null) { if (still) scroll.scrollTo(0) else scroll.animateScrollTo(0) } }
  val cardH = 64f; val cardGap = 12f; val appH = 46f; val appGap = 8f; val groupGap = 30f
  fun appY(j: Int) = j * (appH + appGap) + 22f
  // where every node goes for the focus: none / an App → as laid out; a card → it at the very top of the left
  // column and its Apps at the top of the right one, the rest dimmed below in their order (one tap, short threads);
  // a card in 只看它 → only it and its Apps, from the top
  val k0 = f?.let { id -> ids.indexOfFirst { it.id == id } } ?: -1
  // a picked App: it at the top of the right column, the cards it is threaded to at the top of the left one
  val pickedApp = model.focusedApp(f)
  val j0 = pickedApp?.let { a -> apps.indexOfFirst { it.id == a.id } } ?: -1
  val leftCol = if (pickedApp != null) model.left(model.cardsOf(pickedApp), cardH, cardGap, groupGap) else model.left(k0, cardH, cardGap, groupGap)
  val homeLabels = remember(model) { model.left(-1, cardH, cardGap, groupGap).labelY }
  val fullHeight = maxOf(leftCol.height, appY(maxOf(apps.size - 1, 0)) + appH) + 10f
  val linkedTo = if (k0 >= 0) apps.map { inNode(it, f!!) } else emptyList()
  val cardAt = leftCol.y
  val rowOf = IntArray(apps.size) { it }
  if (k0 >= 0 && !zoomed) model.arrange(linkedTo).forEachIndexed { row, j -> rowOf[j] = row }
  if (j0 >= 0) model.arrange(apps.indices.map { it == j0 }).forEachIndexed { row, j -> rowOf[j] = row }
  if (k0 >= 0 && zoomed) { var row = 0; apps.indices.forEach { j -> if (linkedTo[j]) rowOf[j] = row++ } }
  val hiddenCard = { k: Int -> zoomed && k != k0 }
  val hiddenApp = { j: Int -> zoomed && !linkedTo[j] }
  val height = if (zoomed) maxOf(22f + cardH, 22f + linkedTo.count { it } * (appH + appGap) - appGap, 120f) + 10f else fullHeight

  // one tap on a card acts at once (pick it, or put it back); a second tap on the same card within DBL upgrades to
  // 只看它. In that view a double tap goes back and a single tap opens the card.
  fun tapCard(id: String) {
    val now = SystemClock.uptimeMillis()
    val twice = lastTap?.let { it.first == id && now - it.second < DBL } ?: false
    lastTap = if (twice) null else id to now
    pendingOpen?.cancel(); pendingOpen = null
    if (zoom) {
      if (twice) zoom = false
      else pendingOpen = scope.launch { delay(DBL); if (zoom && focus == id) Store.push(Route.IdentityR(id)) }
      return
    }
    if (twice) { focus = id; zoom = true } else focus = if (f == id) null else id
  }
  // 详情 at the top: the picked / focused card's details at once (no wait for a second tap)
  fun openCard() {
    lastTap = null; pendingOpen?.cancel(); pendingOpen = null
    if (k0 >= 0) Store.push(Route.IdentityR(ids[k0].id))
  }
  // empty space (or 关闭): out of 只看它 first, then off the picked card
  fun tapBlank() {
    lastTap = null; pendingOpen?.cancel(); pendingOpen = null
    if (zoom) zoom = false else focus = null
  }

  Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
    TopButtons()
    LargeTitle("关系图")
    if (all.isEmpty()) {
      T("添加邮箱或手机号后，这里会画出它们和网站之间的关系。", 15f, color = pal.secondary, modifier = Modifier.padding(40.dp))
    } else BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 120.dp).height(height.dp)
      .clickable(remember { MutableInteractionSource() }, null) { tapBlank() }) {
      val width = maxWidth.value
      val L = minOf(160f, width * 0.42f); val rx = width - 16f - width * 0.4f
      val t = clock.value
      // one focus: an identity node keeps its Apps lit; an App ("a:<id>") keeps the cards it is threaded to lit
      val app = model.focusedApp(f)
      val linked = if (app != null) setOf(app.id) else apps.filter { a -> f?.let { inNode(a, it) } ?: true }.map { it.id }.toSet()
      val lit = app?.let { a -> ids.filter { inNode(a, it.id) }.map { it.id }.toSet() } ?: emptySet()
      val appIndex = apps.withIndex().associate { it.value.id to it.index }

      // threads
      val focusAlpha = ids.associate { i -> i.id to key(i.id) { animateFloatAsState(if (f == null || f == i.id || i.id in lit) 1f else 0.1f, calm(), label = "f").value } }
      // every node glides to its row with the same spring, and the threads are drawn to where the nodes are now
      val cardY = ids.mapIndexed { k, i -> key(i.id) { animateFloatAsState(cardAt[k], calm(), label = "cy").value } }
      val appYs = apps.mapIndexed { j, a -> key(a.id) { animateFloatAsState(appY(rowOf[j]), calm(), label = "ay").value } }
      val cardOn = ids.mapIndexed { k, i -> key(i.id) { animateFloatAsState(if (hiddenCard(k)) 0f else 1f, calm(), label = "co").value } }
      val appOn = apps.mapIndexed { j, a -> key(a.id) { animateFloatAsState(if (hiddenApp(j)) 0f else 1f, calm(), label = "ao").value } }
      val cols = ids.associate { it.id to cardColor(it) }
      Canvas(Modifier.fillMaxSize()) {
        val pm = PathMeasure()
        ids.forEachIndexed { k, i ->
          val y0 = (cardY[k] + cardH / 2).dp.toPx()
          val col = cols[i.id] ?: hex(i.color)
          // only App ↔ identity threads: a 微信 / QQ binding is a tag on its node, not a line
          apps.filter { inNode(it, i.id) }.forEach { a ->
            val j = appIndex[a.id] ?: return@forEach
            val p = ease((t - (0.18f + k * 0.07f + j * 0.012f)) / 0.75f)
            if (p <= 0f) return@forEach
            // 只看它 hides every thread that isn't the card's own
            val shown = minOf(cardOn[k], appOn[j])
            if (shown <= 0.01f) return@forEach
            val full = Path().thread(Offset((16 + L).dp.toPx(), y0), Offset(rx.dp.toPx(), (appYs[j] + appH / 2).dp.toPx()))
            pm.setPath(full, false)
            val seg = Path(); pm.getSegment(0f, pm.length * p, seg, true)
            // an App focus lights only the threads into that App, not every thread of the cards it touches
            val on = f == null || f == i.id || app?.id == a.id
            val dimmed = if (app != null) (if (on) 1f else 0.1f) else focusAlpha[i.id] ?: 1f
            drawPath(seg, col.copy(alpha = 0.75f * dimmed * shown), style = Stroke((if (on && f != null) 2f else 1.3f).dp.toPx(), cap = StrokeCap.Round))
          }
        }
      }

      // group labels above each group's first card (with a card picked: the rest's groups, below it);
      // 只看它 keeps none of them, only the picked card's own name at the top
      val names = listOf("邮箱", "手机号", loginGroupName(Store.data))
      names.forEachIndexed { g, name ->
        val home = homeLabels[g]
        if (home != null) key("g$g") {
          val at = leftCol.labelY[g]
          val y by animateFloatAsState(at ?: home, calm(), label = "gy")
          val a by animateFloatAsState(if (zoomed || at == null) 0f else 1f, calm(), label = "ga")
          T(name, 12f, FontWeight.SemiBold, pal.secondary, Modifier.offset(18.dp, y.dp).graphicsLayer { alpha = a })
        }
      }
      // the picked card's group name, above it at the top (kept while it fades out)
      val pinName = remember { IntArray(1) }
      leftCol.pinGroup?.let { pinName[0] = it }
      key("pin") {
        val a by animateFloatAsState(if (leftCol.pinGroup != null) 1f else 0f, calm(), label = "pa")
        if (a > 0.01f) T(names[pinName[0]], 12f, FontWeight.SemiBold, pal.secondary, Modifier.offset(18.dp, 0.dp).graphicsLayer { alpha = a })
      }

      // top right: 详情 while a card is picked (one tap or 只看它), and in 只看它 also 关闭, the way back
      Row(Modifier.align(Alignment.TopEnd).padding(end = 16.dp).offset(y = (-8).dp), verticalAlignment = Alignment.CenterVertically) {
        AnimatedVisibility(k0 >= 0, enter = fadeIn(calm()) + scaleIn(calm(), initialScale = 0.9f), exit = fadeOut(calm()) + scaleOut(calm(), targetScale = 0.9f)) {
          TopPill(Icons.Filled.Info, "详情", "打开这张卡的详情") { openCard() }
        }
        AnimatedVisibility(zoomed, enter = fadeIn(calm()) + expandHorizontally(calm(), Alignment.Start), exit = fadeOut(calm()) + shrinkHorizontally(calm(), Alignment.Start)) {
          Row { Spacer(Modifier.width(8.dp)); TopPill(Icons.Filled.Close, "关闭", "返回完整关系图") { tapBlank() } }
        }
      }

      // keyed by id: a node's animation / press state stays with that node when one above it is deleted
      ids.forEachIndexed { k, i -> key(i.id) {
        val p = ease((t - k * 0.05f) / 0.5f)
        val sel by animateFloatAsState(if (f == i.id) 1.04f else 1f, calm(), label = "sel")
        val dim by animateFloatAsState(if (f == null || f == i.id || i.id in lit) 1f else 0.4f, calm(), label = "dim")
        val on = cardOn[k]
        Box(Modifier.offset((16 - 26 * (1 - p)).dp, cardY[k].dp).graphicsLayer {
          alpha = p * dim * on; val s = (0.92f + 0.08f * p) * sel * (0.94f + 0.06f * on); scaleX = s; scaleY = s
        }.press(enabled = !hiddenCard(k)) { tapCard(i.id) }) { MiniCard(i, L.dp, cardH.dp, members[i.id] ?: listOf(i.id)) }
      } }
      apps.forEachIndexed { j, a -> key(a.id) {
        val p = ease((t - (0.1f + j * 0.02f)) / 0.5f)
        val dim by animateFloatAsState(if (a.id in linked) 1f else 0.3f, calm(), label = "adim")
        val sel by animateFloatAsState(if (f == MapModel.APP + a.id) 1.04f else 1f, calm(), label = "asel")
        val on = appOn[j]
        // like a card: the first tap focuses the App, a second tap on the focused one opens it (in 只看它: opens at once)
        Row(Modifier.offset((rx + 18 * (1 - p) + 12 * (1 - on)).dp, appYs[j].dp).graphicsLayer { alpha = p * dim * on; scaleX = sel; scaleY = sel }
          .width((width - 16 - rx).dp).height(appH.dp).press(enabled = !hiddenApp(j)) {
            lastTap = null; pendingOpen?.cancel(); pendingOpen = null
            if (zoomed || f == MapModel.APP + a.id) Store.push(Route.AccountR(a.id)) else focus = MapModel.APP + a.id
          }
          .clip(RoundedCornerShape(14.dp)).background(pal.glass).padding(horizontal = 8.dp),
          verticalAlignment = Alignment.CenterVertically) {
          AppIcon(a, 30.dp); Spacer(Modifier.width(8.dp))
          T(a.handle?.let { Store.handleText(it) } ?: a.name, 13f, FontWeight.Medium, lines = 1)
        }
      } }
    }
  }
}

/** the 关系图's small top-right buttons (详情 / 关闭): one style */
@Composable
private fun TopPill(icon: ImageVector, text: String, desc: String, onClick: () -> Unit) {
  Row(Modifier.clip(CircleShape).background(pal.secondary.copy(alpha = 0.16f)).press(onClick = onClick)
    .height(30.dp).padding(start = 9.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, desc, Modifier.size(14.dp), tint = pal.secondary)
    Spacer(Modifier.width(4.dp)); T(text, 13f, FontWeight.SemiBold, pal.secondary)
  }
}

@Composable
fun MiniCard(i: Identity, w: Dp, h: Dp, group: List<String> = listOf(i.id)) {
  val n = Store.data.accounts.count { a -> a.identityIds.any { it in group } }
  val apple = group.any { Store.identity(it)?.isAppleID == true }
  val tag = bindTags(Store.bindsOf(i))
  val c = cardColor(i)
  Column(Modifier.size(w, h).shadow(10.dp, CardShape(i.isPhone), ambientColor = c, spotColor = c).skin(cardHex(i), CardShape(i.isPhone)).padding(horizontal = 11.dp),
    verticalArrangement = Arrangement.Center) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.graphicsLayer { alpha = 0.85f }) {
      if (i.isESim) T("eSIM", 9f, FontWeight.Bold, Color.White, lines = 1)
      else if (i.isLogin) LoginGlyph(i, 13.dp)
      else Icon(kindIcon(i), null, Modifier.size(12.dp), tint = Color.White)
      Spacer(Modifier.width(5.dp)); T("$n", 13f, FontWeight.Bold, Color.White)
      if (apple) { Spacer(Modifier.width(5.dp)); AppleGlyph(11.dp, Color.White) }
      if (tag.isNotEmpty()) {
        Spacer(Modifier.width(5.dp))
        T(tag, 9.5f, FontWeight.SemiBold, Color.White, Modifier.clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = 0.22f)).padding(horizontal = 4.dp, vertical = 1.dp), lines = 1)
      }
    }
    T(Store.title(i), 14f, FontWeight.SemiBold, Color.White, lines = 1)
    if (i.label.isNotEmpty() || i.isLogin) T(Store.display(i), 11f, color = Color.White.copy(alpha = 0.75f), lines = 1)
  }
}
