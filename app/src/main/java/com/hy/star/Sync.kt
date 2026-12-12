package com.hy.star

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.crypto.AEADBadTagException

// Same encrypted file as the web app and iOS: PBKDF2-SHA256 (310k) -> AES-GCM, stored in a private gist (Gitee or GitHub)
// or, apps only, on a WebDAV server (坚果云 etc.) as <server>/AccountAtlas/atlas.enc.json.
// WebDAV: provider "webdav", url = server folder (ends with /), user = account, token = 应用密码; gistId stays null.
// url / user are optional so configs saved by older builds still decode.
@Serializable
data class SyncConf(
  val provider: String? = null,
  val token: String,
  val salt: String,
  val key: String,
  val gistId: String? = null,
  val at: Double? = null,
  val url: String? = null,
  val user: String? = null,
)

class SyncError(msg: String) : Exception(msg)

object Sync {
  const val FILE = "atlas.enc.json"
  const val DESC = "星流账号 · 加密数据（只有同步密码能解开）"
  var state by mutableStateOf("off")     // off | idle | syncing | error
  var err by mutableStateOf("")
  var at by mutableDoubleStateOf(0.0)
  private var conf: SyncConf? = null
  private var key: ByteArray? = null
  private var busy = false
  private var again = false
  private var timer: Job? = null
  private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()

  val on get() = conf != null
  val provider get() = conf?.provider ?: "github"
  /** where the file lives, for the status line: 「存放在 …」 */
  val place get() = when (provider) {
    "gitee" -> "Gitee 私有 Gist"
    "webdav" -> davHost(conf?.url).let { h -> if ("jianguoyun" in h) "坚果云 WebDAV" else "WebDAV · $h" }
    else -> "GitHub 私有 Gist"
  }

  fun init() {
    val s = Store.prefs().getString("atlas.sync", null) ?: return
    val c = runCatching { JSON.decodeFromString(SyncConf.serializer(), s) }.getOrNull() ?: return
    conf = c; at = c.at ?: 0.0; state = "idle"
    key = runCatching { AtlasCrypto.unb64(c.key) }.getOrNull()
    if (key == null) { state = "error"; err = "本机的同步信息损坏，请重新开启" }
  }
  private fun persistConf() {
    val c = conf
    if (c != null) Store.prefs().edit().putString("atlas.sync", JSON.encodeToString(SyncConf.serializer(), c)).apply()
    else Store.prefs().edit().remove("atlas.sync").apply()
  }

  // MARK: api (blocking, call on IO)
  private fun api(path: String, method: String = "GET", body: JsonObject? = null, token: String, prov: String): JsonElement {
    val gitee = prov == "gitee"
    var url = (if (gitee) "https://gitee.com/api/v5" else "https://api.github.com") + path
    if (gitee && method == "GET") url += (if ("?" in url) "&" else "?") + "access_token=" + URLEncoder.encode(token, "UTF-8")
    val rb = Request.Builder().url(url).header("Cache-Control", "no-cache")
    val json = "application/json".toMediaType()
    if (gitee) {
      if (method != "GET") {
        val b = JsonObject((body ?: JsonObject(emptyMap())) + ("access_token" to JsonPrimitive(token)))
        rb.method(method, b.toString().toRequestBody(json))
      }
    } else {
      rb.header("Authorization", "Bearer $token").header("Accept", "application/vnd.github+json")
      if (body != null) rb.method(method, body.toString().toRequestBody(json))
    }
    val name = if (gitee) "Gitee" else "GitHub"
    val resp = try { http.newCall(rb.build()).execute() } catch (e: Exception) {
      throw SyncError("连不上 $name" + if (gitee) "" else "，国内网络建议改用 Gitee")
    }
    resp.use {
      val code = it.code
      if (code == 401) throw SyncError("令牌无效或已过期")
      if (code == 403 || code == 404) throw SyncError(if (gitee) "令牌没有 gists 权限" else "令牌没有 gist 权限")
      if (code !in 200..299) throw SyncError("$name 返回 $code")
      val t = it.body?.string() ?: ""
      return if (t.isBlank()) JsonNull else JSON.parseToJsonElement(t)
    }
  }
  private fun idOf(e: JsonElement?): String? = (e as? JsonPrimitive)?.contentOrNull
  private fun readGist(id: String, token: String, prov: String, file: String = FILE): String? {
    val g = api("/gists/$id", token = token, prov = prov) as? JsonObject ?: return null
    val f = (g["files"] as? JsonObject)?.get(file) as? JsonObject ?: return null
    val content = (f["content"] as? JsonPrimitive)?.contentOrNull
    val truncated = (f["truncated"] as? JsonPrimitive)?.booleanOrNull == true
    if (content != null && !truncated) return content
    val raw = (f["raw_url"] as? JsonPrimitive)?.contentOrNull ?: return null
    return http.newCall(Request.Builder().url(raw).build()).execute().use { it.body?.string() }
  }

  // MARK: WebDAV (blocking, call on IO)
  // GET / PUT with HTTP Basic auth; a strong ETag goes back as If-Match so two devices can't overwrite each other.
  // OkHttp sends any method name, so MKCOL needs no workaround.
  const val DAV_DIR = "AccountAtlas/"
  const val DAV_JIANGUOYUN = "https://dav.jianguoyun.com/dav/"
  /** 服务器地址 shortcuts on the WebDAV form, same order and wording as Sync.swift. A template's placeholder
   *  (NAS地址 / 你的域名 / 用户名 / 节点名 / 地址) is for the user to replace; 账号 and 密码 are never prefilled. */
  class DavPreset(val id: String, val name: String, val url: String, val template: Boolean, val hint: String)
  val DAV_PRESETS = listOf(
    DavPreset("jianguoyun", "坚果云", DAV_JIANGUOYUN, false, ""),
    DavPreset("synology", "群晖 NAS", "https://NAS地址:5006/", true, "在群晖套件中心安装 WebDAV Server 并开启 HTTPS（默认 5006 端口），账号密码用 DSM 账号；局域网也可以用 http://NAS地址:5005/。"),
    DavPreset("feiniu", "飞牛OS", "http://NAS地址:5005/", true, "在飞牛 OS 的 系统设置 › 文件服务 › WebDAV 打开服务（默认 HTTP 5005、HTTPS 5006），并在「设置可见文件夹范围」里把要同步的文件夹勾上；账号密码用飞牛 OS 的登录账号。局域网用 http://NAS地址:5005/，想加密传输就改成 https://NAS地址:5006/。"),
    DavPreset("nextcloud", "Nextcloud", "https://你的域名/remote.php/dav/files/用户名/", true, "把「你的域名」「用户名」换成自己的；密码建议用 Nextcloud 设置 › 安全 里生成的应用密码。"),
    DavPreset("alist", "AList", "http://地址:5244/dav/", true, "在 /dav/ 后面接上 AList 里挂载的存储路径；AList 用户权限里要打开 WebDAV 读取和 WebDAV 管理。"),
    DavPreset("infinicloud", "InfiniCLOUD", "https://节点名.teracloud.jp/dav/", true, "完整地址在 InfiniCLOUD 我的页面 › 外部应用连接 里查看；账号填连接 ID，密码填应用密码。"),
    DavPreset("koofr", "Koofr", "https://app.koofr.net/dav/Koofr", false, "账号填 Koofr 登录邮箱；密码要用 Koofr 网页版 偏好设置 › 密码 里生成的应用密码。"),
    DavPreset("pcloud", "pCloud", "https://webdav.pcloud.com", false, "账号密码就是 pCloud 登录邮箱和密码；欧洲区账号把地址改成 https://ewebdav.pcloud.com；开了两步验证的话，首次连接要在邮件里确认。"),
    DavPreset("custom", "自定义", "", false, ""),
  )
  private val DAV_PLACEHOLDERS = listOf("NAS地址", "你的域名", "用户名", "节点名", "地址")
  /** http:// only where iOS allows it too (NSAllowsLocalNetworking): IP addresses, .local names, single-label names */
  fun davLocalHost(host: String): Boolean {
    val h = host.trim('[', ']').lowercase()
    return h.contains(':') || Regex("""\d{1,3}(\.\d{1,3}){3}""").matches(h) || h.endsWith(".local") || !h.contains('.')
  }
  private class Remote(val text: String?, val etag: String? = null)

  fun davHost(url: String?): String = url?.toHttpUrlOrNull()?.host ?: "WebDAV"
  /** normalizes what the user typed: adds https:// when missing, always ends with / */
  fun davBase(raw: String): String {
    var s = raw.trim()
    if (s.isEmpty()) throw SyncError("请填写 WebDAV 服务器地址")
    if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) s = "https://$s"
    if (!s.endsWith("/")) s += "/"
    DAV_PLACEHOLDERS.firstOrNull { it in s }?.let { throw SyncError("把服务器地址里的「$it」换成你自己的") }
    val u = s.toHttpUrlOrNull() ?: throw SyncError("服务器地址格式不对")
    if (u.scheme == "http" && !davLocalHost(u.host)) throw SyncError("外网服务器请用 https://（http 只能用于局域网地址，如 192.168.x.x 或 nas.local）")
    return s
  }
  private fun davCall(rb: Request.Builder, user: String, pass: String): okhttp3.Response {
    rb.header("Authorization", Credentials.basic(user, pass, Charsets.UTF_8)).header("Cache-Control", "no-cache")
    return try { http.newCall(rb.build()).execute() } catch (e: Exception) { throw SyncError("连不上 WebDAV 服务器，检查服务器地址和网络") }
  }
  private fun davFail(code: Int, base: String): Nothing = throw SyncError(when (code) {
    401 -> if ("jianguoyun" in davHost(base)) "账号或应用密码不对（坚果云要用第三方应用密码，不是登录密码）"
           else "账号或密码不对（${davHost(base)}；有的服务要用应用密码，不是登录密码）"
    403 -> "WebDAV 拒绝访问（没有权限，或请求太频繁，稍后再试）"
    404, 409 -> "服务器地址不对，找不到这个目录"
    507 -> "WebDAV 空间已满"
    else -> "WebDAV 返回 $code"
  })
  /** null text = no file yet */
  private fun davRead(base: String, user: String, pass: String, file: String = FILE): Remote {
    davCall(Request.Builder().url(base + DAV_DIR + file), user, pass).use {
      // 坚果云 answers 409 (not 404) when the AccountAtlas folder itself doesn't exist yet
      if (it.code == 404 || it.code == 409) return Remote(null)
      if (it.code !in 200..299) davFail(it.code, base)
      return Remote(it.body?.string() ?: "", it.header("ETag"))
    }
  }
  /** MKCOL AccountAtlas/; 405 = it already exists */
  private fun davMkdir(base: String, user: String, pass: String) {
    davCall(Request.Builder().url(base + DAV_DIR).method("MKCOL", null), user, pass).use {
      if (it.code !in 200..299 && it.code != 405) davFail(it.code, base)
    }
  }
  /** false = 412, someone else wrote in between (read, merge and try again) */
  private fun davWrite(base: String, user: String, pass: String, content: String, etag: String?, mkdir: Boolean = true, file: String = FILE): Boolean {
    val rb = Request.Builder().url(base + DAV_DIR + file).put(content.toRequestBody("application/json; charset=utf-8".toMediaType()))
    // weak ETags (W/"…") never match If-Match, so only strong ones are sent back
    if (etag != null && !etag.startsWith("W/")) rb.header("If-Match", etag)
    davCall(rb, user, pass).use {
      if (it.code == 412) return false
      // folder missing (deleted on the server, or first write): create it once and retry
      if ((it.code == 404 || it.code == 409) && mkdir) { davMkdir(base, user, pass); return davWrite(base, user, pass, content, etag, false, file) }
      if (it.code !in 200..299) davFail(it.code, base)
      return true
    }
  }

  // MARK: card pictures on WebDAV (docs/card-backgrounds.md)
  // AccountAtlas/pics/<id>.bin = nonce(12) || ciphertext || tag(16), AES-GCM with the sync key. Content-addressed, so a
  // picture is never overwritten and needs no ETag. Gist / Gitee never carry pictures (file size limits).
  const val DAV_PICS = DAV_DIR + "pics/"
  private const val PICS_FOR = "atlas.sync.picsFor"
  private const val PICS_UP = "atlas.sync.picsUp"
  /** pics/ missing (first picture on this server): MKCOL it once and retry */
  private fun davPutPic(base: String, user: String, pass: String, id: String, blob: ByteArray, mkdir: Boolean = true) {
    val rb = Request.Builder().url("$base$DAV_PICS$id.bin").put(blob.toRequestBody("application/octet-stream".toMediaType()))
    davCall(rb, user, pass).use {
      if ((it.code == 404 || it.code == 409) && mkdir) {
        davCall(Request.Builder().url(base + DAV_PICS).method("MKCOL", null), user, pass).use { m -> if (m.code !in 200..299 && m.code != 405) davFail(m.code, base) }
        return davPutPic(base, user, pass, id, blob, false)
      }
      if (it.code !in 200..299) davFail(it.code, base)
    }
  }
  /** null = not on the server (the other device hasn't uploaded it yet; 坚果云 says 409 while pics/ doesn't exist) */
  private fun davGetPic(base: String, user: String, pass: String, id: String): ByteArray? {
    davCall(Request.Builder().url("$base$DAV_PICS$id.bin"), user, pass).use {
      if (it.code == 404 || it.code == 409) return null
      if (it.code !in 200..299) davFail(it.code, base)
      return it.body?.bytes()
    }
  }
  /** which pictures this device already put on this server: kept per sync config, so a new server / account / key starts over */
  private fun picsSig(c: SyncConf) = listOf(c.provider, c.url, c.user, c.salt).joinToString("|")
  private fun uploadedPics(c: SyncConf): MutableSet<String> {
    val p = Store.prefs()
    return if (p.getString(PICS_FOR, null) == picsSig(c)) (p.getStringSet(PICS_UP, null) ?: emptySet()).toMutableSet() else HashSet()
  }
  private fun clearUploadedPics() { Store.prefs().edit().remove(PICS_FOR).remove(PICS_UP).apply() }
  /** After the data file is merged and written: upload own pictures the server doesn't have from us yet, download the
   *  ones a card points at that aren't here. Never turns the status into an error: whatever fails is tried next run. */
  private suspend fun syncPics(c: SyncConf, k: ByteArray, d: AtlasData) {
    if (c.provider != "webdav") return
    val ids = picIds(d)
    if (ids.isEmpty()) return
    // same LAN-only http rule as when sync was turned on
    val base = runCatching { davBase(c.url ?: "") }.getOrNull() ?: return
    val user = c.user ?: return
    val up = uploadedPics(c); var changed = false
    try {
      for (id in ids) {
        if (CardPics.has(id)) {
          if (id in up) continue
          val sent = withContext(Dispatchers.IO) {
            val b = CardPics.bytes(id) ?: return@withContext false
            davPutPic(base, user, c.token, id, AtlasCrypto.sealBytes(b, k)); true
          }
          if (sent) { up += id; changed = true }
        } else {
          val blob = withContext(Dispatchers.IO) { davGetPic(base, user, c.token, id) } ?: continue
          val jpeg = withContext(Dispatchers.Default) { runCatching { AtlasCrypto.openBytes(blob, k) }.getOrNull() } ?: continue
          // content-addressed: only bytes that are this id are kept; storing it redraws the cards that wear it
          if (picId(jpeg) == id) CardPics.store(jpeg)
        }
      }
    } catch (_: Exception) {
      // offline / server refused: stop here, the rest waits for the next run
    }
    if (changed) Store.prefs().edit().putString(PICS_FOR, picsSig(c)).putStringSet(PICS_UP, HashSet(up)).apply()
  }

  private fun readRemote(c: SyncConf): Remote =
    if (c.provider == "webdav") davRead(c.url ?: "", c.user ?: "", c.token)
    else Remote(readGist(c.gistId ?: "", c.token, c.provider ?: "github"))
  private fun writeRemote(c: SyncConf, content: String, etag: String?): Boolean {
    if (c.provider == "webdav") return davWrite(c.url ?: "", c.user ?: "", c.token, content, etag)
    api("/gists/${c.gistId}", "PATCH", filesBody(content), c.token, c.provider ?: "github")
    return true
  }

  // MARK: run
  fun schedule() {
    if (conf == null) return
    timer?.cancel()
    timer = Store.scope.launch { delay(1200); run() }
  }

  fun runNow() { Store.scope.launch { run() } }

  suspend fun run() {
    val c = conf ?: return; val k = key ?: return
    if (c.provider == "webdav") { if (c.url == null || c.user == null) return } else if (c.gistId == null) return
    if (busy) { again = true; return }
    busy = true; state = "syncing"
    try {
      // read-merge-write; on WebDAV a 412 (another device wrote in between) reads again, the 3rd try writes without If-Match
      var tries = 0
      var synced: AtlasData
      while (true) {
        val r = withContext(Dispatchers.IO) { readRemote(c) }
        val text = r.text
        val remote = withContext(Dispatchers.Default) { text?.let { AtlasCrypto.openData(it, k) } ?: AtlasData() }
        // during the 操作演示 the screen shows sandbox data: sync only ever sees (and updates) the real data
        val local = Store.realData()
        val merged = Merge.merge(local, remote)
        synced = merged
        if (Merge.sig(merged) != Merge.sig(local)) Store.adopt(merged)
        // 验证码不写进 atlas.enc.json（web / iOS 重建数据时会把它整段丢掉），它走自己的加密文件
        val upload = merged.copy(otp = emptyList(), otpDeleted = emptyMap())
        val remoteNoOtp = remote.copy(otp = emptyList(), otpDeleted = emptyMap())
        if (text == null || remote.otp.isNotEmpty() || Merge.sig(upload) != Merge.sig(remoteNoOtp)) {
          val content = AtlasCrypto.sealData(upload, k, c.salt)
          val etag = if (tries < 2) r.etag else null
          if (!withContext(Dispatchers.IO) { writeRemote(c, content, etag) }) { tries++; continue }
        }
        break
      }
      state = "idle"; err = ""; at = nowMS(); conf = conf?.copy(at = at); persistConf()
      syncPics(c, k, synced)
      syncPw(c, k)
      syncOtp(c, k, synced)
    } catch (e: Exception) {
      state = "error"
      err = when (e) { is SyncError -> e.message ?: "同步失败"; is AEADBadTagException -> "同步密码不对"; is AtlasCrypto.BadFormat -> e.message!!; else -> "同步失败" }
    }
    busy = false
    if (again) { again = false; run() }
  }

  private fun filesBody(content: String, public: Boolean? = null, file: String = FILE, desc: String = DESC) = buildJsonObject {
    put("description", desc)
    if (public != null) put("public", public)
    put("files", buildJsonObject { put(file, buildJsonObject { put("content", content) }) })
  }

  // MARK: 密码同步 (PwSync.kt): the passwords' own encrypted file, never inside atlas.enc.json
  private var pwLooked: String? = null
  private var pwHinted = false
  /** after the data file: merge this device's password book with the cloud's. Never turns the status into an error. */
  private suspend fun syncPw(c: SyncConf, k: ByteArray) {
    try {
      var tries = 0
      while (true) {
        val r = withContext(Dispatchers.IO) { readPw(c) }
        val text = r.text
        // a file sealed under another 同步密码 (salt) can't be opened by anyone syncing now: it is replaced
        val remote = if (text == null || AtlasCrypto.saltOf(text) != c.salt) emptyMap()
          else withContext(Dispatchers.Default) { PwMerge.decode(String(AtlasCrypto.open(text, k), Charsets.UTF_8)) }
        val local = PwSync.book()
        val merged = PwMerge.merge(local, remote)
        if (merged != local) PwVault.applySynced(PwSync.adoptMerged(merged))
        val up = PwMerge.uploadable(merged)
        val stale = text == null || AtlasCrypto.saltOf(text) != c.salt
        if ((stale && up.isNotEmpty()) || (!stale && up != PwMerge.uploadable(remote))) {
          val content = AtlasCrypto.seal(PwMerge.encode(up).toByteArray(Charsets.UTF_8), k, c.salt)
          val etag = if (tries < 2) r.etag else null
          if (!withContext(Dispatchers.IO) { writePw(c, content, etag) }) { tries++; continue }
        }
        break
      }
    } catch (_: Exception) {
      // offline / server refused / unreadable file: the data sync is fine, passwords are tried again next run
    }
    // an older build's passwords are not in the book yet: they need one look (fingerprint) to be added
    if (!pwHinted) {
      pwHinted = true   // checked once per launch
      val n = PwVault.unsynced().size
      if (n > 0) { Store.show("本机有 $n 个密码还没加入同步，去 设置 › 加密同步 里加入") }
    }
  }
  private fun readPw(c: SyncConf): Remote {
    if (c.provider == "webdav") return davRead(c.url ?: "", c.user ?: "", c.token, PwSync.FILE)
    val prov = c.provider ?: "github"
    var id = PwSync.gistFor(c.gistId)
    if (id == null && pwLooked != c.gistId) {
      // once per run of the app: is there a pw gist from another device?
      val list = api("/gists?per_page=100", token = c.token, prov = prov) as? JsonArray ?: JsonArray(emptyList())
      id = idOf((list.firstOrNull { ((it as? JsonObject)?.get("files") as? JsonObject)?.containsKey(PwSync.FILE) == true } as? JsonObject)?.get("id"))
      pwLooked = c.gistId
      if (id != null) PwSync.setGist(c.gistId, id)
    }
    if (id == null) return Remote(null)
    return try { Remote(readGist(id, c.token, prov, PwSync.FILE)) } catch (e: SyncError) { PwSync.setGist(c.gistId, null); pwLooked = null; throw e }
  }
  private fun writePw(c: SyncConf, content: String, etag: String?): Boolean {
    if (c.provider == "webdav") return davWrite(c.url ?: "", c.user ?: "", c.token, content, etag, file = PwSync.FILE)
    val prov = c.provider ?: "github"
    val id = PwSync.gistFor(c.gistId)
    if (id != null) { api("/gists/$id", "PATCH", filesBody(content, file = PwSync.FILE, desc = PwSync.DESC), c.token, prov); return true }
    val made = api("/gists", "POST", filesBody(content, public = false, file = PwSync.FILE, desc = PwSync.DESC), c.token, prov) as? JsonObject
    idOf(made?.get("id"))?.let { PwSync.setGist(c.gistId, it) }
    return true
  }

  // MARK: 验证码同步 (OtpSync.kt): 与密码一样的办法 —— 自己的加密文件，绝不写进 atlas.enc.json
  private var otpLooked: String? = null
  /** after the data file: merge this device's verification codes with the cloud's. Never turns the status into an error. */
  private suspend fun syncOtp(c: SyncConf, k: ByteArray, merged: AtlasData) {
    try {
      var tries = 0
      while (true) {
        val r = withContext(Dispatchers.IO) { readOtp(c) }
        val text = r.text
        // 用另一个同步密码写过的文件（salt 不同）谁也打不开：按空处理，用现在的密码覆盖
        val stale = text == null || AtlasCrypto.saltOf(text) != c.salt
        val cloud = if (stale) OtpCloud()
          else withContext(Dispatchers.Default) { OtpSync.decode(String(AtlasCrypto.open(text, k), Charsets.UTF_8)) }

        // 墓碑归属现在由 AtlasData.otpDeleted 明确给出。旧版把验证码墓碑混在 deleted 里，
        // 只在「云端或本地还留着这一条」时认领一次（条目都不在了就不需要墓碑），随后写进本文件
        val both = cloud.otp.map { it.id }.toSet() + merged.otp.map { it.id }
        val legacy = merged.deleted.filterKeys { it in both }
        val localDel = HashMap(merged.otpDeleted).also { m -> for ((id, t) in legacy) m[id] = maxOf(m[id] ?: 0.0, t) }
        val out = OtpSync.merge(merged.otp, localDel, cloud.otp, cloud.del)

        val base = Store.realData()
        val next = base.copy(otp = out.otp, otpDeleted = out.del)
        if (next.otp != base.otp || next.otpDeleted != base.otpDeleted) Store.adopt(next)

        // 两边都还没有验证码时不建文件；有内容、或发生过删除，才写
        val nothing = out.otp.isEmpty() && out.del.isEmpty() && cloud.otp.isEmpty() && cloud.del.isEmpty()
        if (!nothing && (stale || out.otp != cloud.otp || out.del != cloud.del)) {
          val content = AtlasCrypto.seal(OtpSync.encode(out).toByteArray(Charsets.UTF_8), k, c.salt)
          val etag = if (tries < 2) r.etag else null
          if (!withContext(Dispatchers.IO) { writeOtp(c, content, etag) }) { tries++; continue }
        }
        break
      }
    } catch (_: Exception) {
      // 离线 / 服务器拒绝 / 文件读不出来：数据同步已经成功，验证码下次再试
    }
  }

  private fun readOtp(c: SyncConf): Remote {
    if (c.provider == "webdav") return davRead(c.url ?: "", c.user ?: "", c.token, OtpSync.FILE)
    val prov = c.provider ?: "github"
    var id = OtpSync.gistFor(c.gistId)
    if (id == null && otpLooked != c.gistId) {
      // once per run of the app: is there a verification-code gist from another device?
      val list = api("/gists?per_page=100", token = c.token, prov = prov) as? JsonArray ?: JsonArray(emptyList())
      id = idOf((list.firstOrNull { ((it as? JsonObject)?.get("files") as? JsonObject)?.containsKey(OtpSync.FILE) == true } as? JsonObject)?.get("id"))
      otpLooked = c.gistId
      if (id != null) OtpSync.setGist(c.gistId, id)
    }
    if (id == null) return Remote(null)
    return try { Remote(readGist(id, c.token, prov, OtpSync.FILE)) } catch (e: SyncError) { OtpSync.setGist(c.gistId, null); otpLooked = null; throw e }
  }

  private fun writeOtp(c: SyncConf, content: String, etag: String?): Boolean {
    if (c.provider == "webdav") return davWrite(c.url ?: "", c.user ?: "", c.token, content, etag, file = OtpSync.FILE)
    val prov = c.provider ?: "github"
    val id = OtpSync.gistFor(c.gistId)
    if (id != null) { api("/gists/$id", "PATCH", filesBody(content, file = OtpSync.FILE, desc = OtpSync.DESC), c.token, prov); return true }
    val made = api("/gists", "POST", filesBody(content, public = false, file = OtpSync.FILE, desc = OtpSync.DESC), c.token, prov) as? JsonObject
    idOf(made?.get("id"))?.let { OtpSync.setGist(c.gistId, it) }
    return true
  }

  /** returns true when existing data was found in the cloud */
  /** WebDAV: [raw] is the 应用密码, [url] / [user] the server and account */
  /** [known]: salt + key of a saved connection (reconnect without the 同步密码 when it is not stored) */
  suspend fun enable(raw: String, pass: String, prov: String, url: String? = null, user: String? = null, known: Pair<String, ByteArray>? = null): Boolean {
    val token = raw.trim()
    val dav = prov == "webdav"
    val base = if (dav) davBase(url ?: "") else null
    val u = user?.trim() ?: ""
    if (dav && u.isEmpty()) throw SyncError("请填写 WebDAV 账号")
    var gid: String? = null
    val existing: String? = if (dav) withContext(Dispatchers.IO) { davRead(base!!, u, token) }.text else {
      val list = withContext(Dispatchers.IO) { api("/gists?per_page=100", token = token, prov = prov) } as? JsonArray ?: JsonArray(emptyList())
      val g = list.firstOrNull { ((it as? JsonObject)?.get("files") as? JsonObject)?.containsKey(FILE) == true } as? JsonObject
      val id = g?.let { idOf(it["id"]) }
      if (id != null) { gid = id; withContext(Dispatchers.IO) { readGist(id, token, prov) } ?: throw SyncError("云端的同步文件损坏") } else null
    }
    val salt: String; val k: ByteArray; var found = false
    if (existing != null) {
      val text = existing
      val s = AtlasCrypto.saltOf(text) ?: throw SyncError("云端的同步文件损坏")
      val sd = runCatching { AtlasCrypto.unb64(s) }.getOrNull() ?: throw SyncError("云端的同步文件损坏")
      salt = s
      k = if (known != null && known.first == s) known.second
        else if (pass.isEmpty()) throw SyncError("请输入同步密码")
        else withContext(Dispatchers.Default) { AtlasCrypto.derive(pass, sd) }
      try { AtlasCrypto.open(text, k) } catch (e: Exception) { throw SyncError("同步密码不对（和第一次设置的不一样）") }
      found = true
    } else if (pass.isEmpty() && known != null) {
      salt = known.first; k = known.second
    } else {
      val b = AtlasCrypto.randomBytes(16)
      salt = AtlasCrypto.b64(b)
      k = withContext(Dispatchers.Default) { AtlasCrypto.derive(pass, b) }
    }
    // sample data stays on this device: it is taken out (without tombstones) before the first merge
    Store.realData().let { if (Demo.has(it)) Store.adopt(Demo.clear(it)) }
    if (dav) {
      // first device on this server: create AccountAtlas/ and put the file there now, so a bad address shows up here
      if (existing == null) withContext(Dispatchers.IO) {
        davMkdir(base!!, u, token)
        davWrite(base, u, token, AtlasCrypto.sealData(Store.data, k, salt), null)
      }
    } else if (gid == null) {
      val content = AtlasCrypto.sealData(Store.data, k, salt)
      val made = withContext(Dispatchers.IO) { api("/gists", "POST", filesBody(content, public = false), token, prov) } as? JsonObject
      gid = idOf(made?.get("id"))
    }
    conf = SyncConf(prov, token, salt, AtlasCrypto.b64(k), gid, 0.0, base, if (dav) u else null)
    clearUploadedPics()
    key = k; persistConf(); state = "idle"
    conf?.let { SavedConns.remember(saved(it, pass.ifEmpty { null })) }
    run()
    return found
  }

  private fun saved(c: SyncConf, pass: String?) =
    SavedConn(c.provider ?: "github", c.token, pass, c.salt, c.key, c.url, c.user, c.gistId, nowMS().toLong())

  /** 关闭同步: this device stops syncing, the connection is remembered (已保存的连接) */
  fun disable() {
    conf?.let { SavedConns.remember(saved(it, null)) }
    conf = null; key = null; state = "off"; err = ""; persistConf(); clearUploadedPics()
  }

  /** one tap on a saved connection: the normal enable path with the saved values */
  suspend fun reconnect(s: SavedConn): Boolean {
    val k = s.key?.let { runCatching { AtlasCrypto.unb64(it) }.getOrNull() }
    val known = if (s.salt != null && k != null) s.salt to k else null
    return enable(s.token, s.pass ?: "", s.provider, s.url, s.user, known)
  }
}
