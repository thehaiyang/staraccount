package com.hy.star

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 用 Stratum 仓库自带的各来源官方样本验证解析（这些样本覆盖同一组边界数据） */
class OtpConvertTest {

  private fun res(name: String): ByteArray =
    javaClass.classLoader!!.getResourceAsStream("import/$name")!!.use { it.readBytes() }

  private fun check(name: String, expected: Int, source: OtpConvert.Source) {
    val data = res(name)
    assertEquals("识别 $name", source, OtpConvert.detect(data))
    val r = OtpConvert.parse(data)
    assertEquals("条数 $name", expected, r.items.size)
    assertEquals(source, r.source)
    r.items.forEach { a ->
      assertNotNull(a.id)
      assertTrue(a.secret.isNotBlank())
    }
  }

  @Test fun aegis() = check("aegis.unencrypted.json", 11, OtpConvert.Source.AEGIS)

  @Test fun andOtp() = check("andotp.unencrypted.json", 9, OtpConvert.Source.ANDOTP)

  @Test fun bitwarden() = check("bitwarden.unencrypted.json", 8, OtpConvert.Source.BITWARDEN)

  @Test fun bitwardenAuthenticator() = check("bitwardenauthenticator.json", 6, OtpConvert.Source.BITWARDEN)

  @Test fun freeOtpPlus() = check("freeotpplus.json", 7, OtpConvert.Source.FREEOTP_PLUS)

  @Test fun twoFas() = check("twofas.unencrypted.2fas", 6, OtpConvert.Source.TWOFAS)

  @Test fun proton() = check("protonauthenticator.json", 7, OtpConvert.Source.PROTON)

  @Test fun lastPass() = check("lastpass.json", 6, OtpConvert.Source.LASTPASS)

  @Test fun ente() = check("ente.unencrypted.txt", 7, OtpConvert.Source.URI)

  @Test fun uriList() = check("urilist.txt", 7, OtpConvert.Source.URI)

  @Test fun google() = check("googleauthenticator.txt", 6, OtpConvert.Source.GOOGLE)

  @Test fun html() = check("backup.html", 8, OtpConvert.Source.HTML)

  @Test
  fun aegisKeepsTypesAndParameters() {
    val items = OtpConvert.parse(res("aegis.unencrypted.json")).items
    val long = items.first { it.issuer == "Long" }
    assertEquals("JGRMXBLPPYQIFMRBFQDHNP3MPPYQYNUN", long.secret)
    assertEquals(60, long.period)
    assertEquals("Period", long.username)
    assertTrue(items.any { it.spec == OtpType.HOTP })
    assertTrue(items.any { it.spec == OtpType.STEAM })
    assertTrue(items.any { it.spec == OtpType.YANDEX && it.pin == "7586" })
    assertTrue(items.any { it.algorithm == "sha256" })
  }

  @Test
  fun forceSourceOverridesDetection() {
    val r = OtpConvert.parse(res("urilist.txt"), force = OtpConvert.Source.URI)
    assertEquals(7, r.items.size)
  }

  @Test
  fun junkFileRejected() {
    try {
      OtpConvert.parse("not a backup".toByteArray())
      org.junit.Assert.fail("不该接受乱码文件")
    } catch (e: IllegalArgumentException) {
      assertTrue(e.message!!.contains("认不出"))
    }
  }
}
