package com.hy.star

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 墓碑归属：验证码有自己的 otpDeleted，不再和身份 / 站点挤在 deleted 里。
 * 这组用例锁住三件事：新墓碑生效、旧墓碑仍兼容、两张表不互相污染。
 */
class MergeOtpTest {

  /** 用真实毫秒：Merge 会把 90 天前的墓碑清掉 */
  private val now = nowMS()

  private fun otp(id: String, up: Double?) =
    OtpAccount(id = id, issuer = id, username = "", secret = "JBSWY3DPEHPK3PXP", updatedAt = up)

  @Test
  fun otpDeletedRemovesEntry() {
    val a = AtlasData(otp = listOf(otp("x", now - 2000)), otpDeleted = mapOf("x" to now - 1000))
    val m = Merge.merge(a, AtlasData(), now)
    assertTrue(m.otp.isEmpty())
    assertEquals(now - 1000, m.otpDeleted["x"]!!, 0.001)
  }

  @Test
  fun legacyTombstoneInDeletedStillWorks() {
    // 旧版把验证码墓碑写在 deleted 里：升级后仍要能删掉，不能复活
    val a = AtlasData(otp = listOf(otp("x", now - 2000)), deleted = mapOf("x" to now - 1000))
    val m = Merge.merge(a, AtlasData(), now)
    assertTrue("旧版 deleted 里的墓碑必须继续生效", m.otp.isEmpty())
  }

  @Test
  fun otpDeletedTakesNewestFromBothSides() {
    val a = AtlasData(otpDeleted = mapOf("x" to now - 5000))
    val b = AtlasData(otpDeleted = mapOf("x" to now - 1000, "y" to now - 2000))
    val m = Merge.merge(a, b, now)
    assertEquals(now - 1000, m.otpDeleted["x"]!!, 0.001)
    assertEquals(now - 2000, m.otpDeleted["y"]!!, 0.001)
  }

  @Test
  fun liveEntryDropsItsTombstone() {
    // 撤销删除之后：条目回来了，墓碑就该消失
    val a = AtlasData(otp = listOf(otp("x", now - 1000)), otpDeleted = mapOf("x" to now - 2000))
    val m = Merge.merge(a, AtlasData(), now)
    assertEquals(1, m.otp.size)
    assertTrue(m.otpDeleted.isEmpty())
  }

  @Test
  fun accountTombstoneNeverLeaksIntoOtpTable() {
    val a = AtlasData(deleted = mapOf("acct" to now - 1000))
    val m = Merge.merge(a, AtlasData(), now)
    assertTrue(m.otpDeleted.isEmpty())
    assertEquals(now - 1000, m.deleted["acct"]!!, 0.001)
  }

  @Test
  fun otpTombstoneNeverLeaksIntoDeleted() {
    val a = AtlasData(otpDeleted = mapOf("x" to now - 1000))
    val m = Merge.merge(a, AtlasData(), now)
    assertTrue(m.deleted.isEmpty())
    assertEquals(now - 1000, m.otpDeleted["x"]!!, 0.001)
  }

  @Test
  fun otpDeletedSurvivesFileRoundTrip() {
    val d = AtlasData(otp = listOf(otp("x", now - 2000)), otpDeleted = mapOf("y" to now - 1000))
    val back = decodeAtlas(encodeAtlas(d))
    assertEquals(d.otpDeleted, back.otpDeleted)
    assertEquals(d.otp.map { it.id }, back.otp.map { it.id })
  }
}
