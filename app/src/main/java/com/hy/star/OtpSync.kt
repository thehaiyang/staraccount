package com.hy.star

// 验证码同步：和密码（PwSync）同一条通道、同一个等级 —— 自己的加密文件、自己的合并、网页版看不见。
//   WebDAV: <server>/AccountAtlas/atlas.otp.enc.json；Gist: 第二个私有 gist，只放 atlas.otp.enc.json
// 信封与数据文件相同（{"v":1,"salt","iv","ct","at"}，AES-GCM + 同步密码派生）。明文（与 iOS 端一致）：
//   {"v":1,"otp":[<OtpAccount>…],"del":{"<id>":<ms>}}；按 id 取 updatedAt 新的，墓碑时间 >= updatedAt 就删
// 单独一个文件的原因：atlas.enc.json 是 web / iOS 都会重写的公共格式，它们不认识 otp 字段，一写就把整段丢掉。

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.Serializable

@Serializable
data class OtpCloud(
  val v: Int = 1,
  val otp: List<OtpAccount> = emptyList(),
  /** 墓碑：id -> 删除时间（与 AtlasData.deleted 同一套时间戳） */
  val del: Map<String, Double> = emptyMap(),
)

object OtpSync {
  const val FILE = "atlas.otp.enc.json"
  const val DESC = "星流账号 · 加密验证码（只有同步密码能解开）"
  private const val PREFS = "atlas_otpsync"
  private var prefs: SharedPreferences? = null

  fun init(ctx: Context) { if (prefs == null) prefs = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

  fun encode(c: OtpCloud): String =
    JSON.encodeToString(OtpCloud.serializer(), c.copy(del = c.del.toSortedMap()))

  fun decode(text: String): OtpCloud = JSON.decodeFromString(OtpCloud.serializer(), text)

  /** 与 Merge.merge 的 otp 分支同一套规则（PwMerge 之于密码，这个之于验证码）；旧的墓碑 90 天后丢掉 */
  fun merge(
    local: List<OtpAccount>,
    localDel: Map<String, Double>,
    remote: List<OtpAccount>,
    remoteDel: Map<String, Double>,
    now: Double = nowMS(),
  ): OtpCloud {
    val del = HashMap(localDel)
    for ((id, t) in remoteDel) del[id] = maxOf(del[id] ?: 0.0, t)

    val order = ArrayList<String>()
    val map = HashMap<String, OtpAccount>()
    for (x in local + remote) {
      val c = map[x.id]
      if (c != null) {
        if ((x.updatedAt ?: 0.0) > (c.updatedAt ?: 0.0)) map[x.id] = x
      } else {
        map[x.id] = x; order.add(x.id)
      }
    }
    var list = order.mapNotNull { map[it] }.filter { !((del[it.id] ?: -1.0) >= (it.updatedAt ?: 0.0)) }

    val live = list.map { it.id }.toSet()
    for (k in del.keys.toList()) if (k in live) del.remove(k)

    list = list.withIndex().sortedWith(compareBy({ it.value.order ?: 1e9 }, { it.index.toDouble() })).map { it.value }
    val old = now - 90 * 86_400_000.0
    return OtpCloud(1, list, del.filterValues { it >= old })
  }

  // 每个数据 gist 对应一个验证码 gist（读不到时清掉，下次重新找）
  fun gistFor(dataGist: String?): String? = prefs?.getString("otpgist.$dataGist", null)
  fun setGist(dataGist: String?, id: String?) {
    val e = prefs?.edit() ?: return
    if (id == null) e.remove("otpgist.$dataGist") else e.putString("otpgist.$dataGist", id)
    e.apply()
  }
}
