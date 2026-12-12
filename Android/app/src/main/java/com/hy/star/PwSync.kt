package com.hy.star

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/*
 * 密码同步: the per-site / App passwords ride along with 加密同步 in their OWN file, never in atlas.enc.json (the
 * web app rebuilds that from known fields and would drop them):
 *   Gist: a second private gist holding atlas.pw.enc.json. WebDAV: <server>/AccountAtlas/atlas.pw.enc.json.
 * Same envelope as the data file ({"v":1,"salt","iv","ct","at"}, AES-GCM with the sync key). Plaintext:
 *   {"v":1,"pw":{"<account id or identity.<id>>":{"p":"secret","u":<ms>} | {"d":true,"u":<ms>}}}
 * Per id the newer u wins (tie: deleted, then the larger text). The book lives in shared_prefs/atlas_pwsync.xml.
 */

/** one id in the password book. p != null: the password; d == true: deleted; neither: changed here, value only in the vault */
@Serializable
data class PwItem(val p: String? = null, val u: Long = 0, val d: Boolean? = null) {
  val dead get() = d == true
  val held get() = !dead && p == null
}

@Serializable
data class PwBook(val v: Int = 1, val pw: Map<String, PwItem> = emptyMap())

object PwMerge {
  private fun rank(x: PwItem) = if (x.dead) 2 else if (x.p != null) 1 else 0
  fun pick(a: PwItem, b: PwItem): PwItem = when {
    a.u != b.u -> if (a.u > b.u) a else b
    rank(a) != rank(b) -> if (rank(a) > rank(b)) a else b
    else -> if ((a.p ?: "") >= (b.p ?: "")) a else b
  }
  fun merge(a: Map<String, PwItem>, b: Map<String, PwItem>): Map<String, PwItem> =
    (a.keys + b.keys).sorted().associateWith { k ->
      val x = a[k]; val y = b[k]
      if (x == null) y!! else if (y == null) x else pick(x, y)
    }
  fun uploadable(m: Map<String, PwItem>) = m.filterValues { !it.held }
  fun changes(before: Map<String, PwItem>, after: Map<String, PwItem>): Map<String, PwItem> =
    after.filter { (k, v) -> !v.held && before[k] != v }
  /** 导入备份: each value beats the book only when pick() picks it, so a password deleted or changed later on
   *  another device stays that way. Returns the new book and how many entries were taken. */
  fun absorb(book: Map<String, PwItem>, incoming: Map<String, PwItem>): Pair<Map<String, PwItem>, Int> {
    val out = HashMap(book)
    var n = 0
    for ((k, v) in incoming) {
      if (v.p == null) continue
      val old = out[k]
      val win = if (old == null) v else pick(old, v)
      if (win === v && old != v) { out[k] = v; n++ }
    }
    return out.toSortedMap() to n
  }
  fun encode(m: Map<String, PwItem>): String = JSON.encodeToString(PwBook.serializer(), PwBook(1, m.toSortedMap()))
  fun decode(s: String): Map<String, PwItem> = JSON.decodeFromString(PwBook.serializer(), s).pw
  /** a password that is saved on this device but not (yet) in the book as a value: to be added with authentication */
  fun unsynced(vaultIds: Collection<String>, m: Map<String, PwItem>) = vaultIds.filter { m[it] == null || m[it]!!.held }.sorted()
}

interface LocalBox {
  fun seal(aad: String, plain: ByteArray): String?
  fun open(aad: String, blob: String?): ByteArray?
}

object KeystoreBox : LocalBox {
  private const val ALIAS = "atlas.local.v1"
  private fun key(): SecretKey {
    val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
    val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
      .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
      .setKeySize(256).build()
    return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply { init(spec) }.generateKey()
  }
  override fun seal(aad: String, plain: ByteArray): String? = runCatching {
    val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key())
    c.updateAAD(aad.toByteArray()); PwFormat.pack(c.iv, c.doFinal(plain))
  }.getOrNull()
  override fun open(aad: String, blob: String?): ByteArray? {
    val (iv, ct) = PwFormat.unpack(blob) ?: return null
    return runCatching {
      val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
      c.updateAAD(aad.toByteArray()); c.doFinal(ct)
    }.getOrNull()
  }
}

object PwSync {
  const val FILE = "atlas.pw.enc.json"
  const val DESC = "星流账号 · 加密密码（只有同步密码能解开）"
  const val PREFS = "atlas_pwsync"
  private const val LEDGER = "ledger"
  private var prefs: SharedPreferences? = null
  private var box: LocalBox = KeystoreBox
  private var cache: Map<String, PwItem>? = null
  var version by mutableIntStateOf(0); private set

  fun init(ctx: Context) { if (prefs == null) prefs = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

  fun book(): Map<String, PwItem> {
    cache?.let { return it }
    val raw = prefs?.getString(LEDGER, null)
    val m = raw?.let { box.open(LEDGER, it) }?.let { runCatching { PwMerge.decode(String(it)) }.getOrNull() } ?: emptyMap()
    cache = m; return m
  }
  private fun put(m: Map<String, PwItem>) {
    cache = m
    val blob = box.seal(LEDGER, PwMerge.encode(m).toByteArray())
    if (blob != null) prefs?.edit()?.putString(LEDGER, blob)?.commit()
    version++
  }
  private fun set(id: String, item: PwItem) { put(book() + (id to item)) }

  /** a password was saved here: its value when sync is on, otherwise only the fact that it changed (held) */
  fun noteSaved(id: String, pw: String) { set(id, if (Sync.on) PwItem(pw, nowMS().toLong()) else PwItem(null, nowMS().toLong())); Sync.schedule() }
  fun noteDeleted(id: String) { set(id, PwItem(null, nowMS().toLong(), true)); Sync.schedule() }
  /** 加入同步: an older password read from the vault after authentication. Keeps its time when it was held. */
  fun adopt(id: String, pw: String) {
    val old = book()[id]
    if (old != null && !old.held) return
    set(id, PwItem(pw, old?.u ?: 1))
  }
  fun pending(id: String): String? = book()[id]?.takeIf { !it.dead }?.p
  fun wipe(ids: Collection<String>, propagate: Boolean) {
    if (!propagate) { put(emptyMap()); return }
    val now = nowMS().toLong()
    put((book().keys + ids).associateWith { PwItem(null, now, true) })
    Sync.schedule()
  }
  fun adoptMerged(m: Map<String, PwItem>): Map<String, PwItem> {
    val ch = PwMerge.changes(book(), m)
    put(m)
    return ch
  }
  fun unsynced(vaultIds: Collection<String>) = PwMerge.unsynced(vaultIds, book())

  // 2.11 导出 / 导入备份: 密码 rides along in the same file as 验证码, and only when the user ticks it. The
  //   section is {"<id>": {"p":"secret","u":<ms>}}; a file without it leaves this device's passwords alone.
  fun exportValues(): Map<String, PwItem> = book().filterValues { !it.dead && it.p != null }.toSortedMap()

  /** 导入备份: the passwords the file carries become values in the book, moved into the Keystore on first view */
  fun importItems(m: Map<String, PwItem>): Int {
    if (m.isEmpty()) return 0
    val (next, n) = PwMerge.absorb(book(), m)
    if (n > 0) { put(next); Sync.schedule() }
    return n
  }

  fun encodeItems(m: Map<String, PwItem>): kotlinx.serialization.json.JsonElement =
    JSON.encodeToJsonElement(kotlinx.serialization.builtins.MapSerializer(String.serializer(), PwItem.serializer()), m.toSortedMap())

  fun decodeItems(el: kotlinx.serialization.json.JsonElement): Map<String, PwItem>? = runCatching {
    JSON.decodeFromJsonElement(kotlinx.serialization.builtins.MapSerializer(String.serializer(), PwItem.serializer()), el)
  }.getOrNull()

  // where the pw gist is, per data gist (cleared when it can't be read)
  fun gistFor(dataGist: String?): String? = prefs?.getString("gist.$dataGist", null)
  fun setGist(dataGist: String?, id: String?) {
    val e = prefs?.edit() ?: return
    if (id == null) e.remove("gist.$dataGist") else e.putString("gist.$dataGist", id)
    e.apply()
  }

  fun sha(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
