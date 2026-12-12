package com.hy.star

// 导入 Stratum（Stratum-Auth / Authenticator Pro）导出的加密备份。
// 格式对齐 Stratum.Core/Backup/Encryption：
//   StrongBackupEncryption： "AUTHENTICATORPRO" + salt(16) + iv(12) + AES-256-GCM(明文||tag)，
//                            key = Argon2id(pwd, salt, 3 轮, 64 MiB, 并行 4, 32 字节)
//   LegacyBackupEncryption： "AuthenticatorPro" + salt(20) + iv(16) + AES-256-CBC/PKCS7，
//                            key = PBKDF2-HMAC-SHA1(pwd, salt, 64000, 32 字节)
// 明文是 System.Text.Json 序列化的 Backup（Authenticators / Categories / AuthenticatorCategories）。

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object StratumBackup {
  private const val STRONG = "AUTHENTICATORPRO"
  private const val LEGACY = "AuthenticatorPro"

  private val json = Json { ignoreUnknownKeys = true; isLenient = true }

  /** 只看文件头就知道是不是 Stratum 的备份（不解密） */
  fun looksLikeStratum(data: ByteArray): Boolean {
    if (data.size < 40) return false
    val head = String(data, 0, 16, Charsets.ISO_8859_1)
    return head == STRONG || head == LEGACY
  }

  /** 解密并映射成星图的验证码列表；密码不对抛 [IllegalArgumentException] */
  fun read(data: ByteArray, password: String): List<OtpAccount> {
    if (password.isEmpty()) throw IllegalArgumentException("请输入备份密码")
    val head = String(data, 0, minOf(16, data.size), Charsets.ISO_8859_1)
    val plain = when (head) {
      STRONG -> strong(data, password)
      LEGACY -> legacy(data, password)
      else -> throw IllegalArgumentException("这不是 Stratum（Authenticator Pro）的备份文件")
    }
    return parse(String(plain, Charsets.UTF_8))
  }

  private fun strong(data: ByteArray, password: String): ByteArray {
    val salt = data.copyOfRange(16, 32)
    val iv = data.copyOfRange(32, 44)
    val ct = data.copyOfRange(44, data.size)
    val key = argon2id(password.toByteArray(Charsets.UTF_8), salt)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
    return try {
      cipher.doFinal(ct)
    } catch (e: Exception) {
      throw IllegalArgumentException("密码不对，或者这个备份文件已损坏")
    }
  }

  private fun legacy(data: ByteArray, password: String): ByteArray {
    val salt = data.copyOfRange(16, 36)
    val iv = data.copyOfRange(36, 52)
    val ct = data.copyOfRange(52, data.size)
    val spec = PBEKeySpec(password.toCharArray(), salt, 64000, 256)
    val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
    val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
    return try {
      cipher.doFinal(ct)
    } catch (e: Exception) {
      throw IllegalArgumentException("密码不对，或者这个备份文件已损坏")
    }
  }

  private fun argon2id(password: ByteArray, salt: ByteArray): ByteArray {
    val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
      .withVersion(Argon2Parameters.ARGON2_VERSION_13)
      .withIterations(3)
      .withMemoryAsKB(65536)
      .withParallelism(4)
      .withSalt(salt)
      .build()
    val gen = Argon2BytesGenerator()
    gen.init(params)
    val out = ByteArray(32)
    gen.generateBytes(password, out, 0, out.size)
    return out
  }

  // MARK: - JSON → OtpAccount

  private fun parse(text: String): List<OtpAccount> {
    val root = json.parseToJsonElement(text).jsonObject
    val cats = list(root, "Categories", "categories")
      .mapNotNull { el ->
        val o = el.asObject() ?: return@mapNotNull null
        val id = o.text("Id", "id") ?: return@mapNotNull null
        id to (o.text("Name", "name") ?: return@mapNotNull null)
      }.toMap()
    val links = list(root, "AuthenticatorCategories", "authenticatorCategories")
      .mapNotNull { el ->
        val o = el.asObject() ?: return@mapNotNull null
        val secret = o.text("AuthenticatorSecret", "authenticatorSecret") ?: return@mapNotNull null
        val cat = o.text("CategoryId", "categoryId") ?: return@mapNotNull null
        secret to cat
      }.toMap()

    return list(root, "Authenticators", "authenticators").mapNotNull { el ->
      val o = el.asObject() ?: return@mapNotNull null
      val secret = o.text("Secret", "secret") ?: return@mapNotNull null
      val type = when (o.number("Type", "type")) {
        1L -> OtpType.HOTP
        3L -> OtpType.MOTP
        4L -> OtpType.STEAM
        5L -> OtpType.YANDEX
        else -> OtpType.TOTP
      }
      val algo = when (o.number("Algorithm", "algorithm")) {
        1L -> "sha256"
        2L -> "sha512"
        else -> "sha1"
      }
      val ranking = o.number("Ranking", "ranking") ?: 0L
      OtpAccount(
        id = newID(),
        type = type.key,
        issuer = o.text("Issuer", "issuer") ?: "",
        username = o.text("Username", "username") ?: "",
        secret = if (type.base32Secret) Base32.normalise(secret) else secret,
        pin = o.text("Pin", "pin")?.takeIf { it.isNotBlank() },
        algorithm = if (type.variableAlgorithm) algo else "sha1",
        digits = (o.number("Digits", "digits") ?: type.minDigits.toLong()).toInt().coerceIn(type.minDigits, type.maxDigits),
        period = if (type.variablePeriod) (o.number("Period", "period") ?: 30L).toInt().let { if (it > 0) it else 30 } else type.defaultPeriod,
        counter = if (type == OtpType.HOTP) (o.number("Counter", "counter") ?: 0L) else 0L,
        category = links[secret]?.let { cats[it] }?.takeIf { it.isNotBlank() },
        order = ranking.toDouble(),
        updatedAt = nowMS(),
      )
    }
  }

  private fun list(root: JsonObject, vararg keys: String): List<JsonElement> {
    for (k in keys) {
      val v = root[k] ?: continue
      if (v is JsonNull) continue
      if (v is JsonArray) return v
    }
    return emptyList()
  }

  private fun JsonElement.asObject(): JsonObject? = this as? JsonObject

  private fun JsonObject.text(vararg keys: String): String? {
    for (k in keys) {
      val p = this[k] as? JsonPrimitive ?: continue
      if (p is JsonNull) continue
      return if (p.isString) p.content else p.content
    }
    return null
  }

  private fun JsonObject.number(vararg keys: String): Long? {
    for (k in keys) {
      val p = this[k] as? JsonPrimitive ?: continue
      if (p is JsonNull) continue
      if (p.isString) {
        val s = p.content.lowercase()
        // 少数导出把枚举写成了名字
        when (s) {
          "hotp" -> return 1
          "totp" -> return 2
          "mobileotp", "motp" -> return 3
          "steamotp", "steam" -> return 4
          "yandexotp", "yandex" -> return 5
          "sha1" -> return 0
          "sha256" -> return 1
          "sha512" -> return 2
        }
        p.content.toLongOrNull()?.let { return it }
        p.content.toDoubleOrNull()?.let { return it.toLong() }
      } else {
        p.content.toLongOrNull()?.let { return it }
      }
    }
    return null
  }
}
