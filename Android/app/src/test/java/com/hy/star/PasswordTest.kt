package com.hy.star

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 密码（仅本机）: the parts that don't need a device — the blob format and the 30 s clipboard clear. */
class PasswordTest {
  private class FakeClip : ClipPort {
    var text: String? = null
    var readable = true
    var clears = 0
    override fun set(text: String): Boolean { this.text = text; return true }
    override fun read(): String? = if (readable) text else null
    override fun clear() { text = null; clears++ }
  }

  @Test fun blobRoundTrips() {
    val iv = ByteArray(12) { it.toByte() }
    val ct = ByteArray(40) { (it * 7).toByte() }
    val (iv2, ct2) = PwFormat.unpack(PwFormat.pack(iv, ct))!!
    assertArrayEquals(iv, iv2); assertArrayEquals(ct, ct2)
  }

  @Test fun malformedBlobsAreRejected() {
    assertNull(PwFormat.unpack(null))
    assertNull(PwFormat.unpack(""))
    assertNull(PwFormat.unpack("2:AAAA:BBBB"))
    assertNull(PwFormat.unpack("1:not base64!:AAAA"))
    assertNull("IV must be 12 bytes", PwFormat.unpack(PwFormat.pack(ByteArray(8), ByteArray(32))))
    assertNull("shorter than a GCM tag", PwFormat.unpack(PwFormat.pack(ByteArray(12), ByteArray(15))))
  }

  @Test fun clipboardClearsAfter30Seconds() {
    val port = FakeClip(); val c = SecretClip(port)
    assertTrue(c.copy("hunter2", now = 1_000))
    assertEquals("hunter2", port.text)
    assertFalse("not yet", c.expire(now = 30_999))
    assertEquals("hunter2", port.text)
    assertTrue(c.expire(now = 31_000))
    assertNull(port.text)
    assertFalse("only once", c.expire(now = 99_000))
    assertEquals(1, port.clears)
  }

  @Test fun somethingCopiedLaterIsLeftAlone() {
    val port = FakeClip(); val c = SecretClip(port)
    c.copy("hunter2", now = 0)
    port.text = "the user's own copy"
    assertFalse(c.expire(now = 60_000))
    assertEquals("the user's own copy", port.text)
    assertFalse(c.pending)
  }

  @Test fun unreadableClipboardIsClearedAnyway() {
    // Android 10+ can't read the clipboard from the background: clear rather than leave a password there
    val port = FakeClip(); val c = SecretClip(port)
    c.copy("hunter2", now = 0)
    port.readable = false
    assertTrue(c.expire(now = 30_000))
    assertNull(port.text)
  }
}
