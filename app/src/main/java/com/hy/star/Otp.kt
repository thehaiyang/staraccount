package com.hy.star

// 动态口令内核。算法与解析行为逐条对齐 Stratum（GPL-3.0）的
// Stratum.Core：Generator/{HmacOtp,Totp,Hotp,SteamOtp,YandexOtp,MobileOtp}、
// AuthenticatorType、UriParser、OtpAuthMigration、CodeGrouping。
// 纯 Kotlin（无 Android 依赖），可在 JVM 单测里跑 RFC 4226 / 6238 向量。

import kotlinx.serialization.Serializable
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** 一条动态口令。secret 对 TOTP / HOTP / Steam / Yandex 是 Base32，对 mOTP 是原文。 */
@Serializable
data class OtpAccount(
  val id: String,
  val type: String = "totp",
  val issuer: String = "",
  val username: String = "",
  val secret: String = "",
  /** Yandex / mOTP 的 PIN */
  val pin: String? = null,
  /** sha1 | sha256 | sha512 */
  val algorithm: String = "sha1",
  val digits: Int = 6,
  val period: Int = 30,
  /** HOTP 计数器 */
  val counter: Long = 0,
  val category: String? = null,
  val notes: String? = null,
  /** 手动排序：小的在前 */
  val order: Double? = null,
  @Serializable(with = MsSerializer::class) val updatedAt: Double? = null,
  val demo: Boolean? = null,
) {
  val spec: OtpType get() = OtpType.of(type)
  /** 列表与详情页显示的名字 */
  val title: String get() = issuer.ifBlank { username.ifBlank { "未命名" } }
  val subtitle: String get() = when {
    issuer.isBlank() -> username
    username.isBlank() -> ""
    else -> username
  }
}

enum class OtpMethod { TIME, COUNTER }

/** 五种类型的能力表，对应 Stratum 的 AuthenticatorTypeSpecification。 */
enum class OtpType(
  val key: String,
  val label: String,
  val method: OtpMethod,
  val base32Secret: Boolean,
  val variableAlgorithm: Boolean,
  val variablePeriod: Boolean,
  val hasPin: Boolean,
  val minDigits: Int,
  val maxDigits: Int,
  val defaultPeriod: Int,
) {
  TOTP("totp", "TOTP", OtpMethod.TIME, true, true, true, false, 6, 10, 30),
  HOTP("hotp", "HOTP", OtpMethod.COUNTER, true, true, false, false, 6, 8, 30),
  STEAM("steam", "Steam", OtpMethod.TIME, true, false, false, false, 5, 5, 30),
  YANDEX("yandex", "Yandex", OtpMethod.TIME, true, false, false, true, 8, 8, 30),
  MOTP("motp", "mOTP", OtpMethod.TIME, false, false, false, true, 6, 6, 30);

  companion object {
    fun of(key: String): OtpType = entries.firstOrNull { it.key == key.lowercase() } ?: TOTP
  }
}

/** 分组显示方式，对应 Stratum 的 CodeGrouping（负数 = 等分）。 */
object CodeGrouping {
  const val NONE = 0
  const val TWO = 2
  const val THREE = 3
  const val FOUR = 4
  const val HALVES = -2
  const val THIRDS = -3

  fun pad(code: String, digits: Int, grouping: Int): String {
    val filled = if (code.length >= digits) code else code.padEnd(digits, '–')
    return when (grouping) {
      NONE -> filled
      TWO, THREE, FOUR -> bySize(filled, digits, grouping)
      HALVES -> if (digits >= 6) filled.substring(0, (filled.length + 1) / 2) + " " + filled.substring((filled.length + 1) / 2) else filled
      THIRDS -> if (digits >= 6) {
        val a = (filled.length + 2) / 3; val b = (filled.length * 2 + 2) / 3
        filled.substring(0, a) + " " + filled.substring(a, b) + " " + filled.substring(b)
      } else filled
      else -> filled
    }
  }

  private fun bySize(code: String, digits: Int, group: Int): String {
    val sb = StringBuilder()
    for (i in 0 until code.length.coerceAtLeast(digits)) {
      if (i > 0 && i % group == 0) sb.append(' ')
      if (i < code.length) sb.append(code[i])
    }
    return sb.toString()
  }
}

object Base32 {
  private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

  fun decode(raw: String): ByteArray {
    val s = normalise(raw)
    if (s.isEmpty()) throw IllegalArgumentException("密钥不能为空")
    var buf = 0L
    var bits = 0
    val out = ByteArrayOutputStream()
    for (ch in s) {
      val v = ALPHABET.indexOf(ch)
      if (v < 0) throw IllegalArgumentException("密钥含非法字符：$ch")
      buf = (buf shl 5) or v.toLong()
      bits += 5
      if (bits >= 8) {
        bits -= 8
        out.write(((buf shr bits) and 0xFF).toInt())
      }
    }
    return out.toByteArray()
  }

  fun encode(bytes: ByteArray): String {
    val sb = StringBuilder()
    var buf = 0L
    var bits = 0
    for (b in bytes) {
      buf = (buf shl 8) or (b.toLong() and 0xFF)
      bits += 8
      while (bits >= 5) {
        bits -= 5
        sb.append(ALPHABET[((buf shr bits) and 0x1F).toInt()])
      }
    }
    if (bits > 0) sb.append(ALPHABET[((buf shl (5 - bits)) and 0x1F).toInt()])
    return sb.toString()
  }

  /** 去掉空格 / 连字符 / 填充，Base32 类型统一大写（同 SecretUtil.Normalise）。 */
  fun normalise(raw: String): String = raw.filter { !it.isWhitespace() && it != '-' && it != '=' }.uppercase()

  fun validate(secret: String, type: OtpType) {
    if (secret.isBlank()) throw IllegalArgumentException("密钥不能为空")
    if (type.base32Secret) {
      if (decode(secret).isEmpty()) throw IllegalArgumentException("密钥解出来是空的")
      if (type == OtpType.YANDEX && decode(secret).size < 16) throw IllegalArgumentException("Yandex 的密钥至少 16 字节")
    } else if (secret.length < 16) {
      throw IllegalArgumentException("mOTP 的密钥至少 16 个字符")
    }
  }
}

object Otp {
  /** 当前这一代口令的码。nowSec 是 Unix 秒。 */
  fun code(a: OtpAccount, nowSec: Long): String = when (a.spec) {
    OtpType.STEAM -> steam(a, nowSec)
    OtpType.YANDEX -> yandex(a, nowSec)
    OtpType.MOTP -> motp(a, nowSec)
    OtpType.HOTP -> hmacCode(a, a.counter)
    OtpType.TOTP -> hmacCode(a, nowSec / a.period.coerceAtLeast(1))
  }

  /** 这一条现在能不能算（密钥为空 / 非法时不显示） */
  fun safeCode(a: OtpAccount, nowSec: Long): String = runCatching { code(a, nowSec) }.getOrDefault("")

  /** TOTP / Steam / Yandex / mOTP 的周期（HOTP 用 30 只是为了让进度环静下来） */
  fun periodOf(a: OtpAccount): Int = if (a.spec == OtpType.TOTP) a.period.coerceAtLeast(1) else a.spec.defaultPeriod

  /** 距离下一次刷新还有多少秒 */
  fun secondsLeft(a: OtpAccount, nowSec: Long): Int {
    if (a.spec == OtpType.HOTP) return periodOf(a)
    val p = periodOf(a)
    return (p - (nowSec % p)).toInt().let { if (it == 0) p else it }
  }

  /** 进度环：1 → 刚刷新，0 → 即将刷新 */
  fun progress(a: OtpAccount, nowSec: Long): Float {
    if (a.spec == OtpType.HOTP) return 1f
    val p = periodOf(a)
    return (secondsLeft(a, nowSec).toFloat() / p).coerceIn(0f, 1f)
  }

  private fun hmac(algo: String, key: ByteArray, msg: ByteArray): ByteArray {
    val name = when (algo.lowercase()) {
      "sha256" -> "HmacSHA256"
      "sha512" -> "HmacSHA512"
      else -> "HmacSHA1"
    }
    val mac = Mac.getInstance(name)
    mac.init(SecretKeySpec(key, name))
    return mac.doFinal(msg)
  }

  /** RFC 4226 §5.3 动态截断 */
  private fun truncate(h: ByteArray): Int {
    val off = h[h.size - 1].toInt() and 0x0F
    return ((h[off].toInt() and 0x7F) shl 24) or
      ((h[off + 1].toInt() and 0xFF) shl 16) or
      ((h[off + 2].toInt() and 0xFF) shl 8) or
      (h[off + 3].toInt() and 0xFF)
  }

  private fun counterBytes(counter: Long): ByteArray {
    val b = ByteArray(8)
    for (i in 7 downTo 0) b[i] = ((counter ushr ((7 - i) * 8)) and 0xFF).toByte()
    return b
  }

  private fun hmacCode(a: OtpAccount, counter: Long): String {
    val material = truncate(hmac(a.algorithm, Base32.decode(a.secret), counterBytes(counter)))
    var mod = 1L
    repeat(a.digits.coerceIn(1, 18)) { mod *= 10 }
    return (material % mod).toString().padStart(a.digits, '0')
  }

  private fun steam(a: OtpAccount, nowSec: Long): String {
    val alphabet = "23456789BCDFGHJKMNPQRTVWXY"
    val material = truncate(hmac("sha1", Base32.decode(a.secret), counterBytes(nowSec / 30)))
    var rest = material
    val sb = StringBuilder(5)
    repeat(5) {
      sb.append(alphabet[rest % alphabet.length])
      rest /= alphabet.length
    }
    return sb.toString()
  }

  private fun yandex(a: OtpAccount, nowSec: Long): String {
    val secret = Base32.decode(a.secret)
    if (secret.size < 16) throw IllegalArgumentException("Yandex 的密钥至少 16 字节")
    val pin = (a.pin ?: "").toByteArray(Charsets.UTF_8)
    val combined = pin + secret.copyOfRange(0, 16)
    var key = MessageDigest.getInstance("SHA-256").digest(combined)
    if (key[0] == 0.toByte()) key = key.copyOfRange(1, key.size)
    val hash = hmac("sha256", key, counterBytes(nowSec / 30))
    val off = hash[hash.size - 1].toInt() and 0x0F
    var material = 0L
    for (i in 0 until 8) material = (material shl 8) or (hash[off + i].toLong() and 0xFF)
    material = material and Long.MAX_VALUE
    var mod = 1L
    repeat(8) { mod *= 26 }
    var rest = material % mod
    val out = CharArray(8)
    for (i in 7 downTo 0) {
      out[i] = ('a' + (rest % 26).toInt())
      rest /= 26
    }
    return String(out)
  }

  private fun motp(a: OtpAccount, nowSec: Long): String {
    val raw = (nowSec / 10).toString() + a.secret + (a.pin ?: "")
    val md5 = MessageDigest.getInstance("MD5").digest(raw.toByteArray(Charsets.UTF_8))
    val hex = md5.joinToString("") { "%02x".format(it) }
    return hex.take(6)
  }

  // MARK: - otpauth 链接

  /** 解析 otpauth:// 与 motp://（Stratum UriParser）。解析不了返回 null。 */
  fun parseUri(raw: String, id: String = newID(), now: Double = nowMS()): OtpAccount? {
    val text = raw.trim()
    return runCatching {
      if (text.startsWith("motp://", true)) parseMotp(text, id, now) else parseOtpAuth(text, id, now)
    }.getOrNull()
  }

  private fun parseMotp(text: String, id: String, now: Double): OtpAccount {
    val body = text.substring("motp://".length)
    val q = body.indexOf('?')
    val head = if (q >= 0) body.substring(0, q) else body
    val query = if (q >= 0) body.substring(q + 1) else ""
    val issuer = head.substringBefore(':')
    val username = if (':' in head) head.substringAfter(':') else ""
    val secret = query.split('&').firstOrNull { it.startsWith("secret=") }?.substringAfter('=')?.let { u(it) } ?: ""
    return OtpAccount(id, OtpType.MOTP.key, issuer.trim(), username.trim(), secret, digits = 6, updatedAt = now)
  }

  private fun parseOtpAuth(text: String, id: String, now: Double): OtpAccount {
    require(text.startsWith("otpauth://", true)) { "not otpauth" }
    val body = text.substring("otpauth://".length)
    val q = body.indexOf('?')
    val path = if (q >= 0) body.substring(0, q) else body
    val query = if (q >= 0) body.substring(q + 1) else ""
    val kind = path.substringBefore('/').lowercase()
    val label = path.substringAfter('/', "").trimEnd('/')

    val args = HashMap<String, String>()
    query.split('&').forEach { kv ->
      if (kv.isNotEmpty()) {
        val k = kv.substringBefore('=').lowercase()
        val v = if ('=' in kv) u(kv.substringAfter('=')) else ""
        if (k !in args) args[k] = v
      }
    }

    val decodedLabel = u(label)
    var issuer = args["issuer"] ?: ""
    var username: String
    if (':' in decodedLabel) {
      val a = decodedLabel.substringBefore(':').trim()
      val b = decodedLabel.substringAfter(':').trim()
      if (a.isEmpty()) { issuer = b; username = "" } else { issuer = if (issuer.isEmpty()) a else issuer; username = b }
    } else {
      username = decodedLabel
    }

    val type = when {
      kind == "hotp" -> OtpType.HOTP
      kind == "totp" && (issuer == "Steam" || args.containsKey("steam") || args["encoder"] == "steam") -> OtpType.STEAM
      kind == "totp" -> OtpType.TOTP
      kind == "motp" -> OtpType.MOTP
      else -> OtpType.TOTP
    }
    val digits = args["digits"]?.toIntOrNull()?.coerceIn(type.minDigits, type.maxDigits) ?: type.minDigits
    val period = args["period"]?.toIntOrNull()?.takeIf { it > 0 } ?: type.defaultPeriod
    val algo = args["algorithm"]?.lowercase()?.takeIf { it == "sha1" || it == "sha256" || it == "sha512" } ?: "sha1"
    val secret = args["secret"] ?: ""
    if (secret.isBlank()) throw IllegalArgumentException("链接里没有 secret")
    return OtpAccount(
      id = id, type = type.key, issuer = issuer, username = username,
      secret = Base32.normalise(secret), algorithm = if (type.variableAlgorithm) algo else "sha1",
      digits = digits, period = if (type.variablePeriod) period else type.defaultPeriod,
      counter = args["counter"]?.toLongOrNull() ?: 0L, updatedAt = now,
    )
  }

  private fun u(s: String): String = runCatching { java.net.URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)

  // MARK: - Google 验证器迁移包（otpauth-migration://offline?data=…）

  /** 解析 otpauth-migration:// 里的 Base64 protobuf，返回全部条目（Stratum OtpAuthMigration）。 */
  fun parseMigration(raw: String, now: Double = nowMS()): List<OtpAccount> {
    val text = raw.trim()
    if (!text.startsWith("otpauth-migration://", true)) return emptyList()
    val data = text.substringAfter("data=", "")
    if (data.isBlank()) return emptyList()
    val b64 = u(data).trim().replace(' ', '+').trimEnd('=')
    val padded = b64 + "=".repeat((4 - b64.length % 4) % 4)
    val bytes = runCatching { java.util.Base64.getUrlDecoder().decode(padded) }
      .getOrElse { java.util.Base64.getDecoder().decode(padded) }
    val out = ArrayList<OtpAccount>()
    val r = Proto(bytes)
    while (!r.eof()) {
      val tag = r.varint().toInt()
      val field = tag ushr 3
      val wire = tag and 7
      // Google 的 MigrationPayload：otp_parameters 是字段 1（早期样本里也有按字段 5 写的）
      if ((field == 1 || field == 5) && wire == 2) out += parseParams(r.bytes(), now) else r.skip(wire)
    }
    return out
  }

  private fun parseParams(b: ByteArray, now: Double): OtpAccount {
    var secret: ByteArray? = null
    var name = ""
    var issuer = ""
    var algo = 1
    var digits = 1
    var type = 2
    var counter = 0L
    val r = Proto(b)
    while (!r.eof()) {
      val tag = r.varint().toInt()
      when (tag ushr 3) {
        1 -> secret = r.bytes()
        2 -> name = String(r.bytes(), Charsets.UTF_8)
        3 -> issuer = String(r.bytes(), Charsets.UTF_8)
        4 -> algo = r.varint().toInt()
        5 -> digits = r.varint().toInt()
        6 -> type = r.varint().toInt()
        7 -> counter = r.varint()
        else -> r.skip(tag and 7)
      }
    }
    val sec = secret ?: return OtpAccount(newID(), "totp")
    val t = when (type) {
      1 -> OtpType.HOTP
      else -> OtpType.TOTP
    }
    val alg = when (algo) { 2 -> "sha256"; 4 -> "sha512"; else -> "sha1" }
    val dg = if (t == OtpType.TOTP || t == OtpType.HOTP) (if (digits == 2) 8 else 6) else t.minDigits
    var iss = issuer
    var user = name
    if (issuer.isBlank() && ':' in name) { iss = name.substringBefore(':').trim(); user = name.substringAfter(':').trim() }
    return OtpAccount(
      id = newID(), type = t.key, issuer = iss, username = user, secret = Base32.encode(sec),
      algorithm = alg, digits = dg, period = t.defaultPeriod, counter = counter, updatedAt = now,
    )
  }

  private class Proto(val b: ByteArray) {
    var i = 0
    fun eof() = i >= b.size
    fun varint(): Long {
      var r = 0L
      var sh = 0
      while (i < b.size) {
        val c = b[i++].toInt() and 0xFF
        r = r or ((c and 0x7F).toLong() shl sh)
        if (c and 0x80 == 0) return r
        sh += 7
      }
      return r
    }
    fun bytes(): ByteArray {
      val n = varint().toInt()
      val end = (i + n).coerceAtMost(b.size)
      val out = b.copyOfRange(i, end)
      i = end
      return out
    }
    fun skip(wire: Int) {
      when (wire) {
        0 -> varint()
        1 -> i += 8
        2 -> i += varint().toInt()
        5 -> i += 4
        else -> i = b.size
      }
    }
  }
}
