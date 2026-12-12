package com.hy.star

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 验证码独立加密文件（OtpSync）：合并语义必须与 Merge 的 otp 分支一字不差 */
class OtpSyncTest {

  /** 真实毫秒基准：merge 会把 90 天前的墓碑清掉，假时间戳会被过滤，测不出删除 */
  private val now = nowMS()

  private fun otp(id: String, issuer: String, up: Double?, order: Double? = null) =
    OtpAccount(id = id, issuer = issuer, username = "", secret = "JBSWY3DPEHPK3PXP", order = order, updatedAt = up)

  @Test
  fun newestWins() {
    val out = OtpSync.merge(listOf(otp("x", "Old", 100.0)), emptyMap(), listOf(otp("x", "New", 200.0)), emptyMap())
    assertEquals(1, out.otp.size)
    assertEquals("New", out.otp[0].issuer)
  }

  @Test
  fun removeOnTheOtherDeviceDeletesHere() {
    val out = OtpSync.merge(listOf(otp("x", "Mine", now - 2000)), emptyMap(), emptyList(), mapOf("x" to now - 1000))
    assertTrue(out.otp.isEmpty())
    assertEquals(now - 1000, out.del["x"]!!, 0.001)
  }

  @Test
  fun newerEntryBeatsOlderTombstone() {
    // 另一台设备删掉以后，这边又新加了一条同 id 的（时间更新）：留下来
    val out = OtpSync.merge(listOf(otp("x", "Back", now - 1000)), emptyMap(), emptyList(), mapOf("x" to now - 2000))
    assertEquals(1, out.otp.size)
    assertEquals("Back", out.otp[0].issuer)
    assertTrue(out.del.isEmpty())
  }

  @Test
  fun tombstoneOlderThanEntryIsDropped() {
    val out = OtpSync.merge(listOf(otp("x", "Mine", now - 1000)), mapOf("x" to now - 2000), emptyList(), emptyMap())
    assertEquals(1, out.otp.size)
    assertTrue(out.del.isEmpty())
  }

  @Test
  fun sortedByOrderThenSequence() {
    val a = listOf(otp("b", "B", 1.0, order = 2.0), otp("a", "A", 1.0, order = 1.0), otp("c", "C", 1.0))
    assertEquals(listOf("a", "b", "c"), OtpSync.merge(a, emptyMap(), emptyList(), emptyMap()).otp.map { it.id })
  }

  @Test
  fun encodeDecodeRoundTrip() {
    val c = OtpCloud(1, listOf(otp("x", "Mine", 100.0)), mapOf("y" to 50.0))
    val back = OtpSync.decode(OtpSync.encode(c))
    assertEquals(c.otp.map { it.id }, back.otp.map { it.id })
    assertEquals(c.del, back.del)
    assertEquals(1, back.v)
    assertEquals("sha1", back.otp[0].algorithm)
    assertEquals(6, back.otp[0].digits)
  }

  @Test
  fun oldTombstonesExpire() {
    val now = 1_000_000_000_000.0
    val old = now - 200 * 86_400_000.0
    assertTrue(OtpSync.merge(emptyList(), mapOf("gone" to old), emptyList(), emptyMap(), now).del.isEmpty())
  }

  @Test
  fun bothSidesAddDifferentEntries() {
    val out = OtpSync.merge(listOf(otp("x", "X", 100.0)), emptyMap(), listOf(otp("y", "Y", 120.0)), emptyMap())
    assertEquals(setOf("x", "y"), out.otp.map { it.id }.toSet())
  }

  @Test
  fun sameTimeFallsBackToLocal() {
    val out = OtpSync.merge(listOf(otp("x", "Local", 100.0)), emptyMap(), listOf(otp("x", "Remote", 100.0)), emptyMap())
    assertEquals("Local", out.otp[0].issuer)
  }
}
