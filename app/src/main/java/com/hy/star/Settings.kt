package com.hy.star

import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.zIndex
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.PlaylistRemove
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.PersonOff
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.roundToInt

@Composable
fun SettingRow(icon: ImageVector?, title: String, color: Color? = null, trailing: (@Composable () -> Unit)? = null, chevron: Boolean = false, onClick: (() -> Unit)? = null) {
  Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.press(1f, onClick = onClick) else Modifier).padding(horizontal = 16.dp, vertical = 13.dp),
    verticalAlignment = Alignment.CenterVertically) {
    if (icon != null) { Icon(icon, null, Modifier.size(22.dp), tint = color ?: pal.accent); Spacer(Modifier.width(14.dp)) }
    T(title, 17f, color = color ?: pal.primary, modifier = Modifier.weight(1f))
    trailing?.invoke()
    if (chevron) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = pal.tertiary)
  }
}

fun syncStatus(): String = when (Sync.state) {
  "off" -> "未开启"; "syncing" -> "同步中…"; "error" -> "出错了"
  else -> if (Sync.at > 0) "已同步 " + DateUtils.getRelativeTimeSpanString(Sync.at.toLong(), System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS) else "已开启"
}

@Composable
fun SettingsSheet() {
  var page by remember { mutableStateOf("main") }
  AnimatedContent(page, transitionSpec = {
    if (targetState != "main") (slideInHorizontally(calm()) { it } + fadeIn()) togetherWith (slideOutHorizontally(calm()) { -it / 3 } + fadeOut())
    else (slideInHorizontally(calm()) { -it / 3 } + fadeIn()) togetherWith (slideOutHorizontally(calm()) { it } + fadeOut())
  }, label = "settings") { p ->
    when (p) {
      "sync" -> SyncPage { page = "main" }
      "order" -> OrderPage { page = "main" }
      "cats" -> CategoriesPage { page = "main" }
      "update" -> UpdatePage { page = "main" }
      "about" -> AboutPage({ page = "main" }, { page = "license" })
      "license" -> LicensePage { page = "about" }
      else -> SettingsMain { page = it }
    }
  }
}

@Composable
fun SettingsMain(go: (String) -> Unit) {
  val ctx = LocalContext.current
  var askWipe by remember { mutableStateOf(false) }
  var themeMenu by remember { mutableStateOf(false) }
  var iconMenu by remember { mutableStateOf(false) }
  var appIcon by remember { mutableStateOf(AppIcon.current(ctx)) }
  val act = ctx.fragmentActivity()
  // 2.6: what 导出 writes (encrypted or plain) is made first, then the file picker saves exactly that
  var pendingExport by remember { mutableStateOf<String?>(null) }
  var askExport by remember { mutableStateOf(false) }
  // 2.11: how many passwords the last export could not read (the user cancelled a check), reported after writing
  var exportSkipped by remember { mutableStateOf(0) }
  val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
    val text = pendingExport; pendingExport = null
    if (uri != null && text != null) runCatching { ctx.contentResolver.openOutputStream(uri)!!.use { it.write(text.toByteArray(Charsets.UTF_8)) } }
      .onSuccess { Store.show(if (exportSkipped > 0) "备份已导出（$exportSkipped 个密码未验证，没写进去）" else "备份已导出") }
      .onFailure { Store.show("导出失败") }
  }
  var pendingImport by remember { mutableStateOf<String?>(null) }
  var encImport by remember { mutableStateOf<String?>(null) }
  var relockMenu by remember { mutableStateOf(false) }
  // a plain backup (as read from the file, or just decrypted) goes down the existing import path
  val importPlain: (String) -> Unit = { text ->
    when {
      Store.readBackup(text) == null -> Store.show("这不是星流账号的备份文件")
      // replacing what is there is asked first; the old data is kept as a restore point either way
      Store.data.identities.isNotEmpty() || Store.data.accounts.isNotEmpty() -> pendingImport = text
      Store.importBackup(text) -> Store.popAll()
    }
  }
  var askDemo by remember { mutableStateOf(false) }
  var askRestore by remember { mutableStateOf(false) }
  val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) {
      val text = runCatching { ctx.contentResolver.openInputStream(uri)!!.use { String(it.readBytes(), Charsets.UTF_8) } }.getOrNull()
      when {
        text == null -> Store.show("这不是星流账号的备份文件")
        BackupCrypto.isEnvelope(text) -> encImport = text   // 2.6: password-protected backup
        else -> importPlain(text)
      }
    }
  }
  Column {
    SheetBar(null, "设置", "完成") { Store.pop() }
    FormScroll {
      FormGroup {
        SettingRow(Icons.Outlined.Cloud, "加密同步", trailing = { T(syncStatus(), 14f, color = pal.secondary) }, chevron = true) { go("sync") }
      }
      FormGroup {
        // 2.6: with the 应用锁 on, showing every value (turning this off) asks for authentication first
        val setMask: (Boolean) -> Unit = { v -> if (v) Store.putMask(true) else AppLock.reveal(act) { Store.putMask(false) } }
        SettingRow(Icons.Outlined.VisibilityOff, "默认隐藏账号", trailing = {
          Switch(Store.maskValues, { setMask(it) }, colors = SwitchDefaults.colors(checkedTrackColor = hex("#34c759"), checkedThumbColor = Color.White, checkedBorderColor = Color.Transparent))
        }) { setMask(!Store.maskValues) }
        Divider()
        SettingRow(Icons.Outlined.PersonOff, "隐藏用户名", trailing = {
          Switch(Store.hideNames, { Store.putHideNames(it) }, colors = SwitchDefaults.colors(checkedTrackColor = hex("#34c759"), checkedThumbColor = Color.White, checkedBorderColor = Color.Transparent))
        }) { Store.putHideNames(!Store.hideNames) }
        Divider()
        Box {
          SettingRow(Icons.Outlined.Contrast, "外观", trailing = { T(mapOf("dark" to "深色", "light" to "浅色", "system" to "跟随系统")[Store.theme] ?: "深色", 17f, color = pal.secondary) }) { themeMenu = true }
          DropdownMenu(themeMenu, { themeMenu = false }, Modifier.align(Alignment.TopEnd)) {
            listOf("dark" to "深色", "light" to "浅色", "system" to "跟随系统").forEach { (k, n) ->
              DropdownMenuItem({ Text(n) }, { themeMenu = false; Store.putTheme(k) })
            }
          }
        }
        Divider()
        // 2.7 可更换图标 (launcher may take a few seconds to redraw the home-screen icon)
        Box {
          SettingRow(Icons.Outlined.Apps, "App 图标", trailing = { T(AppIcon.options.toMap()[appIcon] ?: "星轨", 17f, color = pal.secondary) }) { iconMenu = true }
          DropdownMenu(iconMenu, { iconMenu = false }, Modifier.align(Alignment.TopEnd)) {
            AppIcon.options.forEach { (k, n) ->
              DropdownMenuItem({ Text(n) }, { iconMenu = false; AppIcon.set(ctx, k); appIcon = AppIcon.current(ctx) })
            }
          }
        }
        Divider()
        SettingRow(Icons.Outlined.SwapVert, "调整卡片顺序", chevron = true) { go("order") }
        Divider()
        SettingRow(Icons.Outlined.Folder, "分类管理", chevron = true) { go("cats") }
        Divider()
        SettingRow(Icons.Outlined.School, "操作演示", chevron = true) { Tour.start(firstRun = false) }
      }
      // 2.6 应用锁
      val lockOK = remember(AppLock.resumeTick) { AppLock.available(ctx) }
      FormGroup(footer = if (!lockOK) "请先在系统设置中设置锁屏密码" else "打开星流账号、或离开后再回来时，要验证指纹、面部或锁屏密码。开启后，查看完整账号也要先验证。") {
        SettingRow(Icons.Outlined.Lock, "应用锁", color = if (lockOK || AppLock.enabled) null else pal.tertiary, trailing = {
          Switch(AppLock.enabled, { on -> act?.let { AppLock.setEnabled(it, on) } }, enabled = lockOK || AppLock.enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = hex("#34c759"), checkedThumbColor = Color.White, checkedBorderColor = Color.Transparent))
        }) { if (lockOK || AppLock.enabled) act?.let { AppLock.setEnabled(it, !AppLock.enabled) } }
        if (AppLock.enabled) {
          Divider()
          Box {
            SettingRow(Icons.Outlined.Timer, "重新锁定", trailing = { T(AppLock.relockLabel(), 17f, color = pal.secondary) }) { relockMenu = true }
            DropdownMenu(relockMenu, { relockMenu = false }, Modifier.align(Alignment.TopEnd)) {
              AppLock.RELOCK.forEach { (sec, n) -> DropdownMenuItem({ Text(if (sec == 0) "立即" else "离开 $n 后") }, { relockMenu = false; AppLock.setRelock(sec) }) }
            }
          }
        }
      }
      FormGroup(footer = "生成一张卡片图片：有哪些 App、各用哪个身份。默认不显示任何邮箱和号码。") {
        SettingRow(Icons.Outlined.Share, "分享我的星图", chevron = true) { Store.push(Route.Share) }
      }
      FormGroup(footer = "备份是 JSON 文件，和网页版、iOS 版通用。" + when {
        Store.hasDemo -> ""
        Sync.on -> "开着同步时不能载入示例。"
        Demo.hasReal(Store.data) -> "已经有自己的数据时不能载入示例，免得和真实数据混在一起。"
        else -> ""
      }) {
        // 2.6: exporting always asks for the screen lock first (when the device has one), then for a password
        SettingRow(Icons.Outlined.Upload, "导出备份") { act?.let { AppLock.require(it, "导出备份") { askExport = true } } }
        Divider()
        SettingRow(Icons.Outlined.Download, "导入备份") { AppLock.expectReturn(); importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
        if (Store.hasDemo) {
          Divider()
          SettingRow(Icons.Outlined.PlaylistRemove, "清除示例数据", color = pal.red) { Store.clearDemo() }
        } else {
          Divider()
          val ok = Store.canLoadDemo
          SettingRow(Icons.Outlined.PlaylistAdd, "载入示例", color = if (ok) null else pal.tertiary) { if (ok) askDemo = true }
        }
        Store.restoreTitle()?.let { t ->
          Divider()
          SettingRow(Icons.Outlined.Restore, t, trailing = {
            T(java.text.SimpleDateFormat("M月d日 HH:mm", java.util.Locale.CHINA).format(java.util.Date(Store.restoreAt)), 13f, color = pal.secondary)
          }) { askRestore = true }
        }
      }
      FormGroup(footer = "更新从 GitHub Releases 下载，直接覆盖安装，数据不会丢失。") {
        val uri = LocalUriHandler.current
        // 2.13: 当前版本号的标签挂在「软件更新」这一行上
        SettingRow(Icons.Outlined.Update, "软件更新", trailing = { T("当前 " + Updater.installed, 14f, color = pal.secondary) }, chevron = true) { go("update") }
        Divider()
        SettingRow(Icons.Outlined.Info, "关于", chevron = true) { go("about") }
        Divider()
        SettingRow(Icons.Outlined.Code, "GitHub 仓库", chevron = true) {
          runCatching { uri.openUri(UpdateInfo.REPO_URL) }
        }
      }
      FormGroup {
        SettingRow(Icons.Outlined.DeleteOutline, "清空全部数据", color = pal.red) { askWipe = true }
      }
      Column(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        T("星流账号", 15f, FontWeight.SemiBold)
        T("密码存本机系统钥匙串，可随备份导出，开同步时端到端加密同步 · 数据只在本机和你自己的 WebDAV 空间", 12f, color = pal.secondary, modifier = Modifier.padding(top = 6.dp), align = TextAlign.Center)
      }
    }
  }
  if (askWipe) Confirm("清空全部数据？",
    if (Sync.on) "所有邮箱、手机号、网站记录和验证码都会删除，开了同步的其他设备也会一起清空；这台设备上保存的密码也会删除。建议先导出备份。" else "所有邮箱、手机号、网站记录、验证码和这台设备上保存的密码都会删除。建议先导出备份。",
    "清空全部数据", { askWipe = false }) {
    Store.saveRestorePoint("wipe")
    PwSync.wipe(PwVault.allIds(), Sync.on)   // with sync on, the passwords go on the other devices too
    PwVault.deleteAll()   // 本机保存的密码 too (they were never in the restore point)
    // 验证码: dropping the list makes save() write otpDeleted tombstones for them, so 撤销 and the
    // 同步-on的其他设备 behave exactly like identities / sites (see Store.save)
    Store.mutate("已清空") { it.copy(identities = emptyList(), accounts = emptyList(), otp = emptyList()) }
    Store.setKind(Store.kind); Store.pop()
  }
  pendingImport?.let { text ->
    val otpN = Store.backupOtpCount(text)
    val pwN = Store.backupPwCount(text)
    Confirm("导入备份？", "导入会替换现在的 ${Store.data.identities.size} 个身份、${Store.data.accounts.size} 个网站与 App" +
      (otpN?.let { "、$it 个验证码" } ?: "") +
      (pwN?.let { "并恢复 $it 个密码" } ?: "") +
      "。替换前的数据会先存一份，可以在设置里恢复。", "导入", { pendingImport = null }) {
      if (Store.importBackup(text)) Store.popAll() else Store.show("这不是星流账号的备份文件")
    }
  }
  if (askExport) ExportDialog({ askExport = false }) { text, skipped ->
    askExport = false; pendingExport = text; exportSkipped = skipped
    AppLock.expectReturn(); exporter.launch("账号备份-${LocalDate.now()}.json")
  }
  encImport?.let { env -> BackupPasswordDialog(env, { encImport = null }) { plain -> encImport = null; importPlain(plain) } }
  if (askDemo) Confirm("载入示例数据？", "会加入几个虚构的邮箱、手机号和 App，都带示例标记，「清除示例数据」只会删掉它们。", "载入", { askDemo = false }) {
    Store.loadDemo(); Store.pop()
  }
  if (askRestore) Confirm(Store.restoreTitle() ?: "恢复数据", "会把数据换回那时的样子。现在的数据也会先存一份，可以再换回来。", "恢复", { askRestore = false }) {
    Store.restore(); Store.pop()
  }
}

/** Long-press a row and drag it; the first card in each group shows first in the wallet. */
@Composable
fun OrderPage(back: () -> Unit) {
  Column {
    SheetBar("设置", "卡片顺序", null, onLeft = back, leftIcon = true)
    FormScroll {
      // the hint goes under the last group that has cards
      val last = listOf("login", "phone", "email").firstOrNull { t -> Store.data.identities.any { it.type == t } }
      val hint = "长按拖动排序，排在第一位的卡会在卡包里最先出现。"
      OrderGroup("email", "邮箱", if (last == "email") hint else null)
      OrderGroup("phone", "手机号", if (last == "phone") hint else null)
      OrderGroup("login", loginGroupName(Store.data), if (last == "login") hint else null)
    }
  }
}

@Composable
fun OrderGroup(type: String, title: String, footer: String?) {
  val list = Store.data.identities.filter { it.type == type }
  if (list.isEmpty()) return
  val hap = haptics()
  val scope = rememberCoroutineScope()
  val rowH = 58.dp
  val slot = with(LocalDensity.current) { rowH.toPx() }
  val ids = list.map { it.id }
  // Local order; rows never move in the layout while a finger is down. Neighbours slide out of the
  // way with a translation, the lifted row follows the finger, and the new order is committed once,
  // after the lifted row has settled into its slot (same frame the translations are dropped).
  var order by remember { mutableStateOf(ids) }
  var dragId by remember { mutableStateOf<String?>(null) }
  var settling by remember { mutableStateOf(false) }
  var from by remember { mutableIntStateOf(0) }
  var to by remember { mutableIntStateOf(0) }
  var dy by remember { mutableFloatStateOf(0f) }
  LaunchedEffect(ids) { if (dragId == null) order = ids }
  FormGroup(title, footer) {
    order.forEachIndexed { k, id ->
      key(id) {
        val i = list.firstOrNull { it.id == id }
        if (i != null) {
          val dragging = dragId == id
          val target = when {
            dragId == null || dragging -> 0f
            k in (from + 1)..to -> -slot
            k in to until from -> slot
            else -> 0f
          }
          val shift = remember { Animatable(0f) }
          LaunchedEffect(target, dragId) { if (dragId == null) shift.snapTo(0f) else shift.animateTo(target, calm(Spring.StiffnessMedium)) }
          val lift by animateFloatAsState(if (dragging && !settling) 1.03f else 1f, calm(), label = "lift")
          val shadow by animateFloatAsState(if (dragging && !settling) 14f else 0f, calm(), label = "shadow")
          val sep = pal.stroke
          Row(Modifier.fillMaxWidth().height(rowH).zIndex(if (dragging) 1f else 0f)
            .graphicsLayer {
              translationY = if (dragId == null) 0f else if (dragging) dy else shift.value
              scaleX = lift; scaleY = lift
              shadowElevation = shadow; shape = RoundedCornerShape(12.dp); clip = false
            }
            .background(if (dragging) pal.field else Color.Transparent, RoundedCornerShape(12.dp))
            .drawBehind { if (k > 0 && dragId == null) drawRect(sep, Offset(16.dp.toPx(), 0f), Size(size.width - 16.dp.toPx(), 0.5.dp.toPx())) }
            .pointerInput(id) {
              detectDragGesturesAfterLongPress(
                onDragStart = {
                  if (dragId == null && !settling) {
                    from = order.indexOf(id); to = from; dy = 0f; dragId = id
                    hap(android.view.HapticFeedbackConstants.LONG_PRESS)
                  }
                },
                onDragEnd = {
                  if (dragId == id && !settling) {
                    settling = true
                    scope.launch {
                      animate(dy, (to - from) * slot, animationSpec = calm(Spring.StiffnessMedium)) { v, _ -> dy = v }
                      val next = order.toMutableList().apply { removeAt(from); add(to, id) }
                      val moved = from != to
                      order = next; dragId = null; dy = 0f; settling = false
                      if (moved) Store.mutate(null) { s ->
                        val ranked = next.mapIndexed { n, x -> x to n.toDouble() }.toMap()
                        val updated = s.identities.map { if (it.id in ranked) it.copy(order = ranked[it.id]) else it }
                        val grp = next.mapNotNull { x -> updated.firstOrNull { it.id == x } }
                        val others = updated.filter { it.type != type }
                        val groups = KINDS.map { t -> if (type == t) grp else others.filter { it.type == t } }
                        s.copy(identities = groups.flatten() + others.filter { it.type !in KINDS })
                      }
                    }
                  }
                },
                onDragCancel = {
                  if (dragId == id && !settling) {
                    settling = true
                    scope.launch { animate(dy, 0f, animationSpec = calm(Spring.StiffnessMedium)) { v, _ -> dy = v }; to = from; dragId = null; dy = 0f; settling = false }
                  }
                },
              ) { ch, d ->
                if (dragId != id || settling) return@detectDragGesturesAfterLongPress
                ch.consume()
                dy = (dy + d.y).coerceIn(-from * slot, (order.size - 1 - from) * slot)
                val n = (from + (dy / slot).roundToInt()).coerceIn(0, order.size - 1)
                if (n != to) { to = n; hap(TICK) }
              }
            }
            .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            SmallCard(i, kindIcon(i), 46.dp, 30.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
              T(Store.title(i), 16f, FontWeight.Medium, lines = 1)
              if (i.label.isNotEmpty() || i.isLogin) T(Store.display(i), 13f, color = pal.secondary, lines = 1)
            }
            Icon(Icons.Filled.DragHandle, "拖动", tint = pal.tertiary)
          }
        }
      }
    }
  }
}

@Composable
fun SyncPage(back: () -> Unit) {
  var token by remember { mutableStateOf("") }
  var pass by remember { mutableStateOf("") }
  var davUrl by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue("")) }
  var davPick by remember { mutableStateOf("") }
  var davUser by remember { mutableStateOf("") }
  val urlFocus = remember { androidx.compose.ui.focus.FocusRequester() }
  var busy by remember { mutableStateOf(false) }
  var error by remember { mutableStateOf("") }
  var askOff by remember { mutableStateOf(false) }
  var askForget by remember { mutableStateOf<SavedConn?>(null) }
  var joining by remember { mutableStateOf<String?>(null) }
  val scope = rememberCoroutineScope()
  val uri = LocalUriHandler.current
  val ctx = androidx.compose.ui.platform.LocalContext.current
  val saved = remember(SavedConns.version, Sync.on) { PwVault.init(ctx); SavedConns.all().filter { it.provider == "webdav" } }
  val unsynced = remember(PwSync.version, PwVault.version, Sync.on) { PwVault.init(ctx); if (Sync.on) PwVault.unsynced().size else 0 }
  val pwCount = remember(PwSync.version, Sync.on) { PwSync.book().values.count { it.p != null && !it.dead } }
  val otpCount = remember(Store.data, Sync.on) { Store.realData().otp.size }
  fun fill(s: SavedConn) {
    token = s.token; pass = s.pass ?: ""; davUser = s.user ?: ""
    val u = s.url ?: ""
    davUrl = androidx.compose.ui.text.input.TextFieldValue(u)
    davPick = Sync.DAV_PRESETS.firstOrNull { it.url.isNotEmpty() && it.url == u }?.id ?: "custom"
  }
  Column {
    SheetBar("设置", "加密同步", null, onLeft = back, leftIcon = true)
    FormScroll {
      if (Sync.on) {
        FormGroup {
          Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            val (ic, c) = when (Sync.state) { "error" -> Icons.Outlined.ErrorOutline to hex("#ff9f0a"); "syncing" -> Icons.Outlined.CloudSync to pal.accent; else -> Icons.Outlined.CheckCircle to pal.accent }
            Icon(ic, null, Modifier.size(32.dp), tint = c)
            Spacer(Modifier.width(12.dp))
            Column {
              T(if (Sync.state == "error") Sync.err else if (Sync.state == "syncing") "正在同步…" else "已开启加密同步", 16f, FontWeight.SemiBold)
              T("存放在 " + Sync.place +
                (if (Sync.at > 0) " · " + java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA).format(java.util.Date(Sync.at.toLong())) else ""), 13f, color = pal.secondary)
            }
          }
          Divider()
          SettingRow(null, "立即同步", color = if (Sync.state == "syncing") pal.tertiary else pal.accent) { if (Sync.state != "syncing") Sync.runNow() }
        }
        FormGroup("网站密码", footer = "保存在本机的网站与 App 密码会先用同步密码加密，再单独存一份到你的同步空间，其他设备开同步后就能看到（网页版看不到）。查看和复制仍要验证指纹或锁屏密码。" +
          (if (unsynced > 0) "以前存的密码要逐个验证一次才能加入。" else "")) {
          if (unsynced > 0) SettingRow(null, "把本机的 $unsynced 个密码加入同步", color = pal.accent) {
            val act = ctx.fragmentActivity() ?: return@SettingRow
            PwVault.addToSync(act) { n -> if (n > 0) { Store.show("已加入 $n 个密码，正在同步"); Sync.runNow() } }
          }
          else SettingRow(null, if (pwCount > 0) "已同步 $pwCount 个密码" else "还没有保存密码", color = pal.secondary)
        }
        FormGroup("验证码", footer = "和网站密码一个等级：单独加密存成 AccountAtlas/${OtpSync.FILE}，网页版看不到，也不会被网页版覆盖。同步密码忘了就解不开。") {
          SettingRow(null, if (otpCount > 0) "已同步 $otpCount 个验证码" else "还没有验证码", color = pal.secondary)
        }
        FormGroup(footer = "关闭后这台设备不再同步，云端和本机的数据都会保留。这次的连接会记在本机，下次点一下就能重新开启。") {
          SettingRow(null, "关闭同步", color = pal.red) { askOff = true }
        }
      } else {
        if (saved.isNotEmpty()) FormGroup("已保存的连接", footer = "点一下直接重新开启，不用再填令牌和同步密码；它们只加密保存在这台设备上。长按可以忘记。") {
          saved.forEachIndexed { k, s ->
            if (k > 0) Divider()
            Row(Modifier.fillMaxWidth().pointerInput(s.id, busy) {
              detectTapGestures(
                onLongPress = { if (!busy) askForget = s },
                onTap = {
                  if (busy) return@detectTapGestures
                  busy = true; joining = s.id; error = ""
                  scope.launch {
                    try {
                      val found = Sync.reconnect(s)
                      Store.setKind(Store.kind)
                      Store.show(if (found) "已重新连接，云端数据已合并" else "同步已开启")
                    } catch (e: Exception) {
                      // expired token, changed 同步密码, server moved…: the normal form, filled in, with the reason
                      fill(s); error = (e.message ?: "连接失败") + "。已帮你填好，改一下再开启。"
                    }
                    busy = false; joining = null
                  }
                })
            }.padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
              Icon(Icons.Outlined.Cloud, null, Modifier.size(22.dp), tint = pal.accent)
              Spacer(Modifier.width(14.dp))
              T(SavedConns.label(s), 16f, modifier = Modifier.weight(1f), lines = 1)
              if (joining == s.id) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
              else T("连接", 15f, FontWeight.SemiBold, if (busy) pal.tertiary else pal.accent)
            }
          }
        }
        // 只支持 WebDAV：Gitee / GitHub Gist 两种云端方式已移除，底层代码保留但不再提供入口
        FormGroup("同步方式") {
          SettingRow(null, "WebDAV · 坚果云、NAS 等", trailing = { Icon(Icons.Outlined.CheckCircle, null, tint = pal.accent) })
        }
        val url = davUrl.text
        val nut = "jianguoyun" in url
        val preset = Sync.DAV_PRESETS.firstOrNull { it.id == davPick }
        FormGroup(footer = if (nut) "坚果云要用「第三方应用密码」，不是登录密码：网页版 账户信息 › 安全选项，或坚果云 App 设置 › 第三方应用管理 里添加。" +
          "数据先用同步密码加密，再存到服务器的 AccountAtlas/atlas.enc.json，别人看不到内容。每台设备填同样的账号、应用密码和同步密码即可。同步密码忘了就解不开。"
          else (preset?.hint?.takeIf { it.isNotEmpty() }?.let { "$it\n" } ?: "") +
          "数据先用同步密码加密，再存到服务器的 AccountAtlas/atlas.enc.json，别人看不到内容。每台设备填同样的服务器地址、账号、密码和同步密码即可。同步密码忘了就解不开。") {
          Box(Modifier.padding(vertical = 12.dp)) {
            Chips(Sync.DAV_PRESETS.map { it.name to null }, preset?.name) { name ->
              val p = Sync.DAV_PRESETS.first { it.name == name }
              davPick = p.id; error = ""
              // a template selects its first placeholder so typing replaces it
              val ph = listOf("NAS地址", "你的域名", "节点名", "地址").firstOrNull { it in p.url }
              val at = if (ph != null) p.url.indexOf(ph) else -1
              davUrl = androidx.compose.ui.text.input.TextFieldValue(p.url,
                if (ph != null && at >= 0) androidx.compose.ui.text.TextRange(at, at + ph.length) else androidx.compose.ui.text.TextRange(p.url.length))
              if (p.template || p.url.isEmpty()) urlFocus.requestFocus()
            }
          }
          Divider()
          Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            if (url.isEmpty()) T("https://example.com/dav/", 17f, color = pal.tertiary, lines = 1)
            androidx.compose.foundation.text.BasicTextField(davUrl, { davUrl = it }, Modifier.fillMaxWidth().focusRequester(urlFocus), singleLine = true,
              textStyle = androidx.compose.ui.text.TextStyle(color = pal.primary, fontSize = androidx.compose.ui.unit.TextUnit(17f, androidx.compose.ui.unit.TextUnitType.Sp)),
              cursorBrush = androidx.compose.ui.graphics.SolidColor(pal.accent),
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.None))
          }
          Divider()
          PlainField(davUser, { davUser = it }, if (nut) "账号（坚果云登录邮箱）" else "账号", KeyboardType.Email)
          Divider()
          SecretField(token, { token = it }, if (nut || "koofr" in url) "应用密码" else "密码")
          Divider()
          SecretField(pass, { pass = it }, "同步密码")
          if (nut) {
            Divider()
            SettingRow(null, "怎么获取坚果云应用密码", color = pal.accent) { uri.openUri("https://help.jianguoyun.com/?p=2064") }
          }
        }
        if (error.isNotEmpty()) FormGroup { T(error, 15f, color = pal.red, modifier = Modifier.padding(16.dp)) }
        FormGroup {
          val ok = !busy && token.isNotBlank() && pass.length >= 4 && davUrl.text.isNotBlank() && davUser.isNotBlank()
          Box(Modifier.fillMaxWidth().height(50.dp).press(1f, enabled = ok) {
            busy = true; error = ""
            scope.launch {
              try {
                val found = Sync.enable(token, pass, "webdav", davUrl.text, davUser)
                Store.setKind(Store.kind)
                Store.show(if (found) "已连接，云端数据已合并" else "同步已开启")
              } catch (e: Exception) { error = e.message ?: "同步失败" }
              busy = false
            }
          }, contentAlignment = Alignment.Center) {
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
            else T("开启同步", 17f, FontWeight.SemiBold, if (ok) pal.accent else pal.tertiary)
          }
        }
      }
    }
  }
  if (askOff) Confirm("关闭同步？", "关闭后这台设备不再同步，云端和本机的数据都会保留。这次的连接会记在本机，下次可以一键重新开启。", "关闭同步", { askOff = false }) { Sync.disable() }
  askForget?.let { s ->
    Confirm("忘记「${SavedConns.label(s)}」？", "会从这台设备删除保存的令牌和同步密码，云端的数据不受影响。以后要连接需要重新填写。", "忘记", { askForget = null }) {
      SavedConns.forget(s.id); Store.show("已忘记")
    }
  }
}

@Composable
fun PlainField(value: String, onChange: (String) -> Unit, hint: String, keyboard: KeyboardType = KeyboardType.Text) {
  Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
    if (value.isEmpty()) T(hint, 17f, color = pal.tertiary, lines = 1)
    androidx.compose.foundation.text.BasicTextField(value, onChange, Modifier.fillMaxWidth(), singleLine = true,
      textStyle = androidx.compose.ui.text.TextStyle(color = pal.primary, fontSize = androidx.compose.ui.unit.TextUnit(17f, androidx.compose.ui.unit.TextUnitType.Sp)),
      cursorBrush = androidx.compose.ui.graphics.SolidColor(pal.accent),
      keyboardOptions = KeyboardOptions(keyboardType = keyboard, autoCorrectEnabled = false, capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.None))
  }
}

@Composable
fun SecretField(value: String, onChange: (String) -> Unit, hint: String) {
  Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
    if (value.isEmpty()) T(hint, 17f, color = pal.tertiary, lines = 1)
    androidx.compose.foundation.text.BasicTextField(value, onChange, Modifier.fillMaxWidth(), singleLine = true,
      textStyle = androidx.compose.ui.text.TextStyle(color = pal.primary, fontSize = androidx.compose.ui.unit.TextUnit(17f, androidx.compose.ui.unit.TextUnitType.Sp)),
      cursorBrush = androidx.compose.ui.graphics.SolidColor(pal.accent), visualTransformation = PasswordVisualTransformation(),
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
  }
}


// MARK: 2.6 password-protected backups (same file as the web app and iOS, see BackupCrypto)

/** 导出备份: 「设置密码加密」 is on by default; off exports the plain JSON exactly as before. */
@Composable
fun ExportDialog(onDismiss: () -> Unit, onReady: (String, Int) -> Unit) {
  if (AppLock.blocking) return
  val ctx = LocalContext.current
  val act = ctx.fragmentActivity()
  var encrypt by remember { mutableStateOf(true) }
  // 2.11: 验证码 and 密码 are the same level — two independent ticks, both on by default
  var withOtp by remember { mutableStateOf(true) }
  var withPw by remember { mutableStateOf(true) }
  var p1 by remember { mutableStateOf("") }
  var p2 by remember { mutableStateOf("") }
  var error by remember { mutableStateOf("") }
  var busy by remember { mutableStateOf(false) }
  val scope = rememberCoroutineScope()
  val otpN = Store.data.otp.size
  val pwN = remember { PwVault.init(ctx); PwVault.count() }
  // 2.12: a plain file never carries 验证码 or 密码 — the two ticks only exist inside an encrypted backup.
  //       The checked state the user chose is kept while encryption is off, so turning it back on restores it.
  val otpOn = encrypt && withOtp
  val pwOn = encrypt && withPw
  val small = androidx.compose.ui.unit.TextUnit(13f, androidx.compose.ui.unit.TextUnitType.Sp)
  GlassAlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text("导出备份") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().press(1f) { encrypt = !encrypt; error = "" }, verticalAlignment = Alignment.CenterVertically) {
          androidx.compose.material3.Checkbox(encrypt, { encrypt = it; error = "" })
          Text("设置密码加密")
        }
        if (encrypt) {
          PasswordBox(p1, { p1 = it; error = "" }, "密码（至少 4 位）")
          PasswordBox(p2, { p2 = it; error = "" }, "再输一次")
          if (error.isNotEmpty()) Text(error, color = pal.red)
          Text("忘记密码将无法恢复这份备份，我们也无法找回", color = hex("#ff9f0a"), fontSize = small)
        }
        Row(Modifier.fillMaxWidth().press(1f) { if (encrypt) withOtp = !withOtp }, verticalAlignment = Alignment.CenterVertically) {
          androidx.compose.material3.Checkbox(otpOn, { withOtp = it }, enabled = encrypt && otpN > 0)
          Text("包含验证码（$otpN 个）", color = if (encrypt && otpN > 0) pal.primary else pal.tertiary)
        }
        Row(Modifier.fillMaxWidth().press(1f) { if (encrypt) withPw = !withPw }, verticalAlignment = Alignment.CenterVertically) {
          androidx.compose.material3.Checkbox(pwOn, { withPw = it }, enabled = encrypt && pwN > 0)
          Text("包含密码（$pwN 个）", color = if (encrypt && pwN > 0) pal.primary else pal.tertiary)
        }
        if (!encrypt) Text("不加密时不备份验证码和密码。", color = pal.secondary, fontSize = small)
      }
    },
    confirmButton = {
      androidx.compose.material3.TextButton({
        if (busy) return@TextButton
        if (encrypt) {
          if (p1.length < 4) { error = "密码至少 4 位"; return@TextButton }
          if (p1 != p2) { error = "两次输入的密码不一样"; return@TextButton }
        }
        // the file is built (and the passwords pulled out of the Keystore one check at a time) before the picker opens
        val ready: (Map<String, PwItem>?, Int) -> Unit = { pw, skipped ->
          busy = true
          val plain = Store.backupJSON(otpOn, pw)
          if (!encrypt) {
            busy = false; onReady(plain, skipped)
          } else {
            scope.launch {
              val out = runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { BackupCrypto.encrypt(plain, p1) } }.getOrNull()
              busy = false
              if (out != null) onReady(out, skipped) else error = "加密失败"
            }
          }
        }
        if (!pwOn || act == null || pwN == 0) ready(null, 0) else PwVault.exportValues(act) { pw, skipped -> ready(pw, skipped) }
      }, enabled = !busy) { if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("导出") }
    },
    dismissButton = { androidx.compose.material3.TextButton({ onDismiss() }, enabled = !busy) { Text("取消") } })
}

/** An encrypted backup was picked: ask for its password; a wrong one shows 密码错误 and can be tried again. */
@Composable
fun BackupPasswordDialog(env: String, onDismiss: () -> Unit, onPlain: (String) -> Unit) {
  if (AppLock.blocking) return
  var pass by remember { mutableStateOf("") }
  var error by remember { mutableStateOf("") }
  var busy by remember { mutableStateOf(false) }
  val scope = rememberCoroutineScope()
  GlassAlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text("加密的备份") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("这份备份设置了密码，输入导出时设的密码。", color = pal.secondary)
        PasswordBox(pass, { pass = it; error = "" }, "备份密码")
        if (error.isNotEmpty()) Text(error, color = pal.red)
      }
    },
    confirmButton = {
      androidx.compose.material3.TextButton({
        if (busy || pass.isEmpty()) return@TextButton
        busy = true
        scope.launch {
          val r = runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { BackupCrypto.decrypt(env, pass) } }
          busy = false
          r.onSuccess { onPlain(it) }.onFailure { e ->
            if (e is BackupCrypto.WrongPassword) error = "密码错误"
            else { onDismiss(); Store.show("这不是星流账号的备份文件") }
          }
        }
      }, enabled = !busy && pass.isNotEmpty()) { if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("解锁") }
    },
    dismissButton = { androidx.compose.material3.TextButton({ onDismiss() }, enabled = !busy) { Text("取消") } })
}

@Composable
fun PasswordBox(value: String, onChange: (String) -> Unit, hint: String) {
  androidx.compose.material3.OutlinedTextField(value, onChange, Modifier.fillMaxWidth(), singleLine = true,
    placeholder = { Text(hint) }, visualTransformation = PasswordVisualTransformation(),
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
}
