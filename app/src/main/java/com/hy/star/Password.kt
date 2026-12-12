package com.hy.star

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.UserNotAuthenticatedException
import android.view.WindowManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.fragment.app.FragmentActivity
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * 密码: an optional password per website / App, kept in this device's Keystore.
 *
 * - Never in Account / AtlasData, so never in the data file, backup export, widget, share card or logs.
 *   Whether an account has one is answered by PwVault.has(account id).
 * - 2.9: with 加密同步 on they also sync, end-to-end encrypted with the sync key in their own file (PwSync.kt).
 *   A password pulled from another device waits in the sealed sync book and moves into the Keystore the first time
 *   it is viewed or copied (that same fingerprint / screen-lock check encrypts it here).
 * - AES-256-GCM key in AndroidKeyStore (StrongBox when there is one), user authentication required:
 *   API 30+: for every single use (timeout 0, fingerprint / face of class 3 or the screen-lock PIN / pattern /
 *   password, BiometricPrompt with a CryptoObject); API 26-29: within 15 s of a screen-lock / class 3 check.
 *   Not invalidated by a new fingerprint (the screen lock opens it anyway); removing the screen lock destroys it.
 * - Sealed blobs live in their own file shared_prefs/atlas_pw.xml, left out of backup and device-to-device
 *   transfer (android:allowBackup="false" + res/xml/data_extraction_rules.xml). The Keystore key never leaves
 *   the device, so a copied blob is useless anyway. The account id is the GCM AAD: a blob only opens for its account.
 */

/** where the sealed blobs live (SharedPreferences in the app, a map in tests) */
interface PwBlobs {
  fun get(id: String): String?
  fun put(id: String, v: String)
  fun remove(id: String)
  fun clear()
  fun ids(): Set<String>
}

/** blob text: "1:" + base64(iv) + ":" + base64(ciphertext with GCM tag) */
object PwFormat {
  fun pack(iv: ByteArray, ct: ByteArray): String =
    "1:" + Base64.getEncoder().encodeToString(iv) + ":" + Base64.getEncoder().encodeToString(ct)
  /** null for anything that is not a well-formed blob (12-byte IV, at least the 16-byte tag) */
  fun unpack(s: String?): Pair<ByteArray, ByteArray>? {
    val p = s?.split(':') ?: return null
    if (p.size != 3 || p[0] != "1") return null
    val iv = runCatching { Base64.getDecoder().decode(p[1]) }.getOrNull() ?: return null
    val ct = runCatching { Base64.getDecoder().decode(p[2]) }.getOrNull() ?: return null
    return if (iv.size == 12 && ct.size >= 16) iv to ct else null
  }
}

/** the clipboard as SecretClip needs it */
interface ClipPort {
  fun set(text: String): Boolean
  /** what is on the clipboard now; null when it can't be read (Android 10+ in the background) */
  fun read(): String?
  fun clear()
}

/** A copied password is cleared after [ttlMs]. Only a SHA-256 of it is kept here, never the text. When the
 *  clipboard can't be read (background) it is cleared anyway; when it can and holds something else, it is left. */
class SecretClip(private val port: ClipPort, val ttlMs: Long = 30_000) {
  private var digest: ByteArray? = null
  private var at = 0L
  val pending: Boolean get() = digest != null
  fun copy(text: String, now: Long): Boolean {
    if (!port.set(text)) return false
    digest = sha(text); at = now
    return true
  }
  /** true when it cleared the clipboard */
  fun expire(now: Long): Boolean {
    val d = digest ?: return false
    if (now - at < ttlMs) return false
    digest = null
    val cur = port.read()
    if (cur != null && !MessageDigest.isEqual(sha(cur), d)) return false
    port.clear()
    return true
  }
  private fun sha(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
}

private class PrefsBlobs(ctx: Context) : PwBlobs {
  private val p = ctx.getSharedPreferences(PwVault.FILE, Context.MODE_PRIVATE)
  override fun get(id: String) = p.getString(id, null)
  override fun put(id: String, v: String) { p.edit().putString(id, v).commit() }
  override fun remove(id: String) { p.edit().remove(id).commit() }
  override fun clear() { p.edit().clear().commit() }
  override fun ids(): Set<String> = p.all.keys.toSet()
}

private class SystemClip(ctx: Context) : ClipPort {
  private val cm = ctx.applicationContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
  override fun set(text: String): Boolean {
    val c = ClipData.newPlainText("密码", text)
    // ClipDescription.EXTRA_IS_SENSITIVE (Android 13+): no preview in the copy toast, kept out of keyboard history
    c.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    return runCatching { cm.setPrimaryClip(c) }.isSuccess
  }
  override fun read(): String? = runCatching { cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString() }.getOrNull()
  override fun clear() {
    runCatching { if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip() else cm.setPrimaryClip(ClipData.newPlainText("", "")) }
  }
}

object PwVault {
  const val FILE = "atlas_pw"
  private const val ALIAS = "atlas.pw.v1"
  private const val GCM = "AES/GCM/NoPadding"
  /** API 26-29: how long one authentication opens the key */
  private const val LEGACY_SECONDS = 15
  private var blobs: PwBlobs? = null
  private var clip: SecretClip? = null
  /** bumped on every change, so rows that read has() recompose */
  var version by mutableIntStateOf(0); private set
  /** 2.8: an email (or 微信 / QQ / Facebook) card's own password is kept under "identity.<identity id>", so it can
   *  never share a slot (or a GCM AAD) with an account id. Same rules: this device only, never in the data. */
  fun identityKey(id: String) = "identity.$id"

  fun init(ctx: Context) {
    if (blobs == null) blobs = PrefsBlobs(ctx.applicationContext)
    if (clip == null) clip = SecretClip(SystemClip(ctx))
    PwSync.init(ctx); SavedConns.init(ctx)
  }
  private fun inVault(id: String) = PwFormat.unpack(blobs?.get(id)) != null
  /** saved here, or pulled from another device and not viewed yet */
  fun has(id: String): Boolean = inVault(id) || PwSync.pending(id) != null
  /** deleted by the user (or its entry is gone): the delete syncs to the other devices */
  fun delete(id: String) { blobs?.remove(id); PwSync.noteDeleted(id); version++ }
  /** sync pulled a newer password or a delete for these ids: the old copy in the Keystore goes, has() / open() use the book */
  fun applySynced(changes: Map<String, PwItem>) {
    if (changes.isEmpty()) return
    changes.keys.forEach { blobs?.remove(it) }
    version++
  }
  fun allIds(): Set<String> = blobs?.ids() ?: emptySet()
  /** passwords in the Keystore that the sync book doesn't hold yet (saved by an older build, or while sync was off) */
  fun unsynced(): List<String> = PwSync.unsynced((blobs?.ids() ?: emptySet()).filter { inVault(it) })
  /** 加入同步: reads each one after authentication (one check per password on Android 11+) and adds it to the book */
  fun addToSync(act: FragmentActivity, done: (Int) -> Unit) {
    init(act)
    val ids = unsynced()
    var n = 0
    fun next(i: Int) {
      if (i >= ids.size) { done(n); return }
      val id = ids[i]
      val (iv, ct) = PwFormat.unpack(blobs?.get(id)) ?: return next(i + 1)
      withCipher(act, "加入同步（${i + 1}/${ids.size}）", Cipher.DECRYPT_MODE, iv) { c ->
        runCatching { c.updateAAD(id.toByteArray()); String(c.doFinal(ct)) }.onSuccess { PwSync.adopt(id, it); n++ }
        next(i + 1)
      }
    }
    next(0)
  }
  /** 清空全部数据 / the screen lock was removed: every blob and the key */
  fun deleteAll() {
    blobs?.clear()
    runCatching { keyStore().deleteEntry(ALIAS) }
    version++
  }

  /** every password on this device (2.11 导出备份): the values the sealed sync book already holds come for free;
   *  the blobs that live only in the Keystore are decrypted after one check each (API 30+: a prompt per password).
   *  A cancelled or failed check skips that one and moves on, so an export can never hang. [done] gets the values
   *  (id → PwItem, the book's stamp when known, otherwise 1) and how many were skipped. */
  fun exportValues(act: FragmentActivity, done: (Map<String, PwItem>, Int) -> Unit) {
    init(act)
    val out = HashMap(PwSync.exportValues())
    val todo = (blobs?.ids() ?: emptySet()).filter { out[it] == null }.sorted()
    if (todo.isEmpty()) { done(out, 0); return }
    var skipped = 0
    fun next(i: Int) {
      if (i >= todo.size) { done(out, skipped); return }
      val id = todo[i]
      val blob = PwFormat.unpack(blobs?.get(id))
      if (blob == null) { skipped++; next(i + 1); return }
      fun fail() { skipped++; next(i + 1) }
      fun take(c: Cipher) {
        val v = runCatching { c.updateAAD(id.toByteArray()); String(c.doFinal(blob.second)) }.getOrNull()
        if (v == null) return fail()
        out[id] = PwItem(v, PwSync.book()[id]?.u?.takeIf { it > 0 } ?: 1); next(i + 1)
      }
      if (!available(act)) { skipped += todo.size - i; done(out, skipped); return }
      val title = "导出备份（${i + 1}/${todo.size}）"
      if (perUse) {
        val c = cipher(Cipher.DECRYPT_MODE, blob.first)
        if (c == null) fail() else AppLock.authenticateWith(act, title, BiometricPrompt.CryptoObject(c), authenticators) { r ->
          val cc = r?.cryptoObject?.cipher
          if (cc == null) fail() else take(cc)
        }
      } else {
        AppLock.authenticateWith(act, title, null, authenticators) { r ->
          if (r == null) fail() else { val c = cipher(Cipher.DECRYPT_MODE, blob.first); if (c == null) fail() else take(c) }
        }
      }
    }
    next(0)
  }

  /** how many passwords this device holds (the export dialog shows it next to the checkbox) */
  fun count(): Int = ((blobs?.ids() ?: emptySet()) + PwSync.exportValues().keys).size

  private val perUse get() = Build.VERSION.SDK_INT >= 30
  private val authenticators get() = if (perUse) BIOMETRIC_STRONG or DEVICE_CREDENTIAL else AppLock.AUTHENTICATORS

  private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

  private fun key(): SecretKey {
    (keyStore().getKey(ALIAS, null) as? SecretKey)?.let { return it }
    fun gen(strongBox: Boolean): SecretKey {
      val b = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256)
        .setUserAuthenticationRequired(true)
        .setInvalidatedByBiometricEnrollment(false)
      if (Build.VERSION.SDK_INT >= 30) b.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
      else b.setUserAuthenticationValidityDurationSeconds(LEGACY_SECONDS)
      if (strongBox && Build.VERSION.SDK_INT >= 28) b.setIsStrongBoxBacked(true)
      return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply { init(b.build()) }.generateKey()
    }
    // StrongBox where the phone has one (StrongBoxUnavailableException otherwise), else the TEE
    return runCatching { gen(Build.VERSION.SDK_INT >= 28) }.getOrElse { gen(false) }
  }

  private fun available(ctx: Context) =
    runCatching { BiometricManager.from(ctx).canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS }.getOrDefault(false)

  /** a cipher ready to use after authentication, or null (the message is already shown) */
  private fun cipher(mode: Int, iv: ByteArray?): Cipher? {
    return try {
      Cipher.getInstance(GCM).apply { if (iv == null) init(mode, key()) else init(mode, key(), GCMParameterSpec(128, iv)) }
    } catch (e: KeyPermanentlyInvalidatedException) {
      // the screen lock was removed (or reset): the key is gone for good, and so is every password sealed with it
      deleteAll(); Store.show("系统锁屏改过，本机保存的密码已失效，请重新添加"); null
    } catch (e: UserNotAuthenticatedException) {
      // API 26-29: a class 2 face unlock doesn't open Keystore keys
      Store.show("请用指纹或锁屏密码验证"); null
    } catch (e: Exception) {
      Store.show("无法使用系统钥匙串"); null
    }
  }

  /** authenticates, then runs [use] with a cipher the Keystore accepts. Per use on API 30+ (CryptoObject). */
  private fun withCipher(act: FragmentActivity, title: String, mode: Int, iv: ByteArray?, use: (Cipher) -> Unit) {
    if (!available(act)) { Store.show("请先在系统设置中设置锁屏密码"); return }
    if (perUse) {
      val c = cipher(mode, iv) ?: return
      AppLock.authenticateWith(act, title, BiometricPrompt.CryptoObject(c), authenticators) { r ->
        r?.cryptoObject?.cipher?.let(use)
      }
    } else {
      AppLock.authenticateWith(act, title, null, authenticators) { r -> if (r != null) cipher(mode, iv)?.let(use) }
    }
  }

  /** seals and stores [pw] for account [id] (asks for authentication). done(true) once it is stored. */
  fun save(act: FragmentActivity, id: String, pw: String, done: (Boolean) -> Unit) {
    init(act)
    // the key is made before the prompt, so a phone without a screen lock is told so up front
    if (runCatching { key() }.isFailure) { Store.show("请先在系统设置中设置锁屏密码"); done(false); return }
    withCipher(act, "保存密码", Cipher.ENCRYPT_MODE, null) { c ->
      val ok = runCatching {
        c.updateAAD(id.toByteArray())
        val ct = c.doFinal(pw.toByteArray())
        blobs?.put(id, PwFormat.pack(c.iv, ct))
      }.isSuccess
      if (ok) PwSync.noteSaved(id, pw)
      version++
      if (!ok) Store.show("保存失败")
      done(ok)
    }
  }

  /** opens account [id]'s password after authentication; [got] only runs on success */
  fun open(act: FragmentActivity, id: String, title: String, got: (String) -> Unit) {
    init(act)
    val blob = PwFormat.unpack(blobs?.get(id))
    if (blob == null) {
      // from another device: shown after the same check, and moved into this device's Keystore with it
      val p = PwSync.pending(id) ?: return
      withCipher(act, title, Cipher.ENCRYPT_MODE, null) { c ->
        runCatching { c.updateAAD(id.toByteArray()); blobs?.put(id, PwFormat.pack(c.iv, c.doFinal(p.toByteArray()))) }
        version++
        got(p)
      }
      return
    }
    val (iv, ct) = blob
    withCipher(act, title, Cipher.DECRYPT_MODE, iv) { c ->
      runCatching { c.updateAAD(id.toByteArray()); String(c.doFinal(ct)) }
        .onSuccess(got).onFailure { Store.show("无法解开这个密码") }
    }
  }

  /** copies to the clipboard (sensitive) and clears it 30 s later */
  fun copy(ctx: Context, pw: String) {
    init(ctx)
    val c = clip ?: return
    if (!c.copy(pw, System.currentTimeMillis())) { Store.show("复制失败"); return }
    Store.show("已复制密码 · 30 秒后自动清除")
    Store.scope.launch { delay(c.ttlMs + 300); c.expire(System.currentTimeMillis()) }
  }
  /** back in the foreground: a clear that was due while away happens now */
  fun checkClipboard() { clip?.expire(System.currentTimeMillis()) }
}

/** 密码 on the account detail: 添加密码 / •••••• with 显示, 复制, 修改, 删除. */
@Composable
fun PasswordSection(accountId: String) {
  val ctx = LocalContext.current
  val act = ctx.fragmentActivity()
  val has = remember(PwVault.version, accountId) { PwVault.init(ctx); PwVault.has(accountId) }
  var shown by remember { mutableStateOf<String?>(null) }
  var editing by remember { mutableStateOf(false) }
  var askDelete by remember { mutableStateOf(false) }
  val hap = haptics()
  // hidden again as soon as the app leaves the front (also before the app-switcher thumbnail)
  LaunchedEffect(AppLock.resumed) { if (!AppLock.resumed) shown = null }
  LaunchedEffect(has) { if (!has) shown = null }
  // 「存密码」 right after adding this entry: open the field straight away
  LaunchedEffect(accountId) { if (Store.pwAutoEdit == accountId) { Store.pwAutoEdit = null; if (!has) editing = true } }
  // no screenshots / screen recording / app-switcher picture while it is on screen
  val secure = shown != null
  DisposableEffect(secure, act) {
    val w = act?.window
    if (secure) w?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    onDispose { if (secure) w?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
  }
  SectionLabel("密码")
  Column(Modifier.padding(horizontal = 20.dp).fillMaxWidth().glass(RoundedCornerShape(16.dp))) {
    if (!has) {
      Row(Modifier.fillMaxWidth().press(0.98f) { editing = true }.padding(horizontal = 14.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Outlined.Lock, null, Modifier.size(18.dp), tint = pal.accent)
        Spacer(Modifier.width(10.dp))
        T("添加密码", 16f, FontWeight.SemiBold, pal.accent, Modifier.weight(1f))
      }
    } else {
      Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(shown ?: "••••••••", Modifier.weight(1f), fontFamily = if (shown != null) FontFamily.Monospace else null, color = pal.primary, maxLines = 3)
        PwIcon(if (shown != null) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (shown != null) "隐藏密码" else "显示密码") {
          if (shown != null) shown = null else act?.let { PwVault.open(it, accountId, "查看密码") { p -> shown = p } }
        }
        PwIcon(Icons.Outlined.ContentCopy, "复制密码") {
          val s = shown
          if (s != null) { PwVault.copy(ctx, s); hap(CONFIRM) }
          else act?.let { PwVault.open(it, accountId, "复制密码") { p -> PwVault.copy(ctx, p); hap(CONFIRM) } }
        }
        PwIcon(Icons.Outlined.Edit, "修改密码") { shown = null; editing = true }
        PwIcon(Icons.Outlined.Delete, "删除密码", destructive = true) { askDelete = true }
      }
    }
  }
  T("存在这台设备的系统钥匙串里，查看要验证指纹、面部或锁屏密码；导出备份时可以勾选把它一起带走（每个密码验证一次），开着加密同步时还会端到端加密同步到你的其他设备（网页版看不到）。", 12f, color = pal.tertiary,
    modifier = Modifier.fillMaxWidth().padding(horizontal = 36.dp).padding(top = 6.dp))
  if (editing && !AppLock.blocking) PasswordDialog(has, { editing = false }) { pw ->
    act?.let { PwVault.save(it, accountId, pw) { ok -> if (ok) { editing = false; Store.show(if (has) "已修改密码" else "已保存密码") } } }
  }
  if (askDelete) Confirm("删除这个密码？", (if (Sync.on) "开了同步的其他设备上也会一起删除，" else "只删除保存的密码，") + "不影响你在那个网站上的账号。", "删除", { askDelete = false }) {
    PwVault.delete(accountId); shown = null; Store.show("已删除密码")
  }
}

@Composable
private fun PwIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, destructive: Boolean = false, fn: () -> Unit) {
  Icon(icon, label, Modifier.press(0.9f) { fn() }.padding(9.dp).size(20.dp), tint = if (destructive) pal.red else pal.accent)
}

/** enter a new password. The dialog is its own window: FLAG_SECURE there too. Text stays in this dialog only. */
@Composable
private fun PasswordDialog(replacing: Boolean, onDismiss: () -> Unit, onSave: (String) -> Unit) {
  var text by remember { mutableStateOf("") }
  var visible by remember { mutableStateOf(false) }
  DisposableEffect(Unit) { onDispose { text = "" } }
  GlassAlertDialog(onDismissRequest = onDismiss, title = { Text(if (replacing) "修改密码" else "添加密码") },
    properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
    text = {
      Column {
        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("密码") },
          visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
          trailingIcon = {
            Icon(if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (visible) "隐藏" else "显示",
              Modifier.press(0.9f) { visible = !visible }.padding(8.dp))
          })
        T("保存时需要验证一次；开着加密同步时会加密同步到你的其他设备。", 12f, color = pal.secondary, modifier = Modifier.padding(top = 8.dp))
      }
    },
    confirmButton = { TextButton({ if (text.isNotEmpty()) onSave(text) }, enabled = text.isNotEmpty()) { Text("保存") } },
    dismissButton = { TextButton(onDismiss) { Text("取消") } })
}

/** 存密码 for several entries added at once: the new entries in a short list, each with 添加密码; saving one moves on to the next. */
@Composable
fun PwBatchSheet(ids: List<String>) {
  val ctx = LocalContext.current
  val act = ctx.fragmentActivity()
  val list = ids.mapNotNull { Store.account(it) }
  val saved = remember(PwVault.version) { PwVault.init(ctx); ids.filter { PwVault.has(it) }.toSet() }
  var editing by remember { mutableStateOf<String?>(null) }
  SheetScroll {
    T("存密码", 22f, FontWeight.Bold, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp))
    list.forEach { a ->
      val done = a.id in saved
      Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).fillMaxWidth().press(0.98f, enabled = !done) { editing = a.id }
        .glass(RoundedCornerShape(18.dp)).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(a, 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
          T(a.name, 16f, FontWeight.SemiBold, lines = 1)
          a.handle?.let { T(Store.handleText(it), 13f, color = pal.secondary, lines = 1) }
        }
        if (done) {
          Icon(Icons.Filled.Check, null, Modifier.size(18.dp), tint = androidx.compose.ui.graphics.Color(0xFF30D158))
          Spacer(Modifier.width(4.dp)); T("已保存", 14f, FontWeight.SemiBold, androidx.compose.ui.graphics.Color(0xFF30D158))
        } else {
          Icon(Icons.Outlined.Lock, null, Modifier.size(18.dp), tint = pal.accent)
          Spacer(Modifier.width(4.dp)); T("添加密码", 14f, FontWeight.SemiBold, pal.accent)
        }
      }
    }
    T("密码存在这台设备上，导出备份时可以勾选带上；开着加密同步时还会加密同步到你的其他设备。不想存的可以跳过。", 12f, color = pal.tertiary,
      modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp).padding(top = 8.dp))
    Row(Modifier.padding(top = 18.dp).press { Store.pop() }.glass(RoundedCornerShape(50)).padding(horizontal = 22.dp, vertical = 10.dp)) {
      T("完成", 15f, FontWeight.SemiBold, pal.accent)
    }
  }
  val cur = editing
  if (cur != null && !AppLock.blocking) PasswordDialog(false, { editing = null }) { pw ->
    act?.let {
      PwVault.save(it, cur, pw) { ok ->
        if (!ok) return@save
        Store.show("已保存密码")
        // walk on to the next entry without a password
        editing = list.firstOrNull { x -> x.id != cur && x.id !in saved && !PwVault.has(x.id) }?.id
      }
    }
  }
}
