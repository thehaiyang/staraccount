package com.hy.star

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 导出 / 导入备份 now carries 验证码 (2.10):
 *   - backupJSONOf writes an `otp` list next to identities / accounts / categories
 *   - the section decides what importBackup does: present → replace this device's 验证码,
 *     absent (web / iOS / older Android backups) → leave them alone
 *   - a 验证码's secret survives the whole path, including the password-encrypted envelope
 */
class BackupOtpTest {
  private val a = OtpAccount(newID(), "totp", "GitHub", "octo", "JBSWY3DPEHPK3PXP", updatedAt = 1000.0)
  private val b = OtpAccount(newID(), "hotp", "Steam", "me", "KRSXG5CTMVRXEZLU", digits = 5, counter = 7, order = 2.0)
  private val data = AtlasData(
    identities = listOf(Identity(newID(), "email", "me@example.com", "主力邮箱", updatedAt = 1000.0)),
    accounts = listOf(Account(newID(), "GitHub", "github.com", "开发", emptyList())),
    otp = listOf(a, b),
  )

  @Test fun backupCarriesSecrets() {
    val text = backupJSONOf(data)
    assertTrue("keeps the app / version header", text.contains("\"app\": \"atlas\""))
    assertTrue("secret is in the file", text.contains(a.secret))
    assertTrue("HOTP counter is in the file", text.contains("\"counter\": 7"))
  }

  @Test fun roundTripKeepsOtp() {
    val back = decodeAtlas(backupJSONOf(data))
    assertEquals(2, back.otp.size)
    assertEquals(a.secret, back.otp[0].secret)
    assertEquals(b.secret, back.otp[1].secret)
    assertEquals(7L, back.otp[1].counter)
    assertEquals(5, back.otp[1].digits)
    assertEquals(2.0, back.otp[1].order!!, 0.0)
    assertEquals("identity / account sections are untouched", 1, back.accounts.size)
    assertTrue("no tombstones in a fresh snapshot", back.otpDeleted.isEmpty())
  }

  @Test fun countTellsTheTwoKindsApart() {
    assertEquals(2, backupOtpCountOf(backupJSONOf(data)))
    // an empty list is still a section: importing it clears this device's 验证码
    assertEquals(0, backupOtpCountOf(backupJSONOf(AtlasData())))
    // what the web app / iOS / an older Android build writes: no section at all → leave this device alone
    assertNull(backupOtpCountOf("""{"app":"atlas","version":1,"identities":[],"accounts":[]}"""))
    // not JSON at all
    assertNull(backupOtpCountOf("这不是备份"))
    assertNull(backupOtpCountOf("""{"app":"atlas","otp":"nope"}"""))
  }

  @Test fun oldBackupWithoutOtpStillReads() {
    val old = """{"app":"atlas","version":1,
      "identities":[{"id":"i1","type":"email","value":"a@b.c"}],
      "accounts":[{"id":"a1","name":"GitHub","domain":"github.com","category":"开发"}]}""".trimIndent()
    val d = decodeAtlas(old)
    assertEquals(1, d.identities.size)
    assertEquals(1, d.accounts.size)
    assertTrue("nothing invented", d.otp.isEmpty())
    assertNull("no otp section", backupOtpCountOf(old))
  }

  @Test fun passwordEncryptedBackupKeepsOtp() {
    val text = backupJSONOf(data)
    val sealed = BackupCrypto.encrypt(text, "备份密码-1234")
    assertTrue("envelope, not plain JSON", BackupCrypto.isEnvelope(sealed))
    val plain = BackupCrypto.decrypt(sealed, "备份密码-1234")
    assertEquals(2, backupOtpCountOf(plain))
    assertEquals(a.secret, decodeAtlas(plain).otp[0].secret)
  }
}
