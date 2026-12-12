package com.hy.star

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** OTP 内核与 RFC 标准向量 / Stratum 行为的一致性 */
class OtpTest {

  private fun key(text: String) = Base32.encode(text.toByteArray(Charsets.UTF_8))

  private fun totp(secret: String, digits: Int, algo: String = "sha1") =
    OtpAccount(id = "t", type = OtpType.TOTP.key, issuer = "Test", secret = secret, digits = digits, algorithm = algo, period = 30)

  @Test
  fun base32RoundTrip() {
    val raw = "12345678901234567890".toByteArray()
    assertEquals("12345678901234567890", String(Base32.decode(Base32.encode(raw)), Charsets.UTF_8))
  }

  @Test
  fun hotpRfc4226() {
    val a = OtpAccount(id = "h", type = OtpType.HOTP.key, secret = key("12345678901234567890"), digits = 6)
    val expected = listOf("755224", "287082", "359152", "969429", "338314", "254676", "287922", "162583", "399871", "520489")
    expected.forEachIndexed { i, code ->
      assertEquals("HOTP counter=$i", code, Otp.code(a.copy(counter = i.toLong()), 0))
    }
  }

  @Test
  fun totpRfc6238Sha1() {
    val a = totp(key("12345678901234567890"), 8)
    assertEquals("94287082", Otp.code(a, 59))
    assertEquals("07081804", Otp.code(a, 1111111109))
    assertEquals("14050471", Otp.code(a, 1111111111))
    assertEquals("89005924", Otp.code(a, 1234567890))
    assertEquals("69279037", Otp.code(a, 2000000000))
    assertEquals("65353130", Otp.code(a, 20000000000))
  }

  @Test
  fun totpRfc6238Sha256AndSha512() {
    val a256 = totp(Base32.encode("12345678901234567890123456789012".toByteArray()), 8, "sha256")
    assertEquals("46119246", Otp.code(a256, 59))
    assertEquals("68084774", Otp.code(a256, 1111111109))

    val a512 = totp(Base32.encode("1234567890123456789012345678901234567890123456789012345678901234".toByteArray()), 8, "sha512")
    assertEquals("90693936", Otp.code(a512, 59))
    assertEquals("25091201", Otp.code(a512, 1111111109))
  }

  @Test
  fun steamCodeShape() {
    val a = OtpAccount(id = "s", type = OtpType.STEAM.key, secret = key("12345678901234567890"), digits = 5)
    val code = Otp.code(a, 1111111109)
    assertEquals(5, code.length)
    assertTrue("Steam 只用 23456789BCDFGHJKMNPQRTVWXY", code.all { it in "23456789BCDFGHJKMNPQRTVWXY" })
  }

  @Test
  fun yandexCodeShape() {
    val a = OtpAccount(id = "y", type = OtpType.YANDEX.key, secret = key("1234567890123456"), pin = "1234", digits = 8)
    val code = Otp.code(a, 1111111109)
    assertEquals(8, code.length)
    assertTrue(code.all { it in 'a'..'z' })
  }

  @Test
  fun motpIsMd5Prefix() {
    val a = OtpAccount(id = "m", type = OtpType.MOTP.key, secret = "0123456789abcdef", pin = "1234", digits = 6)
    val code = Otp.code(a, 1111111109)
    assertEquals(6, code.length)
    assertTrue(code.all { it in "0123456789abcdef" })
  }

  @Test
  fun parseOtpAuthUri() {
    val a = Otp.parseUri("otpauth://totp/GitHub:me%40example.com?secret=JBSWY3DPEHPK3PXP&issuer=GitHub&digits=6&period=30")
    assertNotNull(a)
    a!!
    assertEquals("GitHub", a.issuer)
    assertEquals("me@example.com", a.username)
    assertEquals(OtpType.TOTP, a.spec)
    assertEquals(6, a.digits)
    assertEquals("JBSWY3DPEHPK3PXP", a.secret)
  }

  @Test
  fun parseSteamUri() {
    val a = Otp.parseUri("otpauth://totp/Steam:player?secret=JBSWY3DPEHPK3PXP&issuer=Steam")
    assertEquals(OtpType.STEAM, a!!.spec)
    assertEquals(5, a.digits)
  }

  @Test
  fun parseHotpUriKeepsCounter() {
    val a = Otp.parseUri("otpauth://hotp/Site:user?secret=JBSWY3DPEHPK3PXP&counter=42")
    assertEquals(OtpType.HOTP, a!!.spec)
    assertEquals(42L, a.counter)
  }

  @Test
  fun grouping() {
    assertEquals("123 456", CodeGrouping.pad("123456", 6, CodeGrouping.THREE))
    assertEquals("12 34 56", CodeGrouping.pad("123456", 6, CodeGrouping.TWO))
    assertEquals("1234 5678", CodeGrouping.pad("12345678", 8, CodeGrouping.FOUR))
    assertEquals("123456", CodeGrouping.pad("123456", 6, CodeGrouping.NONE))
  }

  @Test
  fun migrationPackage() {
    // Google 验证器导出的 protobuf：OtpHidden → secret(1) name(2) issuer(3) algorithm(4) digits(5) type(6)
    val secret = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)
    fun len(b: ByteArray): ByteArray {
      val out = ArrayList<Byte>()
      var n = b.size
      while (true) {
        val c = n and 0x7F
        n = n ushr 7
        if (n == 0) { out.add(c.toByte()); break } else out.add((c or 0x80).toByte())
      }
      return out.toByteArray() + b
    }
    fun field(num: Int, payload: ByteArray) = byteArrayOf(((num shl 3) or 2).toByte()) + len(payload)
    fun varintField(num: Int, v: Long): ByteArray {
      val out = ArrayList<Byte>()
      var x = v
      while (true) {
        val c = (x and 0x7F).toInt()
        x = x ushr 7
        if (x == 0L) { out.add(c.toByte()); break } else out.add((c or 0x80).toByte())
      }
      return byteArrayOf((num shl 3).toByte()) + out.toByteArray()
    }
    val params = field(1, secret) + field(2, "me@example.com".toByteArray()) + field(3, "GitHub".toByteArray()) +
      varintField(4, 1) + varintField(5, 1) + varintField(6, 2)
    val msg = varintField(1, 1) + varintField(2, 1) + varintField(3, 0) + field(5, params)
    val b64 = java.util.Base64.getEncoder().encodeToString(msg)
    val list = Otp.parseMigration("otpauth-migration://offline?data=" + java.net.URLEncoder.encode(b64, "UTF-8"))
    assertEquals(1, list.size)
    assertEquals("GitHub", list[0].issuer)
    assertEquals("me@example.com", list[0].username)
    assertEquals(Base32.encode(secret), list[0].secret)
    assertEquals(OtpType.TOTP, list[0].spec)
  }
}
