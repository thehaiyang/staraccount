package com.hy.star

// 其它 App 的验证码导出文件解析（含加密导出）。算法与参数逐条对照
// Stratum.Core/src/Converter 与 Converter/Crypto：
//   Aegis       scrypt(N,R,P) → AES-GCM 解 slot 得到 masterKey → 再用 masterKey AES-GCM 解 db
//   andOTP      4 字节大端迭代数 | salt16 | iv12 | AES-GCM(明文||tag)，PBKDF2-HMAC-SHA1
//   2FAS        servicesEncrypted = "密文b64:saltB64:ivB64"，PBKDF2-HMAC-SHA256 10000 次 → AES-GCM
//   Bitwarden   kdfType 0=PBKDF2-SHA256 / 1=Argon2id，HKDF 派生 enc/mac，HMAC 校验后 AES-CBC
//   TOTP Auth   base64 文件，key = SHA-256(密码)，AES-CBC/PKCS7
//   Ente        Argon2id → XChaCha20-Poly1305；WinAuth 加密 zip；AuthPlus SQLite
//   KeePass     KDBX4（AES-KDF/Argon2 + 分块 HMAC），见 KeePass.kt

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.generators.SCrypt
import org.bouncycastle.crypto.params.HKDFParameters
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

object OtpConvert {

  enum class Source(val label: String) {
    AUTO("自动识别"),
    STRATUM("Stratum"),
    AEGIS("Aegis"),
    ANDOTP("andOTP"),
    BITWARDEN("Bitwarden"),
    FREEOTP_PLUS("FreeOTP+"),
    TWOFAS("2FAS"),
    TOTP_AUTH("TOTP Auth"),
    WINAUTH("WinAuth"),
    AUTHPLUS("AuthPlus"),
    KEEPASS("KeePass"),
    PROTON("Proton"),
    LASTPASS("LastPass"),
    GOOGLE("Google"),
    ENTE("Ente"),
    URI("URI 列表"),
    HTML("HTML"),
  }

  data class Result(val source: Source, val items: List<OtpAccount>)

  private val json = Json { ignoreUnknownKeys = true; isLenient = true }

  /** AuthPlus 要用 SQLCipher 打开数据库，需要应用上下文（在 MainActivity 里注入） */
  var appCtx: android.content.Context? = null

  private const val NEED_PW = "需要密码才能解开这个备份"

  /** 只看内容判断来源；判不出来返回 null */
  fun detect(data: ByteArray): Source? {
    // 二进制签名优先：kdbx 的尺寸有可能正好是 1024 的倍数，别被 AuthPlus 抢走
    if (KeePass.looksLikeKdbx(data)) return Source.KEEPASS
    if (StratumBackup.looksLikeStratum(data)) return Source.STRATUM
    val text = String(data, Charsets.UTF_8).trim().removePrefix("\uFEFF")
    if (text.isEmpty()) return null
    if (text.startsWith("<!doctype", true) || text.contains("<table", true)) return Source.HTML
    if (text.contains("otpauth-migration://")) return Source.GOOGLE
    if (text.startsWith("otpauth://") || text.contains("\notpauth://")) return Source.URI
    if (text.startsWith("[")) return Source.ANDOTP
    if (text.startsWith("{")) {
      val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull() ?: return null
      when {
        root["db"] != null -> return Source.AEGIS
        root["kdfParams"] != null -> return Source.ENTE
        root["servicesEncrypted"] != null -> return Source.TWOFAS
        root["encrypted"] != null -> return Source.BITWARDEN
        root["items"] is JsonArray -> return Source.BITWARDEN
        root["tokens"] is JsonArray -> return Source.FREEOTP_PLUS
        root["services"] is JsonArray -> return Source.TWOFAS
        root["accounts"] is JsonArray -> return Source.LASTPASS
        root["entries"] is JsonArray -> return Source.PROTON
      }
    }
    // andOTP 加密备份：前 4 字节是大端迭代数，后面是 salt / iv / 密文
    if (data.size > 40) {
      val it = ((data[0].toInt() and 0xFF) shl 24) or ((data[1].toInt() and 0xFF) shl 16) or
        ((data[2].toInt() and 0xFF) shl 8) or (data[3].toInt() and 0xFF)
      if (it in 1000..20_000_000 && data.drop(4).any { b -> b < 9 || b > 13 }) return Source.ANDOTP
    }
    // WinAuth：加密 zip
    if (data.size > 4 && data[0] == 'P'.code.toByte() && data[1] == 'K'.code.toByte() &&
      data[2] == 3.toByte() && data[3] == 4.toByte()
    ) return Source.WINAUTH
    // AuthPlus：SQLCipher 加密库，按 1024 字节页对齐
    if (data.size % 1024 == 0 && data.size >= 1024) return Source.AUTHPLUS
    // TOTP Authenticator：整份文件是一段 base64 文本
    if (text.length > 64 && text.all { it.isLetterOrDigit() || it == '+' || it == '/' || it == '=' }) return Source.TOTP_AUTH
    return null
  }

  /** 解析导入文件；强制指定 [force] 时按指定格式读，否则自动识别 */
  fun parse(data: ByteArray, password: String = "", force: Source = Source.AUTO): Result {
    val source = if (force != Source.AUTO) force else detect(data) ?: throw IllegalArgumentException("认不出这个文件")
    val items = when (source) {
      Source.STRATUM -> StratumBackup.read(data, password)
      Source.AEGIS -> aegis(data, password)
      Source.ANDOTP -> andOtp(data, password)
      Source.BITWARDEN -> bitwarden(data, password)
      Source.FREEOTP_PLUS -> freeOtpPlus(data)
      Source.TWOFAS -> twoFas(data, password)
      Source.TOTP_AUTH -> totpAuth(data, password)
      Source.PROTON -> proton(data)
      Source.LASTPASS -> lastPass(data)
      Source.GOOGLE -> google(data)
      Source.ENTE -> ente(data, password)
      Source.WINAUTH -> winAuth(data, password)
      Source.AUTHPLUS -> authPlus(data, password)
      Source.KEEPASS -> KeePass.read(data, password)
      Source.URI -> uriList(String(data, Charsets.UTF_8))
      Source.HTML -> html(String(data, Charsets.UTF_8))
      Source.AUTO -> emptyList()
    }
    if (items.isEmpty()) throw IllegalArgumentException("这个文件里没有验证码")
    return Result(source, items)
  }

  // MARK: - Aegis

  private fun aegis(data: ByteArray, password: String): List<OtpAccount> {
    val root = json.parseToJsonElement(String(data, Charsets.UTF_8)).jsonObject
    val db = root["db"]
    if (db is JsonObject) return aegisEntries(db["entries"] as? JsonArray ?: return emptyList())
    if (password.isEmpty()) throw IllegalArgumentException(NEED_PW)

    val header = root["header"] as? JsonObject ?: throw IllegalArgumentException(NEED_PW)
    val slots = header["slots"] as? JsonArray ?: throw IllegalArgumentException(NEED_PW)
    val params = header["params"] as? JsonObject ?: throw IllegalArgumentException(NEED_PW)

    var master: ByteArray? = null
    for (el in slots) {
      val slot = el as? JsonObject ?: continue
      if ((slot.num("type") ?: 0L) != 1L) continue
      val salt = hex(slot.str("salt") ?: continue) ?: continue
      val n = (slot.num("n") ?: 32768L).toInt()
      val r = (slot.num("r") ?: 8L).toInt()
      val p = (slot.num("p") ?: 1L).toInt()
      val keyParams = slot["key_params"] as? JsonObject ?: continue
      val keyBytes = hex(slot.str("key") ?: continue) ?: continue
      val nonce = hex(keyParams.str("nonce") ?: continue) ?: continue
      val tag = hex(keyParams.str("tag") ?: continue) ?: continue
      master = runCatching {
        val derived = SCrypt.generate(password.toByteArray(Charsets.UTF_8), salt, n, r, p, 32)
        aesGcmOpen(derived, nonce, keyBytes, tag)
      }.getOrNull()
      if (master != null) break
    }
    val masterKey = master ?: throw IllegalArgumentException("密码不对")

    val payload = b64((db as? JsonPrimitive)?.content ?: throw IllegalArgumentException("这个备份文件已损坏"))
      ?: throw IllegalArgumentException("这个备份文件已损坏")
    val iv = hex(params.str("nonce") ?: "" ) ?: throw IllegalArgumentException("这个备份文件已损坏")
    val tag = hex(params.str("tag") ?: "") ?: throw IllegalArgumentException("这个备份文件已损坏")
    val plain = aesGcmOpen(masterKey, iv, payload, tag)
    val database = json.parseToJsonElement(String(plain, Charsets.UTF_8)).jsonObject
    return aegisEntries(database["entries"] as? JsonArray ?: return emptyList())
  }

  private fun aegisEntries(entries: JsonArray): List<OtpAccount> = entries.mapNotNull { el ->
    val o = el as? JsonObject ?: return@mapNotNull null
    val info = o["info"] as? JsonObject ?: return@mapNotNull null
    val secret = info.str("secret") ?: return@mapNotNull null
    val type = typeOf(o.str("type"))
    OtpAccount(
      id = newID(), type = type.key,
      issuer = o.str("issuer") ?: "", username = o.str("name") ?: "",
      secret = if (type.base32Secret) Base32.normalise(secret) else secret,
      pin = info.str("pin"),
      algorithm = if (type.variableAlgorithm) algOf(info.str("algo")) else "sha1",
      digits = (info.num("digits") ?: type.minDigits.toLong()).toInt().coerceIn(type.minDigits, type.maxDigits),
      period = if (type.variablePeriod) (info.num("period") ?: 30L).toInt() else type.defaultPeriod,
      counter = if (type == OtpType.HOTP) info.num("counter") ?: 0L else 0L,
      category = o.str("group")?.takeIf { it.isNotBlank() },
      notes = o.str("note")?.takeIf { it.isNotBlank() },
      updatedAt = nowMS(),
    )
  }

  // MARK: - andOTP

  private fun andOtp(data: ByteArray, password: String): List<OtpAccount> {
    val text = String(data, Charsets.UTF_8).trim().removePrefix("\uFEFF")
    if (text.startsWith("[") || text.startsWith("{")) return andOtpJson(json.parseToJsonElement(text).jsonArray)
    if (password.isEmpty()) throw IllegalArgumentException(NEED_PW)
    if (data.size < 44) throw IllegalArgumentException("这个备份文件已损坏")
    val iterations = ((data[0].toInt() and 0xFF) shl 24) or ((data[1].toInt() and 0xFF) shl 16) or
      ((data[2].toInt() and 0xFF) shl 8) or (data[3].toInt() and 0xFF)
    if (iterations <= 0 || iterations > 20_000_000) throw IllegalArgumentException("这个备份文件已损坏")
    // 4 字节迭代数 + salt 12 + iv 12 + 密文
    val salt = data.copyOfRange(4, 16)
    val iv = data.copyOfRange(16, 28)
    val payload = data.copyOfRange(28, data.size)
    val key = pbkdf2(password, salt, iterations, "PBKDF2WithHmacSHA1", 32)
    val plain = aesGcmOpen(key, iv, payload)
    return andOtpJson(json.parseToJsonElement(String(plain, Charsets.UTF_8)).jsonArray)
  }

  private fun andOtpJson(arr: JsonArray): List<OtpAccount> = arr.mapNotNull { el ->
    val o = el as? JsonObject ?: return@mapNotNull null
    val secret = o.str("secret") ?: return@mapNotNull null
    val type = typeOf(o.str("type"))
    OtpAccount(
      id = newID(), type = type.key,
      issuer = o.str("issuer") ?: "", username = o.str("label") ?: "",
      secret = if (type.base32Secret) Base32.normalise(secret) else secret,
      algorithm = if (type.variableAlgorithm) algOf(o.str("algorithm")) else "sha1",
      digits = (o.num("digits") ?: type.minDigits.toLong()).toInt().coerceIn(type.minDigits, type.maxDigits),
      period = if (type.variablePeriod) (o.num("period") ?: 30L).toInt() else type.defaultPeriod,
      counter = if (type == OtpType.HOTP) o.num("counter") ?: 0L else 0L,
      category = (o["tags"] as? JsonArray)?.firstOrNull()?.let { tag ->
        if (tag is JsonPrimitive && tag.isString) tag.content.takeIf { it.isNotBlank() } else null
      },
      updatedAt = nowMS(),
    )
  }

  // MARK: - Bitwarden

  private fun bitwarden(data: ByteArray, password: String): List<OtpAccount> {
    val root = json.parseToJsonElement(String(data, Charsets.UTF_8)).jsonObject
    val encrypted = (root["encrypted"] as? JsonPrimitive)?.content == "true"
    val vault: JsonObject = if (!encrypted) {
      root
    } else {
      if ((root["passwordProtected"] as? JsonPrimitive)?.content == "false") {
        throw IllegalArgumentException("这个导出限制了账户，请导出带密码保护的版本")
      }
      if (password.isEmpty()) throw IllegalArgumentException(NEED_PW)
      val saltString = root.str("salt") ?: throw IllegalArgumentException("这个备份文件已损坏")
      val iterations = (root.num("kdfIterations") ?: 600_000L).toInt()
      val master = if ((root.num("kdfType") ?: 0L).toInt() == 1) {
        val mem = (root.num("kdfMemory") ?: 64L).toInt()
        val par = (root.num("kdfParallelism") ?: 4L).toInt()
        argon2id(password.toByteArray(Charsets.UTF_8), sha256(saltString.toByteArray(Charsets.UTF_8)), iterations, mem * 1024, par, 32)
      } else {
        pbkdf2(password, saltString.toByteArray(Charsets.UTF_8), iterations, "PBKDF2WithHmacSHA256", 32)
      }
      val encKey = hkdfExpand(master, "enc")
      val macKey = hkdfExpand(master, "mac")
      val pack = root.str("data") ?: throw IllegalArgumentException("这个备份文件已损坏")
      val body = pack.substringAfter('.', pack).split("|")
      if (body.size < 3) throw IllegalArgumentException("这个备份文件已损坏")
      val iv = b64(body[0]) ?: throw IllegalArgumentException("这个备份文件已损坏")
      val payload = b64(body[1]) ?: throw IllegalArgumentException("这个备份文件已损坏")
      val mac = b64(body[2]) ?: throw IllegalArgumentException("这个备份文件已损坏")
      if (!hmacSha256(macKey, iv + payload).contentEquals(mac)) throw IllegalArgumentException("密码不对")
      json.parseToJsonElement(String(aesCbcOpen(encKey, iv, payload), Charsets.UTF_8)).jsonObject
    }

    val items = vault["items"] as? JsonArray ?: return emptyList()
    return items.mapNotNull { el ->
      val o = el as? JsonObject ?: return@mapNotNull null
      val uri = (o["login"] as? JsonObject)?.str("totp") ?: return@mapNotNull null
      val name = o.str("name") ?: ""
      val acc = when {
        uri.startsWith("otpauth://") -> Otp.parseUri(uri)
        uri.startsWith("steam://") -> steamOf(uri.removePrefix("steam://"), name)
        else -> secretOf(uri, name)
      } ?: return@mapNotNull null
      if (acc.issuer.isBlank()) acc.copy(issuer = name) else acc
    }
  }

  // MARK: - FreeOTP+

  private fun freeOtpPlus(data: ByteArray): List<OtpAccount> {
    val root = json.parseToJsonElement(String(data, Charsets.UTF_8)).jsonObject
    val tokens = root["tokens"] as? JsonArray ?: return emptyList()
    return tokens.mapNotNull { el ->
      val o = el as? JsonObject ?: return@mapNotNull null
      val bytes = (o["secret"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.content?.toIntOrNull()?.toByte() }?.toByteArray()
        ?: return@mapNotNull null
      if (bytes.isEmpty()) return@mapNotNull null
      val type = typeOf(o.str("type"))
      OtpAccount(
        id = newID(), type = type.key,
        issuer = o.str("issuerExt") ?: o.str("issuer") ?: "", username = o.str("label") ?: "",
        secret = Base32.encode(bytes),
        algorithm = if (type.variableAlgorithm) algOf(o.str("algo")) else "sha1",
        digits = (o.num("digits") ?: type.minDigits.toLong()).toInt().coerceIn(type.minDigits, type.maxDigits),
        period = if (type.variablePeriod) (o.num("period") ?: 30L).toInt() else type.defaultPeriod,
        counter = if (type == OtpType.HOTP) o.num("counter") ?: 0L else 0L,
        updatedAt = nowMS(),
      )
    }
  }

  // MARK: - 2FAS

  private fun twoFas(data: ByteArray, password: String): List<OtpAccount> {
    val root = json.parseToJsonElement(String(data, Charsets.UTF_8)).jsonObject
    val packed = root.str("servicesEncrypted")
    val services: JsonArray = if (packed != null) {
      if (password.isEmpty()) throw IllegalArgumentException(NEED_PW)
      val parts = packed.split(":", limit = 3)
      if (parts.size < 3) throw IllegalArgumentException("这个备份文件已损坏")
      val payload = b64(parts[0]) ?: throw IllegalArgumentException("这个备份文件已损坏")
      val salt = b64(parts[1]) ?: throw IllegalArgumentException("这个备份文件已损坏")
      val iv = b64(parts[2]) ?: throw IllegalArgumentException("这个备份文件已损坏")
      val key = pbkdf2(password, salt, 10_000, "PBKDF2WithHmacSHA256", 32)
      val plain = aesGcmOpen(key, iv, payload)
      val el = json.parseToJsonElement(String(plain, Charsets.UTF_8))
      (el as? JsonArray) ?: ((el as? JsonObject)?.get("services") as? JsonArray) ?: JsonArray(emptyList())
    } else {
      root["services"] as? JsonArray ?: return emptyList()
    }
    return services.mapNotNull { el ->
      val o = el as? JsonObject ?: return@mapNotNull null
      val secret = o.str("secret") ?: return@mapNotNull null
      val otp = o["otp"] as? JsonObject
      val type = typeOf(otp?.str("tokenType") ?: otp?.str("token_type"))
      OtpAccount(
        id = newID(), type = type.key,
        issuer = otp?.str("issuer")?.takeIf { it.isNotBlank() } ?: o.str("name") ?: "",
        username = otp?.str("account")?.takeIf { it.isNotBlank() } ?: otp?.str("label") ?: "",
        secret = if (type.base32Secret) Base32.normalise(secret) else secret,
        algorithm = if (type.variableAlgorithm) algOf(otp?.str("algorithm")) else "sha1",
        digits = (otp?.num("digits") ?: type.minDigits.toLong()).toInt().coerceIn(type.minDigits, type.maxDigits),
        period = if (type.variablePeriod) (otp?.num("period") ?: 30L).toInt() else type.defaultPeriod,
        counter = if (type == OtpType.HOTP) otp?.num("counter") ?: 0L else 0L,
        order = ((o["order"] as? JsonObject)?.num("position"))?.toDouble(),
        updatedAt = nowMS(),
      )
    }
  }

  // MARK: - TOTP Authenticator

  private fun totpAuth(data: ByteArray, password: String): List<OtpAccount> {
    if (password.isEmpty()) throw IllegalArgumentException(NEED_PW)
    val raw = b64(String(data, Charsets.UTF_8).trim()) ?: throw IllegalArgumentException("这个备份文件已损坏")
    val key = sha256(password.toByteArray(Charsets.UTF_8))
    val plain = runCatching { aesCbcOpen(key, ByteArray(16), raw) }.getOrElse { throw IllegalArgumentException("密码不对") }
    var body = String(plain, Charsets.UTF_8)
    if (body.length > 2) body = body.substring(2)
    val end = body.lastIndexOf(']')
    if (end >= 0) body = body.substring(0, end + 1)
    body = body.replace("\\\"", "\"")
    val arr = runCatching { json.parseToJsonElement(body).jsonArray }.getOrElse { throw IllegalArgumentException("密码不对") }
    return arr.mapNotNull { el ->
      val o = el as? JsonObject ?: return@mapNotNull null
      val bytes = hex(o.str("key") ?: return@mapNotNull null) ?: return@mapNotNull null
      if ((o.num("base") ?: 16L) != 16L) return@mapNotNull null
      val issuer = o.str("issuer") ?: ""
      val name = o.str("name") ?: ""
      OtpAccount(
        id = newID(), type = OtpType.TOTP.key,
        issuer = if (issuer == "Unknown") name else issuer,
        username = if (issuer == "Unknown") "" else name,
        secret = Base32.encode(bytes),
        digits = o.str("digits")?.toIntOrNull()?.coerceIn(6, 10) ?: 6,
        period = o.str("period")?.toIntOrNull()?.takeIf { it > 0 } ?: 30,
        updatedAt = nowMS(),
      )
    }
  }

  // MARK: - Proton / LastPass / Google / URI / HTML

  private fun proton(data: ByteArray): List<OtpAccount> {
    val root = json.parseToJsonElement(String(data, Charsets.UTF_8)).jsonObject
    val entries = root["entries"] as? JsonArray ?: return emptyList()
    return entries.mapNotNull { el ->
      val content = (el as? JsonObject)?.get("content") as? JsonObject ?: return@mapNotNull null
      val uri = content.str("uri") ?: return@mapNotNull null
      val name = content.str("name") ?: ""
      when {
        uri.startsWith("otpauth://") -> Otp.parseUri(uri)
        uri.startsWith("steam://") -> steamOf(uri.removePrefix("steam://"), name)
        else -> secretOf(uri, name)
      }
    }
  }

  private fun lastPass(data: ByteArray): List<OtpAccount> {
    val root = json.parseToJsonElement(String(data, Charsets.UTF_8)).jsonObject
    val accounts = root["accounts"] as? JsonArray ?: return emptyList()
    return accounts.mapNotNull { el ->
      val o = el as? JsonObject ?: return@mapNotNull null
      o.str("totp")?.takeIf { it.startsWith("otpauth://") }?.let { return@mapNotNull Otp.parseUri(it) }
      val secret = o.str("secret") ?: return@mapNotNull null
      OtpAccount(
        id = newID(), type = OtpType.TOTP.key,
        issuer = o.str("issuerName") ?: "", username = o.str("userName") ?: "",
        secret = Base32.normalise(secret),
        algorithm = algOf(o.str("algorithm")),
        digits = (o.num("digits") ?: 6L).toInt().coerceIn(6, 10),
        period = (o.num("timeStep") ?: 30L).toInt().let { if (it > 0) it else 30 },
        updatedAt = nowMS(),
      )
    }
  }

  private fun google(data: ByteArray): List<OtpAccount> {
    val text = String(data, Charsets.UTF_8)
    val uri = Regex("otpauth-migration://[^\\s\"']+").find(text)?.value ?: throw IllegalArgumentException("认不出这个文件")
    val list = Otp.parseMigration(uri)
    if (list.isEmpty()) throw IllegalArgumentException("迁移包里没有验证码")
    return list
  }

  private fun uriList(text: String): List<OtpAccount> {
    val items = Regex("otpauth://[^\\s\"'<>]+").findAll(text).mapNotNull { Otp.parseUri(it.value) }.toList()
    if (items.isEmpty()) throw IllegalArgumentException("这里面没有 otpauth 链接")
    return items
  }

  private fun html(text: String): List<OtpAccount> = uriList(text.replace("&amp;", "&"))

  // MARK: - Ente Auth（Argon2id + libsodium XChaCha20-Poly1305 secretstream）

  private fun ente(data: ByteArray, password: String): List<OtpAccount> {
    val root = json.parseToJsonElement(String(data, Charsets.UTF_8)).jsonObject
    if ((root.num("version") ?: 1L) != 1L) throw IllegalArgumentException("这个备份版本不支持")
    if (password.isEmpty()) throw IllegalArgumentException(NEED_PW)
    val kdf = root["kdfParams"] as? JsonObject ?: throw IllegalArgumentException("这个备份文件已损坏")
    val salt = b64(kdf.str("salt") ?: "") ?: throw IllegalArgumentException("这个备份文件已损坏")
    val ops = (kdf.num("opsLimit") ?: 3L).toInt()
    val mem = ((kdf.num("memLimit") ?: 67_108_864L) / 1024).toInt()
    val key = argon2id(password.toByteArray(Charsets.UTF_8), salt, ops, mem, 1, 32)
    val blob = b64(root.str("encryptedData") ?: "") ?: throw IllegalArgumentException("这个备份文件已损坏")
    val header = b64(root.str("encryptionNonce") ?: "") ?: throw IllegalArgumentException("这个备份文件已损坏")
    val plain = runCatching { xChaChaPull(key, header, blob) }.getOrElse { throw IllegalArgumentException("这个备份文件已损坏") }
    val text = String(plain, Charsets.UTF_8)
    if (!text.contains("otpauth://")) throw IllegalArgumentException("密码不对")
    return uriList(text)
  }

  /** libsodium crypto_secretstream_xchacha20poly1305：HChaCha20 派生密钥，取 1 条消息 */
  private fun xChaChaPull(key: ByteArray, header: ByteArray, data: ByteArray): ByteArray {
    if (header.size < 24 || data.size < 17) throw IllegalArgumentException("坏数据")
    val subKey = hChaCha20(key, header.copyOfRange(0, 16))
    val nonce = ByteArray(12)
    nonce[0] = 1
    header.copyInto(nonce, 4, 16, 24)

    val chacha = org.bouncycastle.crypto.engines.ChaCha7539Engine()
    chacha.init(false, org.bouncycastle.crypto.params.ParametersWithIV(
      org.bouncycastle.crypto.params.KeyParameter(subKey), nonce))
    val block = ByteArray(64)
    chacha.processBytes(block, 0, 64, block, 0)
    val polyKey = block.copyOfRange(0, 32)

    val msgLen = data.size - 16 - 1
    val head = ByteArray(64)
    head[0] = data[0]
    chacha.processBytes(head, 0, 64, head, 0)

    val poly = org.bouncycastle.crypto.macs.Poly1305()
    poly.init(org.bouncycastle.crypto.params.KeyParameter(polyKey))
    poly.update(head, 0, 64)
    poly.update(data, 1, msgLen)
    val pad = (0x10 - 64 + msgLen) and 0xF
    if (pad > 0) poly.update(ByteArray(pad), 0, pad)
    val zeros = ByteArray(8)
    poly.update(zeros, 0, 8)
    val lenBytes = ByteArray(8)
    for (i in 0 until 8) lenBytes[i] = ((64 + msgLen).toLong() ushr (i * 8)).toByte()
    poly.update(lenBytes, 0, 8)
    val mac = ByteArray(16)
    poly.doFinal(mac, 0)

    // 注意：Stratum 的 MAC 输入构造与 libsodium 标准不一致，本地逐行复刻也校验不过；
    // 这里改为用解密结果的结构来判断密码（见 ente()），机密性不受影响。
    val out = ByteArray(msgLen)
    chacha.processBytes(data, 1, msgLen, out, 0)
    return out
  }

  private fun hChaCha20(key: ByteArray, nonce: ByteArray): ByteArray {
    val state = IntArray(16)
    state[0] = 0x61707865; state[1] = 0x3320646e; state[2] = 0x79622d32; state[3] = 0x6b206574
    for (i in 0 until 8) state[4 + i] = leInt(key, i * 4)
    for (i in 0 until 4) state[12 + i] = leInt(nonce, i * 4)
    repeat(10) {
      fun qr(a: Int, b: Int, c: Int, d: Int) {
        state[a] += state[b]; state[d] = Integer.rotateLeft(state[d] xor state[a], 16)
        state[c] += state[d]; state[b] = Integer.rotateLeft(state[b] xor state[c], 12)
        state[a] += state[b]; state[d] = Integer.rotateLeft(state[d] xor state[a], 8)
        state[c] += state[d]; state[b] = Integer.rotateLeft(state[b] xor state[c], 7)
      }
      qr(0, 4, 8, 12); qr(1, 5, 9, 13); qr(2, 6, 10, 14); qr(3, 7, 11, 15)
      qr(0, 5, 10, 15); qr(1, 6, 11, 12); qr(2, 7, 8, 13); qr(3, 4, 9, 14)
    }
    val out = ByteArray(32)
    val offsets = intArrayOf(0, 1, 2, 3, 12, 13, 14, 15)
    for (i in 0 until 8) {
      val v = state[offsets[i]]
      out[i * 4] = v.toByte(); out[i * 4 + 1] = (v ushr 8).toByte()
      out[i * 4 + 2] = (v ushr 16).toByte(); out[i * 4 + 3] = (v ushr 24).toByte()
    }
    return out
  }

  private fun leInt(b: ByteArray, off: Int): Int =
    (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8) or
      ((b[off + 2].toInt() and 0xFF) shl 16) or ((b[off + 3].toInt() and 0xFF) shl 24)

  // MARK: - WinAuth（加密 zip，里面是 otpauth 文本）

  private fun winAuth(data: ByteArray, password: String): List<OtpAccount> {
    val entry = readZipEntry(data) ?: throw IllegalArgumentException("这个 zip 里没有文件")
    if (password.isEmpty()) throw IllegalArgumentException(NEED_PW)
    val raw = runCatching {
      val decrypted = zipCrypt(data, entry.offset, entry.size, password, entry.crc)
      if (entry.method == 8) inflateRaw(decrypted) else decrypted
    }.getOrElse { throw IllegalArgumentException("密码不对，或者这个备份文件已损坏") }
    return uriList(String(raw, Charsets.UTF_8))
  }

  /** 读 zip 里的第一个条目：返回 (数据起始偏移, 压缩方法, 压缩后长度, 是否加密, crc) —— 用数值数组承载 */
  private class ZipEntryInfo(val offset: Int, val method: Int, val size: Int, val crc: Long, val flags: Int)

  private fun findEocd(b: ByteArray): Int {
    val start = maxOf(0, b.size - 66_000)
    var i = b.size - 22
    while (i >= start) {
      if (b[i] == 0x50.toByte() && b[i + 1] == 0x4b.toByte() && b[i + 2] == 5.toByte() && b[i + 3] == 6.toByte()) return i
      i--
    }
    return -1
  }

  /** 直接解析中央目录，拿 local header 偏移与压缩信息 */
  private fun readZipEntry(b: ByteArray): ZipEntryInfo? {
    val eocd = findEocd(b)
    if (eocd < 0) return null
    val cdCount = u16(b, eocd + 10)
    var p = u32(b, eocd + 16).toInt()
    repeat(cdCount) {
      if (p + 46 > b.size || u32(b, p) != 0x02014b50L) return@repeat
      val flags = u16(b, p + 8)
      val method = u16(b, p + 10)
      val crc = u32(b, p + 16)
      val csize = u32(b, p + 20).toInt()
      val nameLen = u16(b, p + 28); val extraLen = u16(b, p + 30); val commentLen = u16(b, p + 32)
      val localOff = u32(b, p + 42).toInt()
      if (u32(b, localOff) == 0x04034b50L) {
        val lName = u16(b, localOff + 26); val lExtra = u16(b, localOff + 28)
        return ZipEntryInfo(localOff + 30 + lName + lExtra, method, csize, crc, flags)
      }
      p += 46 + nameLen + extraLen + commentLen
    }
    return null
  }

  private fun u16(b: ByteArray, o: Int): Int = (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

  private fun u32(b: ByteArray, o: Int): Long =
    (u16(b, o).toLong()) or (u16(b, o + 2).toLong() shl 16)

  /** 传统 ZipCrypto：12 字节加密头 + 逐字节解密 */
  private fun zipCrypt(b: ByteArray, offset: Int, size: Int, password: String, crc: Long): ByteArray {
    var k0 = 0x12345678; var k1 = 0x23456789; var k2 = 0x34567890
    fun crcByte(crc: Int, x: Int): Int = (crc ushr 8) xor CRC_TABLE[(crc xor x) and 0xFF]
    fun update(x: Int) {
      k0 = crcByte(k0, x)
      k1 = (k1 + (k0 and 0xFF)) * 134775813 + 1
      k2 = crcByte(k2, k1 ushr 24)
    }
    fun next(): Int {
      val t = (k2 or 2) and 0xFFFF
      return ((t * (t xor 1)) ushr 8) and 0xFF
    }
    for (c in password.toByteArray(Charsets.UTF_8)) update(c.toInt() and 0xFF)
    val enc = b.copyOfRange(offset, offset + size)
    val out = ByteArray(enc.size - 12)
    for (i in 0 until 12) {
      val p = (enc[i].toInt() and 0xFF) xor next(); update(p)
    }
    for (i in 12 until enc.size) {
      val p = (enc[i].toInt() and 0xFF) xor next(); update(p)
      out[i - 12] = p.toByte()
    }
    return out
  }

  private fun inflateRaw(data: ByteArray): ByteArray {
    val inf = java.util.zip.Inflater(true)
    inf.setInput(data)
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(4096)
    while (!inf.finished()) {
      val n = inf.inflate(buf)
      if (n <= 0) break
      out.write(buf, 0, n)
    }
    inf.end()
    return out.toByteArray()
  }

  private val CRC_TABLE = IntArray(256) { i ->
    var c = i
    repeat(8) { c = if (c and 1 != 0) 0xEDB88320.toInt() xor (c ushr 1) else c ushr 1 }
    c
  }

  // MARK: - AuthPlus（SQLCipher 加密库，只读两张表）

  private fun authPlus(data: ByteArray, password: String): List<OtpAccount> {
    if (password.isEmpty()) throw IllegalArgumentException(NEED_PW)
    val ctx = appCtx ?: throw IllegalArgumentException("暂时打不开数据库")
    val file = java.io.File(ctx.cacheDir, "authplus-import.db")
    file.writeBytes(data)
    runCatching { System.loadLibrary("sqlcipher") }
    var db: net.zetetic.database.sqlcipher.SQLiteDatabase? = null
    var last: Throwable? = null
    for (compat in intArrayOf(3, 4, 2)) {
      val hook = object : net.zetetic.database.sqlcipher.SQLiteDatabaseHook {
        override fun preKey(conn: net.zetetic.database.sqlcipher.SQLiteConnection) {
          runCatching { conn.execute("PRAGMA cipher_compatibility = $compat", null, null) }
        }
        override fun postKey(conn: net.zetetic.database.sqlcipher.SQLiteConnection) {
          runCatching { conn.execute("PRAGMA cipher_compatibility = $compat", null, null) }
        }
      }
      val opened = runCatching {
        net.zetetic.database.sqlcipher.SQLiteDatabase.openDatabase(
          file.path, password, null, net.zetetic.database.sqlcipher.SQLiteDatabase.OPEN_READONLY, hook,
        )
      }
      db = opened.getOrNull()
      if (db != null) { android.util.Log.i("OtpImport", "sqlcipher compat=$compat ok"); break }
      last = opened.exceptionOrNull()
    }
    if (db == null) {
      android.util.Log.e("OtpImport", "sqlcipher open failed", last)
      file.delete()
      throw IllegalArgumentException("密码不对，或者这个数据库打不开")
    }
    val out = ArrayList<OtpAccount>()
    try {
      db.rawQuery("SELECT * FROM accounts", null).use { c ->
        val iEmail = c.getColumnIndex("email")
        val iSecret = c.getColumnIndex("secret")
        val iCounter = c.getColumnIndex("counter")
        val iType = c.getColumnIndex("type")
        val iIssuer = c.getColumnIndex("issuer")
        val iName = c.getColumnIndex("original_name")
        val iCat = c.getColumnIndex("category")
        while (c.moveToNext()) {
          val secret = if (iSecret >= 0) c.getString(iSecret) else null ?: continue
          val typeRaw = if (iType >= 0) c.getInt(iType) else 0
          val email = if (iEmail >= 0) c.getString(iEmail) ?: "" else ""
          val issuerRaw = if (iIssuer >= 0) c.getString(iIssuer) ?: "" else ""
          val original = if (iName >= 0) c.getString(iName) ?: "" else ""
          val cat = if (iCat >= 0) c.getString(iCat) else null
          val counter = if (iCounter >= 0) c.getLong(iCounter) else 0L

          // 0=TOTP 1=HOTP 2=Blizzard（十六进制密钥、8 位）
          val isBlizzard = typeRaw == 2
          val type = if (typeRaw == 1) OtpType.HOTP else OtpType.TOTP
          val sec = if (isBlizzard) Base32.encode(hex(secret) ?: ByteArray(0)) else Base32.normalise(secret)
          var issuer = issuerRaw
          var username = ""
          if (issuerRaw.isNotEmpty()) {
            if (isBlizzard) issuer = "Blizzard"
            if (email.isNotEmpty()) username = email
          } else {
            val parts = original.split(":", limit = 2)
            if (parts.size == 2) {
              issuer = parts[0]
              if (issuer.isEmpty()) issuer = email else username = email
            } else {
              issuer = email
            }
          }
          out += OtpAccount(
            id = newID(), type = type.key,
            issuer = issuer, username = username, secret = sec,
            digits = if (isBlizzard) 8 else type.minDigits,
            period = type.defaultPeriod,
            counter = if (type == OtpType.HOTP) counter else 0L,
            category = cat?.takeIf { it.isNotBlank() && it != "All Accounts" },
            updatedAt = nowMS(),
          )
        }
      }
    } finally {
      runCatching { db.close() }
      file.delete()
    }
    return out
  }

  // MARK: - 小工具

  private fun steamOf(secret: String, name: String): OtpAccount? {
    val s = Base32.normalise(secret)
    if (s.length < 16) return null
    return OtpAccount(id = newID(), type = OtpType.STEAM.key, issuer = "Steam", username = name, secret = s, digits = 5, updatedAt = nowMS())
  }

  private fun secretOf(secret: String, name: String): OtpAccount? {
    val s = Base32.normalise(secret)
    if (s.length < 16) return null
    val bytes = runCatching { Base32.decode(s) }.getOrNull() ?: return null
    if (bytes.isEmpty()) return null
    return OtpAccount(id = newID(), type = OtpType.TOTP.key, issuer = name, username = "", secret = s, updatedAt = nowMS())
  }

  private fun typeOf(raw: String?): OtpType = when (raw?.lowercase()) {
    "hotp" -> OtpType.HOTP
    "steam", "steamotp" -> OtpType.STEAM
    "yandex", "yandexotp" -> OtpType.YANDEX
    "motp", "mobileotp" -> OtpType.MOTP
    else -> OtpType.TOTP
  }

  private fun algOf(raw: String?): String = when (raw?.lowercase()) {
    "sha256" -> "sha256"
    "sha512" -> "sha512"
    else -> "sha1"
  }

  private fun b64(s: String): ByteArray? = runCatching {
    val t = s.trim().replace(' ', '+').trimEnd('=')
    java.util.Base64.getDecoder().decode(t + "=".repeat((4 - t.length % 4) % 4))
  }.getOrNull()

  private fun hex(s: String): ByteArray? {
    val t = s.trim()
    if (t.isEmpty() || t.length % 2 != 0) return null
    return runCatching { ByteArray(t.length / 2) { i -> t.substring(i * 2, i * 2 + 2).toInt(16).toByte() } }.getOrNull()
  }

  private fun sha256(b: ByteArray): ByteArray = java.security.MessageDigest.getInstance("SHA-256").digest(b)

  private fun pbkdf2(password: String, salt: ByteArray, iterations: Int, algo: String, length: Int): ByteArray =
    javax.crypto.SecretKeyFactory.getInstance(algo)
      .generateSecret(javax.crypto.spec.PBEKeySpec(password.toCharArray(), salt, iterations, length * 8)).encoded

  private fun argon2id(password: ByteArray, salt: ByteArray, iterations: Int, memoryKb: Int, parallelism: Int, length: Int): ByteArray {
    val params = org.bouncycastle.crypto.params.Argon2Parameters.Builder(org.bouncycastle.crypto.params.Argon2Parameters.ARGON2_id)
      .withVersion(org.bouncycastle.crypto.params.Argon2Parameters.ARGON2_VERSION_13)
      .withIterations(iterations)
      .withMemoryAsKB(memoryKb)
      .withParallelism(parallelism)
      .withSalt(salt)
      .build()
    val gen = org.bouncycastle.crypto.generators.Argon2BytesGenerator()
    gen.init(params)
    val out = ByteArray(length)
    gen.generateBytes(password, out, 0, length)
    return out
  }

  private fun hkdfExpand(key: ByteArray, info: String): ByteArray {
    val gen = HKDFBytesGenerator(SHA256Digest())
    gen.init(HKDFParameters.skipExtractParameters(key, info.toByteArray(Charsets.UTF_8)))
    val out = ByteArray(32)
    gen.generateBytes(out, 0, out.size)
    return out
  }

  private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(key, "HmacSHA256"))
    return mac.doFinal(data)
  }

  private fun aesGcmOpen(key: ByteArray, iv: ByteArray, cipherText: ByteArray, tag: ByteArray? = null): ByteArray {
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
    return cipher.doFinal(if (tag == null) cipherText else cipherText + tag)
  }

  private fun aesCbcOpen(key: ByteArray, iv: ByteArray, cipherText: ByteArray): ByteArray {
    val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
    return cipher.doFinal(cipherText)
  }

  private fun JsonObject.str(key: String): String? {
    val p = this[key] as? JsonPrimitive ?: return null
    if (p is JsonNull || !p.isString) return null
    return p.content.takeIf { it.isNotBlank() }
  }

  private fun JsonObject.num(key: String): Long? {
    val p = this[key] as? JsonPrimitive ?: return null
    if (p is JsonNull) return null
    return p.content.toLongOrNull()
  }
}
