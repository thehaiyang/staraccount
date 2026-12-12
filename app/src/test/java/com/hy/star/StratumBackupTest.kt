package com.hy.star

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 用 Stratum 仓库自带的官方样本（.NET 生成）验证导入兼容性 */
class StratumBackupTest {

  private fun res(name: String): ByteArray =
    javaClass.classLoader!!.getResourceAsStream("stratum/$name")!!.use { it.readBytes() }

  @Test
  fun strongBackupDecryptsAndMaps() {
    val data = res("backup.strong.authpro")
    assertTrue(StratumBackup.looksLikeStratum(data))
    val list = StratumBackup.read(data, "test")
    assertEquals(7, list.size)

    // 样本逐条覆盖边界：长 issuer/用户名、9 位、SHA256/512、HOTP、无 issuer
    assertTrue(list.any { it.period == 60 })
    assertTrue(list.any { it.digits == 9 })
    assertTrue(list.any { it.spec == OtpType.HOTP })
    assertTrue(list.any { it.algorithm != "sha1" })
    list.forEach { a ->
      assertTrue(a.id.isNotBlank())
      assertTrue(a.secret.isNotBlank())
    }
  }

  @Test
  fun strongBackupWrongPassword() {
    try {
      StratumBackup.read(res("backup.strong.authpro"), "testing1")
      fail("错误密码不该解开")
    } catch (e: IllegalArgumentException) {
      assertTrue(e.message!!.contains("密码"))
    }
  }

  @Test
  fun legacyBackupDecrypts() {
    val list = StratumBackup.read(res("backup.legacy.authpro"), "test")
    assertEquals(7, list.size)
    assertTrue(list.any { it.spec == OtpType.HOTP })
  }

  @Test
  fun nonStratumFileRejected() {
    assertTrue(!StratumBackup.looksLikeStratum("{\"identities\":[]}".toByteArray()))
  }

}
