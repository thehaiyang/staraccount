package com.hy.star

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.KeyGenerator

/** 2.9 密码同步 (PwMerge) and 已保存的连接 (SavedConns): the logic iOS mirrors in PwSync.swift / Sync.swift */
class PwSyncTest {
  private fun pw(p: String, u: Long) = PwItem(p, u)
  private fun del(u: Long) = PwItem(null, u, true)
  private fun held(u: Long) = PwItem(null, u)

  @Test fun newerWinsPerId() {
    val a = mapOf("x" to pw("old", 1), "y" to pw("mine", 5))
    val b = mapOf("x" to pw("new", 2), "z" to pw("theirs", 3))
    val m = PwMerge.merge(a, b)
    assertEquals(pw("new", 2), m["x"])
    assertEquals(pw("mine", 5), m["y"])
    assertEquals(pw("theirs", 3), m["z"])
    assertEquals("merge is symmetric", m, PwMerge.merge(b, a))
  }

  @Test fun deleteSpreadsAndLaterSaveRevives() {
    val local = mapOf("x" to pw("secret", 1))
    val remote = mapOf("x" to del(2))
    assertTrue(PwMerge.merge(local, remote)["x"]!!.dead)
    // saved again after the delete: comes back everywhere
    assertEquals(pw("again", 3), PwMerge.merge(mapOf("x" to pw("again", 3)), remote)["x"])
  }

  @Test fun tiesAreDeterministic() {
    assertTrue("same time: deleted wins", PwMerge.pick(pw("a", 7), del(7)).dead)
    assertTrue(PwMerge.pick(del(7), pw("a", 7)).dead)
    assertEquals(pw("b", 7), PwMerge.pick(pw("a", 7), pw("b", 7)))
    assertEquals(pw("b", 7), PwMerge.pick(pw("b", 7), pw("a", 7)))
    assertEquals("a value beats a held marker of the same time", pw("a", 7), PwMerge.pick(held(7), pw("a", 7)))
  }

  @Test fun heldEntriesStayLocal() {
    // changed while sync was off: newer than the cloud, but never uploaded and never "applied"
    val local = mapOf("x" to held(9), "y" to pw("p", 1))
    val remote = mapOf("x" to pw("older", 4))
    val m = PwMerge.merge(local, remote)
    assertTrue(m["x"]!!.held)
    assertEquals(mapOf("y" to pw("p", 1)), PwMerge.uploadable(m))
    assertTrue(PwMerge.changes(local, m).isEmpty())
    // but a newer password from another device replaces the held one
    val m2 = PwMerge.merge(local, mapOf("x" to pw("newer", 12)))
    assertEquals(mapOf("x" to pw("newer", 12)), PwMerge.changes(local, m2))
  }

  @Test fun changesAreWhatThisDeviceMustApply() {
    val before = mapOf("a" to pw("1", 1), "b" to pw("2", 1))
    val after = PwMerge.merge(before, mapOf("a" to pw("1b", 2), "b" to pw("2", 1), "c" to del(3), "d" to pw("4", 3)))
    val ch = PwMerge.changes(before, after)
    assertEquals(setOf("a", "c", "d"), ch.keys)
    assertTrue(ch["c"]!!.dead)
  }

  @Test fun unsyncedIsVaultMinusBookValues() {
    val book = mapOf("a" to pw("1", 1), "b" to held(2), "c" to del(3))
    // b changed while sync was off, d predates the book: both need one look to be added; c was deleted elsewhere
    assertEquals(listOf("b", "d"), PwMerge.unsynced(listOf("a", "b", "d"), book))
  }

  @Test fun fileFormatIsSharedWithIOS() {
    // what iOS writes (JSONEncoder, sortedKeys): integer ms, tombstones without "p"
    val ios = """{"pw":{"acc-1":{"p":"hunter2","u":1733550000000},"identity.e1":{"d":true,"u":1733550000001}},"v":1}"""
    val m = PwMerge.decode(ios)
    assertEquals(pw("hunter2", 1733550000000), m["acc-1"])
    assertTrue(m["identity.e1"]!!.dead)
    assertNull(m["identity.e1"]!!.p)
    val text = PwMerge.encode(m)
    assertFalse("no null fields on the wire", text.contains("null"))
    assertTrue(text.contains("\"u\":1733550000000"))
    assertEquals(m, PwMerge.decode(text))
  }

  @Test fun sealedWithTheSyncKeyOnly() {
    val k = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey().encoded
    val book = mapOf("acc-1" to pw("hunter2", 5))
    val env = AtlasCrypto.seal(PwMerge.encode(book).toByteArray(), k, "c2FsdHNhbHRzYWx0c2FsdA==")
    assertFalse("never plaintext in the cloud", env.contains("hunter2"))
    assertEquals("c2FsdHNhbHRzYWx0c2FsdA==", AtlasCrypto.saltOf(env))
    assertEquals(book, PwMerge.decode(String(AtlasCrypto.open(env, k))))
  }

  @Test fun savedConnectionsKeyAndLabel() {
    val gh = SavedConn("github", "ghp_abc", "pw1234", "s", "k", gistId = "g1", at = 1)
    assertEquals("github|g1", gh.id)
    assertEquals("GitHub · 已保存", SavedConns.label(gh))
    val nut = SavedConn("webdav", "app", null, url = "https://dav.jianguoyun.com/dav/", user = "user@x", at = 2)
    assertEquals("坚果云 · user@x", SavedConns.label(nut))
    assertEquals("webdav|https://dav.jianguoyun.com/dav/|user@x", nut.id)
    assertEquals("WebDAV · nas.local · me", SavedConns.label(SavedConn("webdav", "t", url = "http://nas.local:5005/", user = "me")))
    // no gist yet: keyed by the token's hash, never the token itself
    val g = SavedConn("gitee", "secret-token")
    assertTrue(g.id.startsWith("gitee|t")); assertFalse(g.id.contains("secret"))
  }

  @Test fun upsertReplacesByIdAndKeepsKnownPassword() {
    val first = SavedConn("github", "ghp_old", "sync-pass", "salt1", "key1", gistId = "g1", at = 1)
    val other = SavedConn("webdav", "x", "p", url = "https://dav.jianguoyun.com/dav/", user = "a", at = 2)
    var list = SavedConns.upsert(SavedConns.upsert(emptyList(), first), other)
    assertEquals(listOf(other, first), list)
    // 关闭同步 later (the 同步密码 isn't known then): same gist and key, so the saved one stays
    list = SavedConns.upsert(list, SavedConn("github", "ghp_new", null, "salt1", "key1", gistId = "g1", at = 3))
    assertEquals(2, list.size)
    assertEquals("ghp_new", list[0].token)
    assertEquals("sync-pass", list[0].pass)
    // a different key (the cloud file was made again with another 同步密码): the old one is not carried over
    list = SavedConns.upsert(list, SavedConn("github", "ghp_new", null, "salt2", "key2", gistId = "g1", at = 4))
    assertNull(list[0].pass)
  }
}
