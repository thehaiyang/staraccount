package com.hy.star

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 加密导出：用 Stratum 仓库自带的加密样本验证（口令来自 Stratum 自己的测试） */
class OtpConvertEncryptedTest {

  private fun res(name: String): ByteArray =
    javaClass.classLoader!!.getResourceAsStream("import/$name")!!.use { it.readBytes() }

  @Test
  fun aegisEncrypted() {
    val data = res("aegis.encrypted.json")
    assertEquals(OtpConvert.Source.AEGIS, OtpConvert.detect(data))
    val items = OtpConvert.parse(data, "test").items
    assertEquals(11, items.size)
    val long = items.first { it.issuer == "Long" }
    assertEquals("JGRMXBLPPYQIFMRBFQDHNP3MPPYQYNUN", long.secret)
    assertEquals(60, long.period)
    // 明文和密文导出的内容应一致
    val plain = OtpConvert.parse(res("aegis.unencrypted.json")).items
    assertEquals(plain.map { it.secret }.sorted(), items.map { it.secret }.sorted())
  }

  @Test
  fun aegisEncryptedNeedsPassword() {
    try {
      OtpConvert.parse(res("aegis.encrypted.json"), "")
      fail("空密码不该解开")
    } catch (e: IllegalArgumentException) {
      assertTrue(e.message!!.contains("密码"))
    }
    try {
      OtpConvert.parse(res("aegis.encrypted.json"), "wrong")
      fail("错误密码不该解开")
    } catch (e: IllegalArgumentException) {
      assertTrue(e.message!!.contains("密码"))
    }
  }

  @Test
  fun andOtpEncrypted() {
    val data = res("andotp.encrypted.bin")
    assertEquals(OtpConvert.Source.ANDOTP, OtpConvert.detect(data))
    val items = OtpConvert.parse(data, "testtest").items
    assertEquals(9, items.size)
    assertTrue(items.any { it.period == 60 })
    assertTrue(items.any { it.digits == 9 })
  }

  @Test
  fun twoFasEncrypted() {
    val data = res("twofas.encrypted.2fas")
    assertEquals(OtpConvert.Source.TWOFAS, OtpConvert.detect(data))
    val items = OtpConvert.parse(data, "test").items
    assertEquals(6, items.size)
    assertEquals(OtpConvert.parse(res("twofas.unencrypted.2fas")).items.map { it.secret }.sorted(), items.map { it.secret }.sorted())
  }

  @Test
  fun totpAuthenticatorEncrypted() {
    val data = res("totpauthenticator.encrypted.bin")
    assertEquals(OtpConvert.Source.TOTP_AUTH, OtpConvert.detect(data))
    val items = OtpConvert.parse(data, "Testtest1").items
    assertEquals(2, items.size)
    items.forEach { assertTrue(it.secret.isNotBlank()); assertEquals(OtpType.TOTP, it.spec) }
    try {
      OtpConvert.parse(data, "test")
      fail("错误密码不该解开")
    } catch (e: IllegalArgumentException) {
      assertTrue(e.message!!.contains("密码"))
    }
  }

  @Test
  fun bitwardenPbkdf2() {
    val data = res("bitwarden.encrypted.pbkdf2.json")
    assertEquals(OtpConvert.Source.BITWARDEN, OtpConvert.detect(data))
    val items = OtpConvert.parse(data, "rud9^5S6\$^Ewmr%d").items
    assertEquals(8, items.size)
  }

  @Test
  fun bitwardenArgon2Id() {
    val items = OtpConvert.parse(res("bitwarden.encrypted.argon2id.json"), "rud9^5S6\$^Ewmr%d").items
    assertEquals(8, items.size)
    // 与未加密导出的条目一致
    val plain = OtpConvert.parse(res("bitwarden.unencrypted.json")).items
    assertEquals(plain.map { it.secret }.sorted(), items.map { it.secret }.sorted())
  }

  @Test
  fun bitwardenWrongPassword() {
    try {
      OtpConvert.parse(res("bitwarden.encrypted.pbkdf2.json"), "wrong password")
      fail("错误密码不该解开")
    } catch (e: IllegalArgumentException) {
      assertTrue(e.message!!.contains("密码"))
    }
  }

  @Test
  fun enteEncrypted() {
    val data = res("ente.encrypted.json")
    assertEquals(OtpConvert.Source.ENTE, OtpConvert.detect(data))
    val items = OtpConvert.parse(data, "test").items
    assertEquals(7, items.size)
    val plain = OtpConvert.parse(res("ente.unencrypted.txt")).items
    assertEquals(plain.map { it.secret }.sorted(), items.map { it.secret }.sorted())
    try {
      OtpConvert.parse(data, "wrong")
      fail("错误密码不该解开")
    } catch (e: IllegalArgumentException) {
      assertTrue(e.message!!.contains("密码"))
    }
  }

  @Test
  fun winAuthEncryptedZip() {
    val data = res("winauth.zip")
    assertEquals(OtpConvert.Source.WINAUTH, OtpConvert.detect(data))
    val items = OtpConvert.parse(data, "test").items
    assertTrue("至少导入几条", items.isNotEmpty())
    items.forEach { assertTrue(it.secret.isNotBlank()) }
    try {
      OtpConvert.parse(data, "test1")
      fail("错误密码不该解开")
    } catch (e: IllegalArgumentException) {
      assertTrue(e.message!!.contains("密码"))
    }
  }

  @Test
  fun winAuthInvalidZip() {
    try {
      OtpConvert.parse(res("winauth.invalid.zip"), "test")
      fail("坏文件不该导入")
    } catch (e: IllegalArgumentException) {
      assertTrue(true)
    }
  }
}
