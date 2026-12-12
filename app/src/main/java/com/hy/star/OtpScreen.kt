package com.hy.star

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.CircularProgressIndicator
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** 每秒（半秒）推进一次的“现在”，让码与倒计时环自己走 */
@Composable
fun rememberNow(): Long {
  var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
  LaunchedEffect(Unit) {
    while (true) {
      now = System.currentTimeMillis()
      delay(500)
    }
  }
  return now
}

@Composable
fun OtpScreen() {
  val s = rememberScrollState()
  val now = rememberNow()
  val nowSec = now / 1000
  val all = Store.data.otp
  var q by remember { mutableStateOf("") }
  var cat by remember { mutableStateOf<String?>(null) }
  val cats = remember(all) { all.mapNotNull { it.category?.takeIf { c -> c.isNotBlank() } }.distinct() }
  val list = remember(all, q, cat) {
    all.filter { a ->
      (cat == null || a.category == cat) &&
        (q.isBlank() || a.issuer.contains(q, true) || a.username.contains(q, true))
    }.sortedWith(
      compareBy(
        { it.category?.takeIf { c -> c.isNotBlank() } ?: "\uffff" },
        { it.order ?: 1e9 },
        { it.issuer.lowercase() },
        { it.username.lowercase() },
      ),
    )
  }

  Column(Modifier.fillMaxSize().verticalScroll(s)) {
    TopButtons()
    LargeTitle("验证码", when {
      all.isEmpty() -> "先添加一个动态口令"
      else -> "${all.size} 个动态口令" + cats.takeIf { it.isNotEmpty() }?.let { "，" + it.size + " 个分组" }.orEmpty()
    })
    if (all.isEmpty()) {
      OtpEmpty(Modifier.padding(horizontal = 20.dp).padding(top = 26.dp))
    } else {
      OtpSearch(q, { q = it }, Modifier.padding(horizontal = 20.dp).padding(top = 14.dp))
      if (cats.isNotEmpty()) CategoryChips(cats, cat, { cat = it }, Modifier.padding(horizontal = 20.dp).padding(top = 10.dp))
      Column(Modifier.padding(horizontal = 20.dp).padding(top = 12.dp)) {
        var lastCat = "\u0000"
        list.forEach { a ->
          val c = a.category?.takeIf { it.isNotBlank() } ?: ""
          if (cat == null && cats.isNotEmpty() && c != lastCat) {
            lastCat = c
            SectionLabel(if (c.isEmpty()) "未分组" else c)
          }
          OtpRow(a, nowSec)
          Spacer(Modifier.height(10.dp))
        }
        if (list.isEmpty()) T("没有匹配的验证码", 14f, color = pal.secondary, modifier = Modifier.padding(top = 20.dp))
      }
    }
    Spacer(Modifier.height(110.dp))
  }
}


@Composable
private fun OtpSearch(q: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
  Row(modifier.fillMaxWidth().height(40.dp).glass(RoundedCornerShape(12.dp)).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(Icons.Outlined.Search, null, Modifier.size(17.dp), tint = pal.secondary)
    Spacer(Modifier.width(8.dp))
    Box(Modifier.weight(1f)) {
      if (q.isEmpty()) T("搜索服务或账号", 14.5f, color = pal.tertiary)
      androidx.compose.foundation.text.BasicTextField(
        value = q, onValueChange = onChange, singleLine = true,
        textStyle = androidx.compose.ui.text.TextStyle(color = pal.primary, fontSize = 14.5.sp),
        modifier = Modifier.fillMaxWidth(),
      )
    }
    if (q.isNotEmpty()) Text("清除", Modifier.clickable { onChange("") }.padding(4.dp), color = pal.accent, fontSize = 13.sp)
  }
}

@Composable
private fun CategoryChips(cats: List<String>, selected: String?, onPick: (String?) -> Unit, modifier: Modifier = Modifier) {
  Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    OtpChip("全部", selected == null) { onPick(null) }
    cats.forEach { c -> OtpChip(c, selected == c) { onPick(if (selected == c) null else c) } }
  }
}

@Composable
private fun OtpChip(text: String, on: Boolean, fn: () -> Unit) {
  val shape = RoundedCornerShape(50)
  Box(
    Modifier.press(0.94f, onClick = fn).then(if (on) Modifier.background(pal.accent.copy(alpha = 0.16f), shape) else Modifier.glass(shape))
      .padding(horizontal = 12.dp, vertical = 6.dp),
  ) { T(text, 13f, if (on) FontWeight.SemiBold else FontWeight.Normal, if (on) pal.accent else pal.secondary) }
}

@Composable
private fun OtpEmpty(modifier: Modifier = Modifier) {
  Column(
    modifier.fillMaxWidth().padding(horizontal = 40.dp).padding(top = 40.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Icon(Icons.Outlined.Key, null, Modifier.size(48.dp), tint = pal.secondary)
    T("还没有验证码", 20f, FontWeight.Bold)
    T("你的两步验证码都会出现在这里。", 15f, color = pal.secondary, align = androidx.compose.ui.text.style.TextAlign.Center)
    Box(
      Modifier.padding(top = 6.dp).press { Store.push(Route.AddOtp) }.clip(CircleShape).background(pal.accent).padding(horizontal = 18.dp, vertical = 10.dp),
    ) { T("添加验证码", 15f, FontWeight.SemiBold, Color.White) }
  }
}

@Composable
private fun OtpRow(a: OtpAccount, nowSec: Long) {
  val ctx = LocalContext.current
  val hap = haptics()
  var menu by remember { mutableStateOf(false) }
  val code = remember(a, nowSec) { Otp.safeCode(a, nowSec) }
  val shape = RoundedCornerShape(16.dp)

  Box(Modifier.fillMaxWidth()) {
    Row(
      Modifier.fillMaxWidth().glass(shape).press(0.985f, onLongClick = { hap(TICK); menu = true }, onClick = {
        if (code.isEmpty()) { Store.show("这一条的密钥解不开，请检查"); return@press }
        val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("验证码", code))
        hap(CONFIRM)
        Store.show("已复制 ${CodeGrouping.pad(code, a.digits, CodeGrouping.THREE)}")
      }).padding(horizontal = 14.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      AppIcon(a.title, OtpIcon.domain(a.issuer), 42.dp)
      Spacer(Modifier.width(12.dp))
      Column(Modifier.weight(1f)) {
        T(a.title, 16.5f, FontWeight.SemiBold, lines = 1)
        T(
          a.subtitle.ifBlank { a.spec.label },
          12.5f, color = pal.secondary, lines = 1, modifier = Modifier.padding(top = 2.dp),
        )
      }
      Spacer(Modifier.width(8.dp))
      Column(horizontalAlignment = Alignment.End) {
        Text(
          CodeGrouping.pad(code, a.digits, if (a.spec == OtpType.STEAM) CodeGrouping.NONE else CodeGrouping.THREE),
          color = if (code.isEmpty()) pal.red else pal.primary,
          fontSize = if (a.digits > 7) 17.sp else 20.sp,
          fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold,
        )
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 3.dp)) {
          if (a.spec == OtpType.HOTP) {
            Text("第 ${a.counter} 个", Modifier.clickable { Store.bumpOtpCounter(a.id) }, color = pal.accent, fontSize = 11.5.sp)
          } else {
            OtpRing(Otp.progress(a, nowSec), 15.dp, if (a.spec == OtpType.STEAM) pal.accent else pal.accent)
            Spacer(Modifier.width(5.dp))
            T("${Otp.secondsLeft(a, nowSec)}s", 11.5f, color = pal.secondary)
          }
        }
      }
    }
    DropdownMenu(menu, { menu = false }) {
      DropdownMenuItem({ Text("查看") }, { menu = false; Store.push(Route.OtpR(a.id)) }, leadingIcon = { Icon(Icons.Outlined.Key, null, tint = pal.secondary) })
      DropdownMenuItem({ Text("编辑") }, { menu = false; Store.push(Route.EditOtp(a.id)) }, leadingIcon = { Icon(Icons.Outlined.Edit, null, tint = Color(0xFFFF9F0A)) })
      DropdownMenuItem({ Text("删除", color = pal.red) }, { menu = false; Store.deleteOtp(a.id) }, leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = pal.red) })
    }
  }
}

@Composable
fun OtpRing(progress: Float, d: Dp, color: Color) {
  Canvas(Modifier.size(d)) {
    val stroke = 2f.dp.toPx()
    val inset = stroke / 2
    val box = Size(size.width - stroke, size.height - stroke)
    drawArc(color.copy(alpha = 0.2f), -90f, 360f, false, Offset(inset, inset), box, style = Stroke(stroke, cap = StrokeCap.Round))
    if (progress > 0.01f) drawArc(color, -90f, 360f * progress, false, Offset(inset, inset), box, style = Stroke(stroke, cap = StrokeCap.Round))
  }
}

/** issuer → 站点图标（走星图自己的 Presets / 图标缓存） */
object OtpIcon {
  fun domain(issuer: String): String {
    if (issuer.isBlank()) return ""
    val p = Presets.all.firstOrNull { it.name.equals(issuer, true) || it.domain.equals(issuer, true) }
    if (p != null) return p.domain
    if ('.' in issuer && ' ' !in issuer) return issuer
    return ""
  }
}

// MARK: - 详情

@Composable
fun OtpDetail(id: String) {
  val now = rememberNow()
  val nowSec = now / 1000
  val a = Store.otp(id) ?: run { LaunchedEffect(Unit) { Store.pop() }; return }
  val code = remember(a, nowSec) { Otp.safeCode(a, nowSec) }
  val ctx = LocalContext.current
  val shape = RoundedCornerShape(20.dp)

  Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
    SheetBar("关闭", a.title, "编辑", true, onRight = { Store.pop(); Store.push(Route.EditOtp(a.id)) })
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 6.dp)) {
      Column(Modifier.fillMaxWidth().glass(shape).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
          CodeGrouping.pad(code, a.digits, if (a.spec == OtpType.STEAM) CodeGrouping.NONE else CodeGrouping.THREE),
          color = if (code.isEmpty()) pal.red else pal.primary,
          fontSize = 34.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(10.dp))
        if (a.spec == OtpType.HOTP) {
          T("第 ${a.counter} 个 · 用一次就往后推", 12.5f, color = pal.secondary)
        } else {
          Row(verticalAlignment = Alignment.CenterVertically) {
            OtpRing(Otp.progress(a, nowSec), 16.dp, pal.accent)
            Spacer(Modifier.width(6.dp))
            T("${Otp.secondsLeft(a, nowSec)} 秒后刷新", 12.5f, color = pal.secondary)
          }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          OtpAction("复制", Icons.Outlined.Key) {
            val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("验证码", code))
            Store.show("已复制")
          }
          if (a.spec == OtpType.HOTP) OtpAction("下一个", Icons.Outlined.Refresh) { Store.bumpOtpCounter(a.id) }
        }
      }
      Spacer(Modifier.height(18.dp))
      FormGroup {
        InfoRow("类型", a.spec.label + when (a.spec) {
          OtpType.STEAM -> " · 30 秒"
          OtpType.YANDEX -> " · 8 位字母"
          OtpType.MOTP -> " · 10 秒"
          else -> ""
        })
        if (a.username.isNotBlank()) InfoRow("账号", a.username)
        if (a.issuer.isNotBlank()) InfoRow("服务", a.issuer)
        if (a.spec.variableAlgorithm) InfoRow("算法", a.algorithm.uppercase())
        if (a.spec.variableAlgorithm) InfoRow("位数", a.digits.toString())
        if (a.spec.variablePeriod) InfoRow("周期", "${a.period} 秒")
        if (a.category?.isNotBlank() == true) InfoRow("分组", a.category!!)
        if (a.notes?.isNotBlank() == true) InfoRow("备注", a.notes!!)
      }
      Spacer(Modifier.height(18.dp))
      ActionTile("删除这条验证码", Icons.Outlined.Delete, Modifier.fillMaxWidth(), destructive = true) {
        Store.pop(); Store.deleteOtp(a.id)
      }
      Spacer(Modifier.height(30.dp))
    }
  }
}

@Composable
private fun OtpAction(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, fn: () -> Unit) {
  Row(Modifier.glass(RoundedCornerShape(50)).press(0.94f, onClick = fn).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(icon, null, Modifier.size(16.dp), tint = pal.accent)
    Spacer(Modifier.width(6.dp))
    T(text, 14f, FontWeight.Medium, pal.accent)
  }
}

@Composable
private fun InfoRow(k: String, v: String) {
  Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
    T(k, 14.5f, color = pal.secondary)
    Spacer(Modifier.weight(1f))
    T(v, 14.5f, lines = 2)
  }
}

// MARK: - 新增 / 编辑

@Composable
fun OtpForm(existing: OtpAccount?, prefill: OtpAccount? = null) {
  val editing = existing != null
  val seed = existing ?: prefill
  var type by remember { mutableStateOf(OtpType.of(seed?.type ?: "totp")) }
  var issuer by remember { mutableStateOf(seed?.issuer ?: "") }
  var username by remember { mutableStateOf(seed?.username ?: "") }
  var secret by remember { mutableStateOf(seed?.secret ?: "") }
  var pin by remember { mutableStateOf(seed?.pin ?: "") }
  var algorithm by remember { mutableStateOf(seed?.algorithm ?: "sha1") }
  var digits by remember { mutableStateOf(seed?.digits?.toString() ?: type.minDigits.toString()) }
  var period by remember { mutableStateOf(seed?.period?.toString() ?: "30") }
  var counter by remember { mutableStateOf(seed?.counter?.toString() ?: "0") }
  var category by remember { mutableStateOf(seed?.category ?: "") }
  var notes by remember { mutableStateOf(seed?.notes ?: "") }
  var link by remember { mutableStateOf("") }
  var error by remember { mutableStateOf<String?>(null) }
  var batch by remember { mutableStateOf<List<OtpAccount>>(emptyList()) }

  fun apply(o: OtpAccount) {
    type = o.spec; issuer = o.issuer; username = o.username; secret = o.secret; pin = o.pin ?: ""
    algorithm = o.algorithm; digits = o.digits.toString(); period = o.period.toString()
    counter = o.counter.toString(); link = ""
  }

  fun save() {
    error = null
    val digitsValue = digits.toIntOrNull()?.coerceIn(type.minDigits, type.maxDigits) ?: type.minDigits
    if (issuer.isBlank() && username.isBlank()) { error = "填一个服务名或账号名"; return }
    val sec = if (type.base32Secret) Base32.normalise(secret) else secret.trim()
    runCatching { Base32.validate(sec, type) }.onFailure { error = it.message ?: "密钥不对"; return }
    val item = (existing ?: OtpAccount(id = newID())).copy(
      type = type.key, issuer = issuer.trim(), username = username.trim(), secret = sec,
      pin = if (type.hasPin) pin else null,
      algorithm = if (type.variableAlgorithm) algorithm else "sha1",
      digits = digitsValue,
      period = if (type.variablePeriod) (period.toIntOrNull()?.takeIf { it > 0 } ?: 30) else type.defaultPeriod,
      counter = if (type == OtpType.HOTP) (counter.toLongOrNull() ?: 0) else 0,
      category = category.trim().ifBlank { null },
      notes = notes.trim().ifBlank { null },
      updatedAt = nowMS(),
    )
    if (editing) { Store.updateOtp(item); Store.pop(); Store.show("已保存") }
    else {
      val all = if (batch.isEmpty()) listOf(item) else batch + item
      Store.addOtps(all, if (all.size > 1) "已添加 ${all.size} 个验证码" else "已添加")
      Store.pop()
    }
  }

  Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
    SheetBar(if (editing) "取消" else "取消", if (editing) "编辑验证码" else "添加验证码", "保存", true, onRight = { save() })
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
      // 类型
      Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OtpType.entries.forEach { t ->
          OtpChip(t.label, type == t) {
            type = t
            digits = t.minDigits.toString()
            period = t.defaultPeriod.toString()
            if (!t.hasPin) pin = ""
          }
        }
      }
      if (!editing) {
        FormGroup(header = "从链接导入") {
          Field(link, { link = it }, "otpauth://totp/…", KeyboardType.Uri, 3, 14f)
          Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.End) {
            T("解析", 15f, FontWeight.SemiBold, pal.accent, Modifier.clickable {
              error = null
              val text = link.trim()
              if (text.startsWith("otpauth-migration://", true)) {
                val list = Otp.parseMigration(text)
                if (list.isEmpty()) error = "迁移链接解析不出来" else { batch = list; Store.show("解析到 ${list.size} 个，确认后一起导入") }
                if (list.isNotEmpty()) apply(list.first())
                if (list.size > 1) batch = list.drop(1)
              } else {
                val o = Otp.parseUri(text)
                if (o == null) error = "链接解析不出来" else { apply(o); Store.show("已填入链接里的信息") }
              }
            }.padding(6.dp))
          }
        }
      }
      FormGroup {
        Field(issuer, { issuer = it }, "服务名（如 GitHub）", KeyboardType.Text, 1, 16f)
        Divider()
        Field(username, { username = it }, "账号 / 用户名", KeyboardType.Email, 1, 16f)
        Divider()
        Field(secret, { secret = it }, if (type.base32Secret) "密钥（Base32）" else "密钥（原文）", KeyboardType.Text, if (type.base32Secret) 2 else 1, 16f)
        if (type.hasPin) {
          Divider()
          Field(pin, { pin = it }, if (type == OtpType.MOTP) "PIN（4 位）" else "PIN", KeyboardType.Number, 1, 16f)
        }
      }
      if (type.variableAlgorithm) {
        FormGroup(header = "算法") {
          Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("sha1", "sha256", "sha512").forEach { alg -> OtpChip(alg.uppercase(), algorithm == alg) { algorithm = alg } }
          }
        }
        FormGroup(header = "位数") {
          Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (type.minDigits..type.maxDigits).forEach { d -> OtpChip(d.toString(), digits == d.toString()) { digits = d.toString() } }
          }
        }
      }
      if (type.variablePeriod) {
        FormGroup(header = "周期") {
          Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("30", "60").forEach { p -> OtpChip("$p 秒", period == p) { period = p } }
          }
        }
      }
      if (type == OtpType.HOTP) {
        FormGroup(header = "计数器") {
          Field(counter, { counter = it.filter(Char::isDigit) }, "0", KeyboardType.Number, 1, 16f)
        }
      }
      FormGroup(header = "分组与备注") {
        Field(category, { category = it }, "分组（选填，如 工作）", KeyboardType.Text, 1, 16f)
        Divider()
        Field(notes, { notes = it }, "备注（选填）", KeyboardType.Text, 2, 16f)
      }
      error?.let { T(it, 13f, color = pal.red, modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)) }
      if (batch.isNotEmpty()) {
        T("还会一起导入 ${batch.size} 个：${batch.take(3).joinToString("、") { it.title }}${if (batch.size > 3) "…" else ""}", 12.5f, color = pal.secondary, modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp))
      }
      Spacer(Modifier.height(40.dp))
    }
  }
}

// MARK: - 添加方式（扫码 / 输入密钥 / 导入）

@Composable
fun AddOtpSheet() {
  val scan = rememberLauncherForActivityResult(ScanContract()) { result ->
    val text = result.contents
    if (text.isNullOrBlank()) return@rememberLauncherForActivityResult
    if (text.startsWith("otpauth-migration://", true)) {
      val list = Otp.parseMigration(text)
      if (list.isEmpty()) Store.show("这个二维码不是验证码") else {
        Store.pop()
        Store.addOtps(list, "已添加 ${list.size} 个验证码")
      }
    } else {
      val o = Otp.parseUri(text)
      if (o == null) Store.show("这个二维码不是验证码") else {
        Store.pop()
        Store.push(Route.NewOtpFrom(o))
      }
    }
  }

  fun scan() {
    runCatching {
      scan.launch(ScanOptions().apply {
        setDesiredBarcodeFormats(ScanOptions.QR_CODE)
        setBeepEnabled(false)
        setOrientationLocked(true)
        setBarcodeImageEnabled(false)
      })
    }.onFailure { Store.show("打不开相机：${it.message ?: "未知原因"}") }
  }

  Column(Modifier.fillMaxSize()) {
    SheetBar("关闭", "添加验证码", null)
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 6.dp)) {
      AddOtpRow(Icons.Outlined.QrCodeScanner, "扫描二维码", "对准网站给的二维码") { scan() }
      Spacer(Modifier.height(10.dp))
      AddOtpRow(Icons.Outlined.Key, "输入提供的密钥", "手动填写密钥") {
        Store.pop(); Store.push(Route.NewOtp)
      }
      Spacer(Modifier.height(10.dp))
      AddOtpRow(Icons.Outlined.FileOpen, "导入", "从其它 App 的导出文件导入") {
        Store.push(Route.ImportOtp)
      }
      Spacer(Modifier.height(30.dp))
    }
  }
}

@Composable
private fun AddOtpRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, fn: () -> Unit) {
  Row(
    Modifier.fillMaxWidth().glass(RoundedCornerShape(16.dp)).press(0.97f, onClick = fn).padding(horizontal = 16.dp, vertical = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(Modifier.size(40.dp).clip(CircleShape).background(pal.accent.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
      Icon(icon, null, Modifier.size(20.dp), tint = pal.accent)
    }
    Spacer(Modifier.width(14.dp))
    Column(Modifier.weight(1f)) {
      T(title, 16f, FontWeight.SemiBold)
      T(sub, 12.5f, color = pal.secondary, modifier = Modifier.padding(top = 2.dp))
    }
  }
}

// MARK: - 导入其它 App 的导出文件

@Composable
fun OtpImportSheet() {
  val ctx = LocalContext.current
  val scope = rememberCoroutineScope()
  var name by remember { mutableStateOf("") }
  var data by remember { mutableStateOf<ByteArray?>(null) }
  var pass by remember { mutableStateOf("") }
  var source by remember { mutableStateOf(OtpConvert.Source.AUTO) }
  var busy by remember { mutableStateOf(false) }
  var error by remember { mutableStateOf<String?>(null) }
  var detected by remember { mutableStateOf<OtpConvert.Source?>(null) }

  val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri == null) return@rememberLauncherForActivityResult
    scope.launch {
      error = null; detected = null; data = null
      val bytes = withContext(Dispatchers.IO) {
        runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
      }
      if (bytes == null) { error = "读不出这个文件"; return@launch }
      data = bytes
      detected = OtpConvert.detect(bytes)
      name = runCatching {
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
          val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
          if (i >= 0 && c.moveToFirst()) c.getString(i) else null
        }
      }.getOrNull() ?: "备份文件"
    }
  }

  fun go() {
    val bytes = data ?: return
    busy = true; error = null
    scope.launch {
      val res = withContext(Dispatchers.Default) { runCatching { OtpConvert.parse(bytes, pass, source) } }
      busy = false
      res.onSuccess { r ->
        Store.pop(); Store.pop()
        Store.addOtps(r.items, "已导入 ${r.items.size} 个验证码")
      }.onFailure { error = it.message ?: "导入失败" }
    }
  }

  Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
    SheetBar("关闭", "导入", if (data != null && !busy) "导入" else null, onRight = { go() })
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 4.dp)) {
      Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OtpConvert.Source.entries.forEach { s ->
          OtpChip(s.label, source == s) { source = s }
        }
      }
      FormGroup {
        Row(
          Modifier.fillMaxWidth().press(0.97f) { pick.launch(arrayOf("*/*")) }.padding(horizontal = 16.dp, vertical = 14.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(Icons.Outlined.FileOpen, null, Modifier.size(18.dp), tint = pal.accent)
          Spacer(Modifier.width(10.dp))
          T(if (name.isBlank()) "选择文件" else name, 15f, color = if (name.isBlank()) pal.accent else pal.primary, lines = 1, modifier = Modifier.weight(1f))
          if (name.isNotBlank()) T("更换", 13f, color = pal.accent)
        }
        Divider()
        Field(pass, { pass = it }, "密码（加密备份才需要）", KeyboardType.Password, 1, 16f)
      }
      if (detected != null && source == OtpConvert.Source.AUTO) {
        T("识别为 ${detected!!.label}", 13f, color = pal.secondary, modifier = Modifier.padding(start = 4.dp, top = 6.dp))
      }
      if (busy) {
        Row(Modifier.padding(horizontal = 4.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
          CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = pal.accent)
          Spacer(Modifier.width(8.dp))
          T("正在读取…", 13f, color = pal.secondary)
        }
      }
      error?.let { T(it, 13f, color = pal.red, modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp)) }
      if (data != null && !busy) {
        T("${data!!.size / 1024} KB" + if (pass.isEmpty()) "" else " · 已填密码", 12.5f, color = pal.tertiary, modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp))
      }
      Spacer(Modifier.height(40.dp))
    }
  }
}
