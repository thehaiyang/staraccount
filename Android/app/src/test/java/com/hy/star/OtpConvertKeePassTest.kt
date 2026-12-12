package com.hy.star

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * KeePass KDBX4 导入：用 Stratum 仓库自带的官方 kdbx 样本验证。
 * 口令都是 Stratum 自己测试里用的 "test"（见 KeePassBackupConverterTest.cs）。
 * 每个样本都断言 7 条，覆盖：AES-KDF / Argon2d / Argon2id 三种 KDF，
 * AES-256-CBC / ChaCha20 / Twofish-CBC 三种外层加密，gzip / 不压缩，
 * 单块 / 多块（big，2.2 MB），分组嵌套，有无回收站。
 */
class OtpConvertKeePassTest {

  private fun res(name: String): ByteArray =
    javaClass.classLoader!!.getResourceAsStream("import/$name")!!.use { it.readBytes() }

  private fun check(name: String) {
    val data = res(name)
    assertEquals("识别 $name", OtpConvert.Source.KEEPASS, OtpConvert.detect(data))
    val result = OtpConvert.parse(data, "test")
    assertEquals("条数 $name", 7, result.items.size)
    assertEquals(OtpConvert.Source.KEEPASS, result.source)
    result.items.forEach {
      assertTrue("$name 的密钥不能为空", it.secret.isNotBlank())
      assertTrue("$name 的服务名不能为空", it.issuer.isNotBlank())
    }
  }

  @Test fun aes256Argon2d() = check("keepass.aes256.argon2d.kdbx")

  @Test fun aes256Argon2id() = check("keepass.aes256.argon2id.kdbx")

  @Test fun aes256AesKdf() = check("keepass.aes256.aeskdf.kdbx")

  @Test fun chacha20Argon2d() = check("keepass.chacha20.argon2d.kdbx")

  @Test fun twofishArgon2d() = check("keepass.twofish.argon2d.kdbx")

  @Test fun noCompression() = check("keepass.nocompression.kdbx")

  @Test fun multiBlock() = check("keepass.big.kdbx")

  @Test fun groupsAndSubgroups() = check("keepass.groups.kdbx")

  @Test fun noRecycleBin() = check("keepass.norecyclebin.kdbx")

  @Test
  fun sameEntriesAcrossKdfAndCiphers() {
    val a = OtpConvert.parse(res("keepass.aes256.argon2d.kdbx"), "test").items
    val b = OtpConvert.parse(res("keepass.aes256.argon2id.kdbx"), "test").items
    val c = OtpConvert.parse(res("keepass.chacha20.argon2d.kdbx"), "test").items
    val d = OtpConvert.parse(res("keepass.twofish.argon2d.kdbx"), "test").items
    val expected = a.map { it.secret }.sorted()
    assertEquals(expected, b.map { it.secret }.sorted())
    assertEquals(expected, c.map { it.secret }.sorted())
    assertEquals(expected, d.map { it.secret }.sorted())
  }

  @Test
  fun keepsParameters() {
    val items = OtpConvert.parse(res("keepass.aes256.argon2d.kdbx"), "test").items
    val dump = items.joinToString("\n") {
      "${it.type} | ${it.issuer} | ${it.username} | ${it.secret} | ${it.algorithm} | ${it.digits} | ${it.period} | ${it.counter}"
    }
    // 失败时把全部条目打进消息里，方便核对参数
    assertTrue(dump, items.all { it.secret.length >= 16 })
    assertTrue(dump, items.any { it.period == 60 })
  }

  @Test
  fun recycleBinEntriesSkipped() {
    val data = res("keepass.recyclebin.kdbx")
    assertEquals(OtpConvert.Source.KEEPASS, OtpConvert.detect(data))
    // 样本里的条目都在回收站，应该一条都不导入（Stratum 测试也是空集合）
    assertTrue(KeePass.read(data, "test").isEmpty())
    try {
      OtpConvert.parse(data, "test")
      fail("回收站里的条目不该导入")
    } catch (e: IllegalArgumentException) {
      assertTrue(e.message!!.contains("没有验证码"))
    }
  }

  @Test
  fun wrongPasswordRejected() {
    val data = res("keepass.aes256.argon2d.kdbx")
    try {
      OtpConvert.parse(data, "testing")
      fail("错误密码不该解开")
    } catch (e: IllegalArgumentException) {
      assertTrue(e.message!!.contains("密码"))
    }
    try {
      OtpConvert.parse(data, "")
      fail("空密码不该解开")
    } catch (e: IllegalArgumentException) {
      assertTrue(e.message!!.contains("密码"))
    }
  }

  @Test
  fun kdbx3Rejected() {
    val data = res("keepass.kdbx3.kdbx")
    assertEquals(OtpConvert.Source.KEEPASS, OtpConvert.detect(data))
    try {
      OtpConvert.parse(data, "test")
      fail("KDBX3 不该被当成 4 解开")
    } catch (e: IllegalArgumentException) {
      assertTrue(e.message!!.contains("KDBX4"))
    }
  }

  @Test
  fun garbageRejected() {
    val data = res("keepass.aes256.argon2d.kdbx").copyOf()
    // 篡改一段密文：HMAC 分块校验必须拦下
    for (i in data.size - 200 until data.size - 100) data[i] = (data[i].toInt() xor 0x5A).toByte()
    try {
      OtpConvert.parse(data, "test")
      fail("被篡改的文件不该导入")
    } catch (e: IllegalArgumentException) {
      assertTrue(e.message!!.contains("损坏") || e.message!!.contains("密码"))
    }
  }
}
