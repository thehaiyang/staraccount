package com.hy.star

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.11 导出 / 导入备份 treats 密码 the same way as 验证码: a checkbox of its own, and a section in the file that
 * only exists when the user asked for it. A file without `pw` leaves this device's passwords alone, and a password
 * that was changed or deleted later (newer stamp) wins over the older value a backup carries.
 */
class BackupPwTest {
  private val data = AtlasData(
    identities = listOf(Identity("i1", "email", "me@example.com", "主力邮箱", updatedAt = 1000.0)),
    accounts = listOf(Account("a1", "GitHub", "github.com", "开发", emptyList())),
  )
  private val pw = mapOf<String, PwItem>(
    "a1" to PwItem("gh-secret", 5000),
    "identity.i1" to PwItem("mail-secret", 1),
  )

  @Test fun pwSectionOnlyWhenAsked() {
    val with = backupJSONOf(data, includeOtp = false, pw = pw)
    assertEquals(2, backupPwCountOf(with))
    assertEquals("gh-secret", backupPwOf(with)!!["a1"]!!.p)
    assertEquals(5000L, backupPwOf(with)!!["a1"]!!.u)
    assertNull("no otp key when the box is unticked", backupOtpCountOf(with))

    val without = backupJSONOf(data, includeOtp = true, pw = null)
    assertNull("no pw key at all", backupPwCountOf(without))
    assertNull(backupPwOf(without))
    assertEquals(0, backupOtpCountOf(without))

    // nobody has a password saved: the tick produces no section (so importing it can never wipe anything)
    assertNull(backupPwCountOf(backupJSONOf(data, pw = emptyMap())))
  }

  @Test fun bothSectionsTogether() {
    val d = data.copy(otp = listOf(OtpAccount("o1", "totp", "GitHub", "octo", "JBSWY3DPEHPK3PXP", updatedAt = 1000.0)))
    val text = backupJSONOf(d, includeOtp = true, pw = pw)
    assertEquals(1, backupOtpCountOf(text))
    assertEquals(2, backupPwCountOf(text))
    assertEquals("JBSWY3DPEHPK3PXP", decodeAtlas(text).otp[0].secret)
  }

  @Test fun encryptedBackupKeepsPw() {
    val sealed = BackupCrypto.encrypt(backupJSONOf(data, pw = pw), "备份密码-1234")
    assertTrue(BackupCrypto.isEnvelope(sealed))
    val plain = BackupCrypto.decrypt(sealed, "备份密码-1234")
    assertEquals("mail-secret", backupPwOf(plain)!!["identity.i1"]!!.p)
  }

  @Test fun importTakesEverythingOnAFreshInstall() {
    val (book, n) = PwMerge.absorb(emptyMap(), pw)
    assertEquals(2, n)
    assertEquals(pw.toSortedMap(), book)
  }

  @Test fun newerChangeOnAnotherDeviceWins() {
    // the book already knows a newer password for a1 → the backup's older value must not overwrite it
    val book = mapOf("a1" to PwItem("changed-here", 9000))
    val (out, n) = PwMerge.absorb(book, pw)
    assertEquals("changed-here", out["a1"]!!.p)
    assertEquals(1, n)
  }

  @Test fun aDeleteStaysDeleted() {
    val book = mapOf("a1" to PwItem(null, 9000, true))
    val (out, n) = PwMerge.absorb(book, pw)
    assertTrue("deleted later wins over the old value", out["a1"]!!.dead)
    assertEquals(1, n)
    assertEquals("identity.i1", out.keys.first { it.startsWith("identity.") })
  }

  @Test fun anOlderDeleteDoesNotBlockTheBackup() {
    val book = mapOf("a1" to PwItem(null, 10, true))
    val (out, n) = PwMerge.absorb(book, pw)
    assertEquals("gh-secret", out["a1"]!!.p)
    assertEquals(2, n)
  }

  @Test fun heldMarkersAreNotOverwrittenByAStaleBackup() {
    // "held" = changed on this device while sync was off, value only in the Keystore, newer than the backup
    val book = mapOf("a1" to PwItem(null, 9000))
    val (out, n) = PwMerge.absorb(book, pw)
    assertNull(out["a1"]!!.p)
    assertEquals(1, n)
  }

  @Test fun tombstonesInTheFileAreIgnored() {
    val incoming = mapOf("a1" to PwItem(null, 9000, true))
    val (out, n) = PwMerge.absorb(mapOf("a1" to PwItem("keep", 1)), incoming)
    assertEquals(0, n)
    assertEquals("keep", out["a1"]!!.p)
  }

  @Test fun encodeDecodeRoundTrip() {
    val el = PwSync.encodeItems(pw)
    assertEquals(pw.toSortedMap(), PwSync.decodeItems(el))
    assertNull("garbage decodes to nothing", PwSync.decodeItems(kotlinx.serialization.json.JsonPrimitive("nope")))
  }
}
