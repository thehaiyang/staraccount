package com.hy.star

import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.ViewCarousel
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import kotlinx.coroutines.launch
import androidx.compose.runtime.withFrameNanos
import kotlin.math.hypot
import kotlin.math.max

open class MainActivity : FragmentActivity() {

  override fun onCreate(savedInstanceState: Bundle?) {
    // 启动画面: the system splash (Theme.Atlas.Starting) goes as soon as the first frame is drawn; that frame
    // is the logo overlay (Splash.kt) at the same size and place on the same colour, so there is no hand-over jump
    val splash = installSplashScreen()
    if (android.os.Build.VERSION.SDK_INT >= 31) splash.setOnExitAnimationListener { it.remove() }
    super.onCreate(savedInstanceState)
    CrashLog.init(applicationContext)
    // No forced refresh-rate mode: the system's adaptive rate (60/90/120 Hz) is left alone, which saves
    // battery and avoids mode-switch hitches on some ROMs. Smoothness comes from the animations instead.
    Store.init(applicationContext)
    // own card pictures: which are here, and the ones no card points at any more are deleted (only at launch, so 撤销 works)
    CardPics.init(applicationContext, picIds(Store.realData()))
    AppLock.init(applicationContext)
    AppLock.applyRecents(this)
    PwVault.init(applicationContext)
    OtpSync.init(applicationContext)
    Store.flushPw()   // a delete whose 撤销 window was cut short by the app being closed
    Updater.init(applicationContext)
    if (intent?.hasExtra("atlasRoute") == true || intent?.hasExtra("atlasTab") == true) Store.seedDemo()
    IconCache.prewarm(applicationContext)
    Sync.init()
    Store.onSaved = { Sync.schedule() }
    Store.backfillIcons()
    // 2.6: the one-time 应用锁 suggestion takes the place of the weekly 小提示 the time it shows
    Store.scope.launch { kotlinx.coroutines.delay(2500); if (AppLock.blocking || !AppLock.maybeTip(applicationContext)) Store.nudge() }
    if (Store.recovered) Store.scope.launch { kotlinx.coroutines.delay(1000); Store.show("数据文件读取出错，已恢复到上次能打开的版本") }
    // launch extras used by the CI emulator screenshots
    intent?.getStringExtra("atlasTheme")?.let { Store.putTheme(it) }
    val startTab = intent?.getIntExtra("atlasTab", 0) ?: 0
    when (intent?.getStringExtra("atlasRoute")) {
      "picker" -> Store.push(Route.Picker(Store.active?.id))
      "identity" -> Store.active?.let { Store.push(Route.IdentityR(it.id)) }
      "settings" -> Store.push(Route.Settings)
      "new" -> Store.push(Route.NewIdentity("email"))
    }
    // the overlay only on a real cold start: not with the 应用锁 on (lock screen first), not with animations off,
    // not for the CI screenshot launches, not when the activity is recreated
    Splash.star = AppIcon.current(this) != "classic"
    Splash.on = savedInstanceState == null && !AppLock.enabled && !Splash.reduceMotion(this) &&
      intent?.hasExtra("atlasRoute") != true && intent?.hasExtra("atlasTab") != true && intent?.hasExtra("atlasTheme") != true
    enableEdgeToEdge(SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT))
    OtpConvert.appCtx = applicationContext
    setContent { AtlasRoot(startTab) }
  }
  override fun onResume() { super.onResume(); AppLock.onResume(); Sync.runNow(); Store.checkClipboard(applicationContext); PwVault.checkClipboard(); Updater.maybeCheck() }
  // 2.6: with the 应用锁 on, the screen is covered as soon as the app leaves the front (app switcher)
  override fun onPause() { AppLock.onPause(); super.onPause() }
  // 2.5: values shown with the eye are masked again whenever the app leaves the screen
  override fun onStop() { super.onStop(); AppLock.onStop(); Store.remask() }
}

object ThemeFX { var origin = Offset.Zero; var request: ((String) -> Unit)? = null }

@Composable
fun AtlasRoot(startTab: Int) {
  val sysDark = isSystemInDarkTheme()
  val dark = when (Store.theme) { "light" -> false; "system" -> sysDark; else -> true }
  val p = if (dark) DarkPal else LightPal
  val view = androidx.compose.ui.platform.LocalView.current
  LaunchedEffect(dark) {
    val w = (view.context as? android.app.Activity)?.window ?: return@LaunchedEffect
    WindowCompat.getInsetsController(w, view).apply { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark }
  }
  // 启动画面 follows the app's theme from the next launch on (Android 12+); after the splash and any theme-switch
  // reveal are over, since handing it to the system is a configuration change
  LaunchedEffect(Store.theme) {
    kotlinx.coroutines.delay(1200)
    Splash.applyNight(view.context.applicationContext, Store.theme)
  }
  val scheme = if (dark) darkColorScheme(primary = p.accent, background = p.bg, surface = p.glassStrong, surfaceContainerHigh = hex("#2c2c2e"), error = p.red)
               else lightColorScheme(primary = p.accent, background = p.bg, surface = Color.White, surfaceContainerHigh = Color.White, error = p.red)

  // Theme switch like the iOS app: freeze a snapshot, flip the theme underneath, then open a
  // circular hole in the snapshot from the button.
  val layer = rememberGraphicsLayer()
  var snap by remember { mutableStateOf<ImageBitmap?>(null) }
  val reveal = remember { Animatable(0f) }
  val scope = rememberCoroutineScope()
  ThemeFX.request = { t ->
    if (snap == null) scope.launch {
      snap = runCatching { layer.toImageBitmap() }.getOrNull()
      Store.putTheme(t)
      reveal.snapTo(0f)
      reveal.animateTo(1f, tween(550, easing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)))
      snap = null
    }
  }

  MaterialTheme(colorScheme = scheme) {
    CompositionLocalProvider(LocalPal provides p, androidx.compose.material3.LocalContentColor provides p.primary) {
      Box(Modifier.fillMaxSize().background(p.bg)) {
        Box(Modifier.fillMaxSize().drawWithContent { layer.record { this@drawWithContent.drawContent() }; drawLayer(layer) }) {
          Shell(startTab)
        }
        FirstRunTour()
        // 2.4: duplicates (incl. a former Apple login card and its email) are merged only after a yes, asked once
        if (Store.mergeAsk > 0 && !Tour.on && Store.routes.isEmpty() && !AppLock.blocking && !Splash.on) {
          GlassAlertDialog(onDismissRequest = { Store.declineMerge() },
            title = { Text("合并重复的身份") },
            text = { Text("发现 ${Store.mergeAsk} 个重复的身份，合并后关系图更清晰，数据不会丢。") },
            confirmButton = { androidx.compose.material3.TextButton({ Store.mergeDuplicates() }) { Text("合并") } },
            dismissButton = { androidx.compose.material3.TextButton({ Store.declineMerge() }) { Text("暂不") } })
        }
        Store.askPassword?.let { id ->
          if (Store.routes.lastOrNull()?.route !is Route.Picker && !Tour.on && !AppLock.blocking && !Splash.on) {
            GlassAlertDialog(onDismissRequest = { Store.askPassword = null },
              title = { Text("要存这个账号的密码吗？") },
              text = { Text("密码存在这台设备上，导出备份时可以勾选带上，开着加密同步时还会加密同步到你的其他设备。") },
              confirmButton = { androidx.compose.material3.TextButton({ Store.askPassword = null; Store.pwAutoEdit = id; Store.push(Route.AccountR(id)) }) { Text("存密码") } },
              dismissButton = { androidx.compose.material3.TextButton({ Store.askPassword = null }) { Text("跳过") } })
          }
        }
        Store.askPasswords?.let { ids ->
          if (Store.routes.lastOrNull()?.route !is Route.Picker && !Tour.on && !AppLock.blocking && !Splash.on) {
            GlassAlertDialog(onDismissRequest = { Store.askPasswords = null },
              title = { Text("要存这 ${ids.size} 个账号的密码吗？") },
              text = { Text("在一个列表里逐个填写。密码存在这台设备上，导出备份时可以勾选带上，开着加密同步时还会加密同步到你的其他设备。") },
              confirmButton = { androidx.compose.material3.TextButton({ Store.askPasswords = null; Store.push(Route.PwBatch(ids)) }) { Text("存密码") } },
              dismissButton = { androidx.compose.material3.TextButton({ Store.askPasswords = null }) { Text("跳过") } })
          }
        }
        // 检查更新: waits while the lock screen / 操作演示 is up
        UpdateDialog()
        if (!AppLock.blocking && !Splash.on) CrashLogDialog()
        // 2.6 应用锁: the lock screen / app-switcher cover goes over everything (sheets and toasts included)
        LockOverlay()
        // 启动画面: the logo, then it fades into the first screen (≈ 0.6 s, a tap skips the hold); dialogs above wait for it
        LaunchSplash()
        BackHandler(enabled = AppLock.blocking) { (view.context as? android.app.Activity)?.moveTaskToBack(true) }
        snap?.let { img ->
          Canvas(Modifier.fillMaxSize().clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {}) {
            val o = ThemeFX.origin.takeIf { it != Offset.Zero } ?: Offset(size.width / 2, 60f)
            val maxR = hypot(max(o.x, size.width - o.x), max(o.y, size.height - o.y)) + 4
            val r = 0.5f + (maxR - 0.5f) * reveal.value
            clipPath(Path().apply { addOval(Rect(o, r)) }, ClipOp.Difference) { drawImage(img) }
          }
        }
      }
    }
  }
}

/** 卡包 ⇄ 全部 App: the incoming page settles like the iOS spring (fast start, long soft landing) */
private val TabEase = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

@Composable
fun Shell(startTab: Int) {
  var tab by remember { mutableIntStateOf(startTab.coerceIn(0, 3)) }
  val hap = haptics()
  val sheetUp = Store.routes.isNotEmpty()
  val backScale by animateFloatAsState(if (sheetUp) 0.94f else 1f, calm(), label = "back")
  LaunchedEffect(Unit) { Tour.requestTab = { t -> if (t != tab) tab = t } }
  BackHandler(enabled = sheetUp) { Store.pop() }
  // Liquid Glass (Android 12+): the pages are what the tab bar sees through, the whole shell is what sheets see through
  // Before Android 12 no GraphicsLayer is made at all, so the sheets draw exactly as in 2.4 (an Android 11
  // device crashed opening a sheet in 2.5; the backdrop layers are the only new thing on that path).
  val glass = Glass.blur
  val pageBackdrop = if (glass) rememberBackdrop() else null
  val shellBackdrop = if (glass) rememberBackdrop() else null

  Box(Modifier.fillMaxSize()) {
   Box(Modifier.fillMaxSize().then(if (shellBackdrop != null) Modifier.backdropSource(shellBackdrop) else Modifier)) {
    Box(Modifier.fillMaxSize().graphicsLayer { scaleX = backScale; scaleY = backScale }.clip(RoundedCornerShape(if (sheetUp) 28.dp else 0.dp))) {
     Box(Modifier.fillMaxSize().then(if (pageBackdrop != null) Modifier.backdropSource(pageBackdrop) else Modifier)) {
      Glow()
      // 卡包 ⇄ 全部 App ⇄ 关系图: short directional slide + cross-fade. The page you switch to comes in 28dp from the
      // side you came from and fades in (300 ms) while the old one slides the other way and fades out (220 ms; the
      // 关系图 fades out faster, see below);
      // only the two pages' layers move (offset + alpha), the tab bar's glass keeps sampling them as before.
      // Animations off (开发者选项 / 无障碍): switches instantly. As before, a page is composed only while shown.
      val ctx = LocalContext.current
      val still = remember { Splash.reduceMotion(ctx) }
      val slide = with(LocalDensity.current) { 28.dp.roundToPx() }
      AnimatedContent(
        targetState = tab,
        modifier = Modifier.fillMaxSize(),
        transitionSpec = {
          val d = if (targetState > initialState) 1 else -1
          // 关系图 leaving: its saturated identity cards (often scrolled up under the status bar and the top buttons,
          // each with a card-coloured shadow) used to stay near full strength for the first ~100 ms of the 200 ms
          // fade-out while the incoming page was already fading in over them, so the top of 卡包 flashed with the
          // map's cards. The map now drops out quickly (fast-start curve, 120 ms) and still slides as before; the
          // incoming page and every other tab pair are unchanged.
          val out = if (initialState == 3) fadeOut(tween(120, easing = LinearOutSlowInEasing)) else fadeOut(tween(200))
          val move = if (still) EnterTransition.None togetherWith ExitTransition.None
            else (slideInHorizontally(tween(300, easing = TabEase)) { d * slide } + fadeIn(tween(260, easing = LinearOutSlowInEasing))) togetherWith
              (slideOutHorizontally(tween(220, easing = FastOutLinearInEasing)) { -d * slide } + out)
          move using SizeTransform(clip = false)
        },
        label = "tabs",
      ) { k ->
        Box(Modifier.fillMaxSize()) {
          when (k) { 0 -> WalletScreen(); 1 -> OtpScreen(); 2 -> SitesScreen(); else -> MapScreen() }
        }
      }
     }
      TabBar(tab, pageBackdrop, Modifier.align(Alignment.BottomCenter)) { t -> if (t != tab) { tab = t; hap(TICK) } }
    }
   }
    Sheets(shellBackdrop)
    ToastView(Modifier.align(Alignment.TopCenter))
  }
}

@Composable
fun Glow() {
  val c = androidx.compose.animation.animateColorAsState(hex(Store.active?.let { cardHex(it) } ?: "#3a3a3c"), tween(600), label = "glow").value
  val dark = pal.dark
  Canvas(Modifier.fillMaxSize()) {
    drawRect(if (dark) Color.Black else hex("#f2f2f7"))
    val center = Offset(size.width / 2, size.height * 0.18f)
    drawRect(androidx.compose.ui.graphics.Brush.radialGradient(listOf(c.copy(alpha = if (dark) 0.55f else 0.32f), Color.Transparent), center, 420.dp.toPx()))
  }
}

@Composable
fun TabBar(tab: Int, backdrop: Backdrop?, modifier: Modifier, onTab: (Int) -> Unit) {
  val items = listOf(
    Triple("卡包", Icons.Filled.ViewCarousel, 0),
    Triple("验证码", Icons.Filled.Password, 1),
    Triple("全部 App", Icons.Filled.Apps, 2),
    Triple("关系图", Icons.Filled.AccountTree, 3),
  )
  @Composable fun Item(name: String, icon: androidx.compose.ui.graphics.vector.ImageVector, k: Int, m: Modifier) {
    val on = tab == k
    Column(m.clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { onTab(k) },
      horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
      Icon(icon, name, Modifier.size(24.dp), tint = if (on) pal.accent else pal.secondary)
      T(name, 10.5f, FontWeight.Medium, if (on) pal.accent else pal.secondary)
    }
  }
  if (backdrop == null) {
    // before Android 12: the translucent full-width bar as before
    Box(modifier.fillMaxWidth().background(if (pal.dark) Color(0xE6121212) else Color(0xE6F9F9F9))) {
      Box(Modifier.fillMaxWidth().height(0.5.dp).background(pal.stroke))
      Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).height(56.dp)) {
        items.forEach { (name, icon, k) -> Item(name, icon, k, Modifier.weight(1f).fillMaxSize()) }
      }
    }
    return
  }
  // Android 12+: a floating Liquid Glass capsule over the page, with a soft pill under the current tab
  val dark = pal.dark
  val capsule = RoundedCornerShape(50)
  val at by animateFloatAsState(tab.toFloat(), calm(), label = "tabPill")
  val pill = if (dark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.06f)
  Box(modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(start = 18.dp, end = 18.dp, bottom = 6.dp).fillMaxWidth().height(58.dp)
    .shadow(14.dp, capsule, clip = false, ambientColor = Color.Black.copy(alpha = if (dark) 0.6f else 0.22f), spotColor = Color.Black.copy(alpha = if (dark) 0.6f else 0.22f))) {
    GlassBackdrop(listOf(backdrop), capsule, tabGlass(dark), Modifier.matchParentSize())
    Canvas(Modifier.matchParentSize()) {
      val inset = 4.dp.toPx()
      val w = (size.width - inset * 2) / items.size
      drawRoundRect(pill, Offset(inset + w * at, inset), androidx.compose.ui.geometry.Size(w, size.height - inset * 2),
        androidx.compose.ui.geometry.CornerRadius((size.height - inset * 2) / 2))
    }
    Row(Modifier.fillMaxSize().padding(horizontal = 4.dp)) {
      items.forEach { (name, icon, k) -> Item(name, icon, k, Modifier.weight(1f).fillMaxSize()) }
    }
  }
}

// MARK: - sheets (a stack, like a sheet presented over a sheet)

@Composable
fun Sheets(shell: Backdrop?) {
  val items = remember { mutableStateListOf<Entry>() }
  val leaving = remember { mutableStateMapOf<Long, Boolean>() }
  LaunchedEffect(Store.routes) {
    for (e in Store.routes) if (items.none { it.key == e.key }) items.add(e)
    for (e in items) leaving[e.key] = Store.routes.none { it.key == e.key }
  }
  val top = items.lastOrNull { leaving[it.key] != true }?.key
  // each sheet is recorded as a backdrop too, so a sheet over a sheet sees the one below through its glass
  val frames = remember { HashMap<Long, Backdrop>() }
  items.toList().forEachIndexed { i, e ->
    key(e.key) {
      val own = if (shell != null) rememberBackdrop() else null
      if (own != null) frames[e.key] = own
      DisposableEffect(Unit) { onDispose { frames.remove(e.key) } }
      val below = if (shell == null) emptyList() else listOf(shell) + items.take(i).mapNotNull { frames[it.key] }
      SheetFrame(leaving[e.key] == true, covered = top != null && e.key != top && leaving[e.key] != true, own, below, onGone = { items.remove(e); leaving.remove(e.key) }) {
        SheetHost(e.route)
      }
    }
  }
}

private val SheetShape = RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp)

@Composable
fun SheetFrame(leaving: Boolean, covered: Boolean, own: Backdrop?, below: List<Backdrop>, onGone: () -> Unit, content: @Composable () -> Unit) {
  val y = remember { Animatable(1f) }
  var h by remember { mutableStateOf(1f) }
  val scope = rememberCoroutineScope()
  LaunchedEffect(leaving) {
    if (leaving) { y.animateTo(1f, calm(420f)); onGone() }
    else {
      // Let the sheet's first (heaviest) frame compose and draw off-screen before the clock starts,
      // so the slide-up begins from its first position instead of skipping the opening frames.
      if (y.value == 1f) { withFrameNanos { }; withFrameNanos { } }
      y.animateTo(0f, calm(320f))
    }
  }
  val coverScale by animateFloatAsState(if (covered) 0.94f else 1f, calm(), label = "cover")
  // the live glass comes in only once the sheet has settled (a short fade, so there's no pop)
  val settled = y.value == 0f && !y.isRunning
  val glassIn by animateFloatAsState(if (settled) 1f else 0f, if (settled) tween(220) else snap(), label = "glassIn")
  val glass = own != null
  val dark = pal.dark
  Box(Modifier.fillMaxSize().then(if (own != null) Modifier.backdropSource(own) else Modifier)) {
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = (1 - y.value) }.background(Color.Black.copy(alpha = 0.4f))
      .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { Store.pop() })
    BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().padding(top = 10.dp)) {
      h = constraints.maxHeight.toFloat()
      Box(Modifier.fillMaxSize()
        // one layer does the move, the shadow and the rounded clip (no separate shadow + clip layers)
        .graphicsLayer {
          translationY = y.value * h; scaleX = coverScale; scaleY = coverScale; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
          // shadow only once settled: a 20dp shadow under a full-screen rounded layer is re-rasterised on
          // every frame it moves, which cost frames on the slide-up (the dim scrim separates it anyway)
          shadowElevation = if (!glass) 20.dp.toPx() else if (glassIn > 0f) 20.dp.toPx() * glassIn else 0f; shape = SheetShape; clip = true
        }
        .then(if (glass) Modifier else Modifier.background(if (pal.dark) hex("#0b0b0d") else hex("#f2f2f7")))
        .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {}
      ) {
        // Android 12+: the sheet is glass over what is below it (dimmed by its own scrim, as on screen)
        if (glass) GlassBackdrop(below, SheetShape, sheetGlass(dark), Modifier.matchParentSize(),
          over = { drawRect(Color.Black.copy(alpha = 0.4f * (1 - y.value))) }, track = { y.value; coverScale },
          solid = { 1f - glassIn })
        content()
        // drag handle: pull down to dismiss
        Box(Modifier.fillMaxWidth().height(28.dp).pointerInput(Unit) {
          detectVerticalDragGestures(
            onDragEnd = { scope.launch { if (y.value > 0.22f) Store.pop() else y.animateTo(0f, calm()) } },
            onDragCancel = { scope.launch { y.animateTo(0f, calm()) } },
          ) { ch, dy -> ch.consume(); scope.launch { y.snapTo((y.value + dy / h).coerceIn(0f, 1f)) } }
        }, contentAlignment = Alignment.Center) {
          Box(Modifier.size(36.dp, 5.dp).clip(RoundedCornerShape(3.dp)).background(pal.tertiary))
        }
      }
    }
  }
}

@Composable
fun SheetHost(r: Route) {
  when (r) {
    is Route.IdentityR -> IdentityDetail(r.id)
    is Route.AccountR -> AccountDetail(r.id)
    is Route.NewIdentity -> IdentityForm(null, r.type, COLORS[Store.data.identities.size % COLORS.size], r.via)
    is Route.EditIdentity -> IdentityForm(Store.identity(r.id), "email", COLORS[0])
    is Route.EditAccount -> Store.account(r.id)?.let { AccountForm(it) }
    is Route.Picker -> PickerSheet(r.preset)
    Route.Settings -> SettingsSheet()
    Route.Share -> ShareSheet()
    Route.Categories -> CategoriesPage(null)
    is Route.PwBatch -> PwBatchSheet(r.ids)
    is Route.OtpR -> OtpDetail(r.id)
    is Route.NewOtp -> OtpForm(null)
    is Route.EditOtp -> Store.otp(r.id)?.let { OtpForm(it) }
    is Route.AddOtp -> AddOtpSheet()
    is Route.NewOtpFrom -> OtpForm(null, r.otp)
    is Route.ImportOtp -> OtpImportSheet()
  }
}

@Composable
fun ToastView(modifier: Modifier) {
  val t = Store.toast
  val hap = haptics()
  LaunchedEffect(t?.id) { if (t != null) hap(CONFIRM) }
  AnimatedVisibility(t != null, modifier.windowInsetsPadding(WindowInsets.statusBars).padding(horizontal = 14.dp, vertical = 6.dp),
    enter = slideInVertically(calm()) { -it } + fadeIn(), exit = slideOutVertically(calm()) { -it } + fadeOut()) {
    val last = remember { mutableStateOf(t) }
    if (t != null) last.value = t
    val cur = last.value ?: return@AnimatedVisibility
    Row(
      Modifier.fillMaxWidth().shadow(20.dp, RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp))
        .background(if (pal.dark) hex("#2c2c2e") else Color.White)
        .then(if (cur.tap) Modifier.clickable { Store.toastAction?.invoke(); Store.toast = null } else Modifier)
        .padding(horizontal = 14.dp, vertical = 11.dp)
        .pointerInput(Unit) { detectVerticalDragGestures { _, dy -> if (dy < -10) Store.toast = null } },
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Image(painterResource(R.mipmap.ic_launcher_flat), null, Modifier.size(38.dp).clip(RoundedCornerShape(9.dp)))
      Spacer(Modifier.width(12.dp))
      Column(Modifier.weight(1f)) {
        T("星流账号", 13f, FontWeight.SemiBold, pal.secondary)
        T(cur.text, 15f, FontWeight.SemiBold)
      }
      cur.action?.let { a ->
        Text(a, Modifier.clickable { Store.toastAction?.invoke(); Store.toast = null }.padding(8.dp), color = pal.accent, fontWeight = FontWeight.SemiBold)
      }
    }
  }
}

/** 经典 icon: the same app, launched by the .LauncherClassic alias, with the old 星图 artwork on its system launch
 *  screen (Theme.Atlas.Starting.Classic in the manifest); an activity-alias cannot carry its own splash theme. */
class ClassicActivity : MainActivity()
