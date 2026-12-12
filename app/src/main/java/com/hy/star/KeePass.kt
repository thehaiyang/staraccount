package com.hy.star

// 导入 KeePass 2 的 KDBX4 数据库，只取每条记录的 otp 字段（一段 otpauth:// 链接）。
// 结构、顺序、参数全部对齐 Stratum（GPL-3.0）的
// Stratum.Core/src/Converter/KeePassBackupConverter.cs：
//   header TLV → VariantDictionary（KDF 参数）→ 复合密钥 → 头部完整性 + 真实性校验
//   → 1 MB 分块 HMAC 流解密（外层 AES-256-CBC / ChaCha20 / Twofish-CBC）→ gzip
//   → inner header（内层随机流 ID + 密钥）→ XML
//   → 按文档顺序解密所有 Protected 字段（流密码，顺序不能跳）→ 收集 Key=otp 的条目
// KDF 支持 AES-KDF / Argon2d / Argon2id；内层随机流支持 Salsa20 / ChaCha20。
// 与 Stratum 一致，只支持 KDBX4（KDBX3 会明确报错）。
// 加密原语全用 BouncyCastle（已在依赖里），不额外引入第三方库。

import org.bouncycastle.crypto.BufferedBlockCipher
import org.bouncycastle.crypto.StreamCipher
import org.bouncycastle.crypto.engines.AESEngine
import org.bouncycastle.crypto.engines.ChaCha7539Engine
import org.bouncycastle.crypto.engines.Salsa20Engine
import org.bouncycastle.crypto.engines.TwofishEngine
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.modes.CBCBlockCipher
import org.bouncycastle.crypto.paddings.PKCS7Padding
import org.bouncycastle.crypto.paddings.PaddedBufferedBlockCipher
import org.bouncycastle.crypto.params.Argon2Parameters
import org.bouncycastle.crypto.params.KeyParameter
import org.bouncycastle.crypto.params.ParametersWithIV
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayOutputStream
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object KeePass {

  private const val NEED_PW = "需要密码才能解开这个备份"

  // 文件签名：KDBX 4 与 3.1 只差第二个字
  private const val SIG1 = 0x9AA2D903L
  private const val SIG2_KDBX4 = 0xB54BFB67L
  private const val SIG2_KDBX3 = 0xB54BFB66L

  // 加密算法 UUID（KDBX4 header 字段 2）
  private val AES_UUID = bytes(0x31, 0xC1, 0xF2, 0xE6, 0xBF, 0x71, 0x43, 0x50, 0xBE, 0x58, 0x05, 0x21, 0x6A, 0xFC, 0x5A, 0xFF)
  private val CHACHA_UUID = bytes(0xD6, 0x03, 0x8A, 0x2B, 0x8B, 0x6F, 0x4C, 0xB5, 0xA5, 0x24, 0x33, 0x9A, 0x31, 0xDB, 0xB5, 0x9A)
  private val TWOFISH_UUID = bytes(0xAD, 0x68, 0xF2, 0x9F, 0x57, 0x6F, 0x4B, 0xB9, 0xA3, 0x6A, 0xD4, 0x7A, 0xF9, 0x65, 0x34, 0x6C)

  // KDF UUID（KDBX4 header 字段 11 的 $UUID）
  private val AES_KDF_UUID = bytes(0xC9, 0xD9, 0xF3, 0x9A, 0x62, 0x8A, 0x44, 0x60, 0xBF, 0x74, 0x0D, 0x08, 0xC1, 0x8A, 0x4F, 0xEA)
  private val ARGON2D_UUID = bytes(0xEF, 0x63, 0x6D, 0xDF, 0x8C, 0x29, 0x44, 0x4B, 0x91, 0xF7, 0xA9, 0xA4, 0x03, 0xE3, 0x0A, 0x0C)
  private val ARGON2ID_UUID = bytes(0x9E, 0x29, 0x8B, 0x19, 0x56, 0xDB, 0x47, 0x73, 0xB2, 0x3D, 0xFC, 0x3E, 0xC6, 0xF0, 0xA1, 0xE6)

  private val END_OF_HEADER = bytes(0x0D, 0x0A, 0x0D, 0x0A)
  private val AUTH_SEED = ByteArray(8) { 0xFF.toByte() }
  private val SALSA_IV = bytes(0xE8, 0x30, 0x09, 0x4B, 0x97, 0x20, 0x5D, 0x2A)

  private const val KEY_LENGTH = 32
  private const val HASH_LENGTH = 32

  /** 只看前 8 字节判断是不是 KDBX（v3 / v4 都算，交给 read 决定支不支持） */
  fun looksLikeKdbx(data: ByteArray): Boolean {
    if (data.size < 12) return false
    if (u32(data, 0) != SIG1) return false
    val second = u32(data, 4)
    return second == SIG2_KDBX4 || second == SIG2_KDBX3
  }

  /** 解密并返回条目；密码不对抛 [IllegalArgumentException]（消息里带「密码」） */
  fun read(data: ByteArray, password: String): List<OtpAccount> {
    if (password.isEmpty()) throw IllegalArgumentException(NEED_PW)

    val cursor = Cursor(data)
    val header = readHeader(cursor)

    val transformedKey = deriveKey(header.kdf, password)
    verifyHeader(header, transformedKey)

    val masterKey = sha256(header.masterSalt + transformedKey)
    var plain = openOuterStream(cursor, header, masterKey, transformedKey)
    if (header.compression == 1) {
      plain = runCatching { gunzip(plain) }.getOrElse {
        throw IllegalArgumentException("这个备份文件已损坏（解压失败）")
      }
    } else if (header.compression != 0) {
      throw IllegalArgumentException("不支持这个备份的压缩方式")
    }

    val inner = readInner(plain)
    val doc = readXml(inner.xml)
    return parseUris(collectOtp(doc, inner))
  }

  // MARK: - 头部

  private enum class CipherKind { AES, CHACHA20, TWOFISH }

  private class Header {
    var major = 0
    var cipher = CipherKind.AES
    var compression = 0
    var masterSalt = ByteArray(0)
    var iv = ByteArray(0)
    var kdf: Map<String, Any> = emptyMap()
    var raw = ByteArray(0)
    var integrity = ByteArray(0)
    var authentic = ByteArray(0)
  }

  private fun readHeader(c: Cursor): Header {
    if (c.u32() != SIG1) throw IllegalArgumentException("这不是 KeePass 数据库文件")
    val second = c.u32()
    if (second == SIG2_KDBX3) throw IllegalArgumentException("只支持 KDBX4 格式，请先用 KeePass 另存为 4.x")
    if (second != SIG2_KDBX4) throw IllegalArgumentException("这不是 KeePass 数据库文件")

    val header = Header()
    c.u16() // minor version，用不到
    header.major = c.u16()
    if (header.major != 4) throw IllegalArgumentException("只支持 KDBX4 格式，请先用 KeePass 另存为 4.x")

    while (true) {
      if (c.remaining() < 5) throw IllegalArgumentException("这个备份文件已损坏")
      val id = c.u8()
      val size = c.i32()
      if (size < 0 || size > c.remaining()) throw IllegalArgumentException("这个备份文件已损坏")
      val msg = c.bytes(size)

      if (id == 0) {
        if (!msg.contentEquals(END_OF_HEADER)) throw IllegalArgumentException("这个备份文件已损坏（头部结束标记不对）")
        // 头部校验用的是「从文件开头到结束标记」的原始字节
        header.raw = c.data.copyOfRange(0, c.pos)
        header.integrity = c.bytes(HASH_LENGTH)
        header.authentic = c.bytes(HASH_LENGTH)
        return header
      }

      when (id) {
        2 -> header.cipher = when {
          msg.contentEquals(AES_UUID) -> CipherKind.AES
          msg.contentEquals(CHACHA_UUID) -> CipherKind.CHACHA20
          msg.contentEquals(TWOFISH_UUID) -> CipherKind.TWOFISH
          else -> throw IllegalArgumentException("不支持这个数据库的加密方式")
        }
        3 -> if (msg.isNotEmpty()) header.compression = msg[0].toInt() and 0xFF
        4 -> header.masterSalt = msg
        7 -> header.iv = msg
        11 -> header.kdf = readVariantDict(msg)
        else -> Unit // 注释、公开自定义数据等，忽略
      }
    }
  }

  /** KDBX4 的 VariantDictionary：版本 2 字节 + 若干 (type, name, valueLength, value) + 0 结尾 */
  private fun readVariantDict(msg: ByteArray): Map<String, Any> {
    val c = Cursor(msg)
    val minor = c.u8()
    val major = c.u8()
    if (major > 1 || (major == 1 && minor > 0)) {
      throw IllegalArgumentException("这个备份的 KDF 参数版本太新，暂不支持")
    }
    val map = HashMap<String, Any>()
    while (c.remaining() > 0) {
      val type = c.u8()
      if (type == 0) break
      val name = c.utf8(c.i32())
      val valueLength = c.i32()
      when (type) {
        0x04 -> map[name] = c.u32()          // UInt32
        0x05 -> map[name] = c.i64()          // UInt64
        0x08 -> map[name] = c.u8() != 0      // Bool
        0x0C -> map[name] = c.i32().toLong() // Int32
        0x0D -> map[name] = c.i64()          // Int64
        0x18 -> map[name] = c.utf8(valueLength) // String
        0x42 -> map[name] = c.bytes(valueLength) // ByteArray
        else -> throw IllegalArgumentException("这个备份的 KDF 参数不认识")
      }
    }
    return map
  }

  // MARK: - 密钥派生

  private fun deriveKey(kdf: Map<String, Any>, password: String): ByteArray {
    val passwordBytes = password.toByteArray(Charsets.UTF_8)
    // 只支持只用密码的数据库（不支持 key file），与 Stratum 一致
    val compositeKey = sha256(sha256(passwordBytes))
    val uuid = kdf["\$UUID"] as? ByteArray ?: throw IllegalArgumentException("这个备份文件已损坏（缺少 KDF 参数）")
    val salt = kdf["S"] as? ByteArray ?: throw IllegalArgumentException("这个备份文件已损坏（缺少 KDF 盐）")

    return when {
      uuid.contentEquals(AES_KDF_UUID) -> {
        val rounds = kdf["R"] as? Long ?: throw IllegalArgumentException("这个备份文件已损坏（缺少 KDF 轮数）")
        aesKdf(compositeKey, salt, rounds)
      }
      uuid.contentEquals(ARGON2D_UUID) -> argon2(compositeKey, kdf, salt, true)
      uuid.contentEquals(ARGON2ID_UUID) -> argon2(compositeKey, kdf, salt, false)
      else -> throw IllegalArgumentException("不支持这个备份的密钥派生方式")
    }
  }

  /** AES-KDF：用 salt 当 AES 密钥，对 32 字节复合密钥做 R 轮 ECB 加密，再 SHA-256 */
  private fun aesKdf(compositeKey: ByteArray, salt: ByteArray, rounds: Long): ByteArray {
    if (rounds <= 0) throw IllegalArgumentException("这个备份文件已损坏（KDF 轮数为 0）")
    val engine = AESEngine()
    engine.init(true, KeyParameter(salt))
    val buf = compositeKey.copyOf()
    var i = 0L
    while (i < rounds) {
      engine.processBlock(buf, 0, buf, 0)
      engine.processBlock(buf, 16, buf, 16)
      i++
    }
    return sha256(buf)
  }

  private fun argon2(compositeKey: ByteArray, kdf: Map<String, Any>, salt: ByteArray, isD: Boolean): ByteArray {
    val iterations = (kdf["I"] as? Long ?: 0L).toInt()
    val memoryBytes = kdf["M"] as? Long ?: 0L
    val parallelism = (kdf["P"] as? Long ?: 1L).toInt()
    val version = (kdf["V"] as? Long)?.toInt() ?: 0x13
    if (iterations <= 0 || memoryBytes <= 0) throw IllegalArgumentException("这个备份文件已损坏（Argon2 参数不合法）")

    val builder = Argon2Parameters.Builder(if (isD) Argon2Parameters.ARGON2_d else Argon2Parameters.ARGON2_id)
      .withVersion(if (version == 0x10) Argon2Parameters.ARGON2_VERSION_10 else Argon2Parameters.ARGON2_VERSION_13)
      .withIterations(iterations)
      .withMemoryAsKB((memoryBytes / 1024).coerceAtLeast(1).toInt())
      .withParallelism(parallelism.coerceAtLeast(1))
      .withSalt(salt)
    // KDBX 4.1 允许附加 secret key / associated data；为空时等同于标准 Argon2
    (kdf["K"] as? ByteArray)?.takeIf { it.isNotEmpty() }?.let { builder.withSecret(it) }
    (kdf["A"] as? ByteArray)?.takeIf { it.isNotEmpty() }?.let { builder.withAdditional(it) }

    val generator = Argon2BytesGenerator()
    generator.init(builder.build())
    val out = ByteArray(KEY_LENGTH)
    generator.generateBytes(compositeKey, out, 0, out.size)
    return out
  }

  // MARK: - 头部校验

  private fun verifyHeader(header: Header, transformedKey: ByteArray) {
    if (!sha256(header.raw).contentEquals(header.integrity)) {
      throw IllegalArgumentException("这个备份文件已损坏（头部完整性校验失败）")
    }
    val initial = sha512(header.masterSalt + transformedKey + bytes(1))
    val authKey = sha512(AUTH_SEED + initial)
    if (!hmacSha256(authKey, header.raw).contentEquals(header.authentic)) {
      throw IllegalArgumentException("密码不对，或者这个备份文件已损坏")
    }
  }

  // MARK: - 分块流解密

  private abstract class OuterDecryptor {
    abstract fun update(block: ByteArray, sink: ByteArrayOutputStream)
    abstract fun finish(sink: ByteArrayOutputStream)
  }

  private class BlockDecryptor(private val cipher: BufferedBlockCipher) : OuterDecryptor() {
    override fun update(block: ByteArray, sink: ByteArrayOutputStream) {
      val out = ByteArray(block.size + 2 * cipher.blockSize)
      val n = cipher.processBytes(block, 0, block.size, out, 0)
      if (n > 0) sink.write(out, 0, n)
    }

    override fun finish(sink: ByteArrayOutputStream) {
      val out = ByteArray(2 * cipher.blockSize)
      val n = cipher.doFinal(out, 0)
      if (n > 0) sink.write(out, 0, n)
    }
  }

  private class StreamDecryptor(private val cipher: StreamCipher) : OuterDecryptor() {
    override fun update(block: ByteArray, sink: ByteArrayOutputStream) {
      val out = ByteArray(block.size)
      cipher.processBytes(block, 0, block.size, out, 0)
      sink.write(out)
    }

    override fun finish(sink: ByteArrayOutputStream) = Unit
  }

  private fun outerDecryptor(header: Header, masterKey: ByteArray): OuterDecryptor = when (header.cipher) {
    CipherKind.AES -> BlockDecryptor(
      PaddedBufferedBlockCipher(CBCBlockCipher(AESEngine()), PKCS7Padding()).apply {
        init(false, ParametersWithIV(KeyParameter(masterKey), header.iv))
      }
    )
    CipherKind.TWOFISH -> BlockDecryptor(
      PaddedBufferedBlockCipher(CBCBlockCipher(TwofishEngine()), PKCS7Padding()).apply {
        init(false, ParametersWithIV(KeyParameter(masterKey), header.iv))
      }
    )
    CipherKind.CHACHA20 -> StreamDecryptor(
      ChaCha7539Engine().apply {
        init(false, ParametersWithIV(KeyParameter(masterKey), header.iv))
      }
    )
  }

  /** 逐块读：32 字节 HMAC | 4 字节长度 | 数据；长度为 0 的块是结束标记 */
  private fun openOuterStream(c: Cursor, header: Header, masterKey: ByteArray, transformedKey: ByteArray): ByteArray {
    val sink = ByteArrayOutputStream()
    val decryptor = runCatching { outerDecryptor(header, masterKey) }.getOrElse {
      throw IllegalArgumentException("这个备份文件已损坏（加密参数不对）")
    }
    val initial = sha512(header.masterSalt + transformedKey + bytes(1))
    var blockId = 0L

    while (true) {
      if (c.remaining() < 36) throw IllegalArgumentException("这个备份文件已损坏（分块数据不完整）")
      val expected = c.bytes(HASH_LENGTH)
      val sizeBytes = c.bytes(4)
      val size = leInt(sizeBytes)
      if (size < 0 || size > c.remaining()) throw IllegalArgumentException("这个备份文件已损坏（分块长度不合法）")
      val block = c.bytes(size)

      val macKey = sha512(le64(blockId) + initial)
      val mac = hmacSha256(macKey, le64(blockId) + sizeBytes + block)
      if (!mac.contentEquals(expected)) {
        throw IllegalArgumentException("密码不对，或者这个备份文件已损坏（分块校验失败）")
      }

      if (size == 0) {
        runCatching { decryptor.finish(sink) }.getOrElse {
          throw IllegalArgumentException("密码不对，或者这个备份文件已损坏")
        }
        return sink.toByteArray()
      }

      runCatching { decryptor.update(block, sink) }.getOrElse {
        throw IllegalArgumentException("密码不对，或者这个备份文件已损坏")
      }
      blockId++
    }
  }

  // MARK: - inner header 与 XML

  private class Inner(val streamId: Int, val key: ByteArray, val xml: ByteArray)

  private fun readInner(plain: ByteArray): Inner {
    val c = Cursor(plain)
    var streamId = 0
    var key = ByteArray(0)

    while (true) {
      if (c.remaining() < 5) throw IllegalArgumentException("这个备份文件已损坏（内层头部不完整）")
      val id = c.u8()
      val size = c.i32()
      if (size < 0 || size > c.remaining()) throw IllegalArgumentException("这个备份文件已损坏（内层头部长度不合法）")
      if (id == 0) break
      when (id) {
        1 -> streamId = c.i32()
        2 -> key = c.bytes(size)
        else -> c.bytes(size) // 3 = 二进制数据，其它未知字段跳过
      }
    }
    return Inner(streamId, key, plain.copyOfRange(c.pos, plain.size))
  }

  private fun readXml(bytes: ByteArray): Document {
    val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance()
    // 关掉 DTD / 外部实体（KDBX 的 XML 不需要，避免 XXE）
    runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
    runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
    runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
    runCatching { factory.isXIncludeAware = false }
    runCatching { factory.isExpandEntityReferences = false }
    return try {
      factory.newDocumentBuilder().parse(java.io.ByteArrayInputStream(bytes))
    } catch (e: Exception) {
      throw IllegalArgumentException("这个备份文件已损坏（读不出数据库内容）")
    }
  }

  /** 内层随机流：Salsa20（id=2）/ ChaCha20（id=3），用于解码 Protected 字段 */
  private fun innerDecrypt(streamId: Int, key: ByteArray): (ByteArray) -> ByteArray {
    val engine: StreamCipher = when (streamId) {
      2 -> Salsa20Engine().apply {
        init(false, ParametersWithIV(KeyParameter(sha256(key)), SALSA_IV))
      }
      3 -> {
        val hash = sha512(key)
        ChaCha7539Engine().apply {
          init(false, ParametersWithIV(KeyParameter(hash.copyOfRange(0, 32)), hash.copyOfRange(32, 44)))
        }
      }
      else -> throw IllegalArgumentException("不支持这个数据库的内层加密方式")
    }
    return { input ->
      val out = ByteArray(input.size)
      engine.processBytes(input, 0, input.size, out, 0)
      out
    }
  }

  /**
   * 遍历 XML 里所有 Value，先按文档顺序把 Protected 字段解密掉（流密码，跳过一个就全错位），
   * 再挑出 Entry/String/Key=otp 的值；历史记录与回收站里的条目跳过。
   */
  private fun collectOtp(doc: Document, inner: Inner): List<String> {
    val decrypt = innerDecrypt(inner.streamId, inner.key)
    val recycleBin = runCatching { doc.getElementsByTagName("RecycleBinUUID").item(0)?.textContent?.trim() }.getOrNull()
    val nodes = doc.getElementsByTagName("Value")
    val uris = ArrayList<String>()

    for (i in 0 until nodes.length) {
      val valueNode = nodes.item(i) as? Element ?: continue
      val protected = valueNode.getAttribute("Protected") == "True"
      val value = if (protected) {
        val raw = runCatching { decodeBase64(valueNode.textContent) }.getOrNull()
          ?: throw IllegalArgumentException("这个备份文件已损坏（字段解不开）")
        String(decrypt(raw), Charsets.UTF_8)
      } else {
        valueNode.textContent ?: ""
      }

      val item = valueNode.parentNode as? Element ?: continue
      if (item.tagName != "String") continue
      if (item.childText("Key") != "otp") continue

      val entry = item.parentNode as? Element ?: continue
      val group = entry.parentNode as? Element ?: continue
      if (group.tagName == "History") continue
      if (recycleBin != null && group.childText("UUID") == recycleBin) continue

      value.trim().takeIf { it.isNotEmpty() }?.let { uris += it }
    }
    return uris
  }

  private fun parseUris(uris: List<String>): List<OtpAccount> {
    val out = ArrayList<OtpAccount>()
    for (raw in uris) {
      val uri = raw.trim()
      when {
        uri.startsWith("otpauth://") -> Otp.parseUri(uri)?.let { out += it }
        uri.startsWith("otpauth-migration://") -> runCatching { Otp.parseMigration(uri) }.getOrNull()?.let { out += it }
      }
    }
    return out
  }

  // MARK: - 小工具

  /** 定长/变长都按小端读，越界一律当「文件已损坏」 */
  private class Cursor(val data: ByteArray) {
    var pos = 0

    fun remaining(): Int = data.size - pos

    fun u8(): Int {
      if (pos >= data.size) throw IllegalArgumentException("这个备份文件已损坏")
      return data[pos++].toInt() and 0xFF
    }

    fun u16(): Int = u8() or (u8() shl 8)

    fun u32(): Long = u8().toLong() or (u8().toLong() shl 8) or (u8().toLong() shl 16) or (u8().toLong() shl 24)

    fun i32(): Int = u32().toInt()

    fun i64(): Long {
      var r = 0L
      for (i in 0 until 8) r = r or (u8().toLong() shl (8 * i))
      return r
    }

    fun bytes(n: Int): ByteArray {
      if (n < 0 || pos + n > data.size) throw IllegalArgumentException("这个备份文件已损坏")
      return data.copyOfRange(pos, pos + n).also { pos += n }
    }

    fun utf8(n: Int): String = String(bytes(n), Charsets.UTF_8)
  }

  private fun Element.childText(tag: String): String? {
    val kids: org.w3c.dom.NodeList = childNodes
    for (i in 0 until kids.length) {
      val node: Node = kids.item(i) ?: continue
      if (node is Element && node.tagName == tag) return node.textContent?.trim()
    }
    return null
  }

  private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

  private fun u32(b: ByteArray, offset: Int): Long =
    (b[offset].toLong() and 0xFF) or ((b[offset + 1].toLong() and 0xFF) shl 8) or
      ((b[offset + 2].toLong() and 0xFF) shl 16) or ((b[offset + 3].toLong() and 0xFF) shl 24)

  private fun leInt(b: ByteArray): Int =
    (b[0].toInt() and 0xFF) or ((b[1].toInt() and 0xFF) shl 8) or
      ((b[2].toInt() and 0xFF) shl 16) or ((b[3].toInt() and 0xFF) shl 24)

  private fun le64(value: Long): ByteArray = ByteArray(8) { (value ushr (8 * it)).toByte() }

  private fun decodeBase64(text: String?): ByteArray {
    val s = text.orEmpty().filter { !it.isWhitespace() }
    return java.util.Base64.getDecoder().decode(s)
  }

  private fun gunzip(data: ByteArray): ByteArray =
    java.util.zip.GZIPInputStream(java.io.ByteArrayInputStream(data)).use { it.readBytes() }

  private fun sha256(b: ByteArray): ByteArray = java.security.MessageDigest.getInstance("SHA-256").digest(b)

  private fun sha512(b: ByteArray): ByteArray = java.security.MessageDigest.getInstance("SHA-512").digest(b)

  private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(key, "HmacSHA256"))
    return mac.doFinal(data)
  }
}
