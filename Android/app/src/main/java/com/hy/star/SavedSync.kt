package com.hy.star

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.Serializable

/*
 * 已保存的连接: the connection (token / 应用密码 / 同步密码 included) stays on this device for one-tap reconnect.
 * One entry of shared_prefs/atlas_sync_saved.xml, sealed by KeystoreBox (AAD = its id), out of backup and
 * device transfer; salt / key are the derived sync key.
 */
@Serializable
data class SavedConn(
  val provider: String,
  val token: String,
  val pass: String? = null,
  val salt: String? = null,
  val key: String? = null,
  val url: String? = null,
  val user: String? = null,
  val gistId: String? = null,
  val at: Long = 0,
) {
  val id: String get() = SavedConns.idOf(provider, url, user, gistId, token)
}

object SavedConns {
  const val PREFS = "atlas_sync_saved"
  private var prefs: SharedPreferences? = null
  private var box: LocalBox = KeystoreBox
  var version by mutableIntStateOf(0); private set

  fun idOf(provider: String, url: String?, user: String?, gistId: String?, token: String): String =
    if (provider == "webdav") "webdav|${url ?: ""}|${user ?: ""}"
    else "$provider|" + (gistId ?: ("t" + PwSync.sha(token.trim()).take(16)))

  fun title(c: SavedConn): String = when (c.provider) {
    "gitee" -> "Gitee"
    "webdav" -> Sync.davHost(c.url).let { h -> if ("jianguoyun" in h) "坚果云" else "WebDAV · $h" }
    else -> "GitHub"
  }
  fun label(c: SavedConn): String = title(c) + " · " + (if (c.provider == "webdav" && !c.user.isNullOrEmpty()) c.user else "已保存")

  /** adds or replaces by id; a 同步密码 already known for the same connection and key is kept. Newest first. */
  fun upsert(list: List<SavedConn>, c: SavedConn): List<SavedConn> {
    val old = list.firstOrNull { it.id == c.id }
    val keep = if (c.pass == null && old?.pass != null && (c.salt == null || old.salt == c.salt)) c.copy(pass = old.pass) else c
    return (list.filter { it.id != c.id } + keep).sortedByDescending { it.at }
  }

  fun init(ctx: Context) { if (prefs == null) prefs = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

  fun all(): List<SavedConn> {
    val p = prefs ?: return emptyList()
    return p.all.mapNotNull { (id, v) ->
      val plain = box.open(id, v as? String) ?: return@mapNotNull null
      runCatching { JSON.decodeFromString(SavedConn.serializer(), String(plain)) }.getOrNull()
    }.sortedByDescending { it.at }
  }
  fun remember(c: SavedConn) {
    val p = prefs ?: return
    val list = upsert(all(), c)
    val e = list.first { it.id == c.id }
    val blob = box.seal(e.id, JSON.encodeToString(SavedConn.serializer(), e).toByteArray()) ?: return
    p.edit().putString(e.id, blob).commit()
    version++
  }
  fun forget(id: String) { prefs?.edit()?.remove(id)?.commit(); version++ }
}
