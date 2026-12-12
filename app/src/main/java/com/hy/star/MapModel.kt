package com.hy.star

// 关系图: what the map draws, derived from the data alone (no Compose), so a delete can never leave a node,
// a thread or the focus pointing at something that is gone. Unit-tested in MapModelTest.

/** Deleting an identity: it goes, every App forgets it and every 微信 / QQ bound to it loses that binding.
 *  The one delete path (the detail sheet, whether opened from the 关系图, the wallet or a list). */
fun AtlasData.withoutIdentity(id: String): AtlasData = copy(
  identities = identities.filter { it.id != id }.map { if (id in it.bindIds) it.withBinds(it.bindIds - id) else it },
  accounts = accounts.map { a -> if (id in a.identityIds) a.copy(identityIds = a.identityIds.filter { it != id }) else a },
)

/** Deleting an App / website record. */
fun AtlasData.withoutAccount(id: String): AtlasData = copy(accounts = accounts.filter { it.id != id })

class MapModel(data: AtlasData) {
  companion object {
    /** the one focus is a node id, or an App as APP + its id */
    const val APP = "a:"
  }

  /** one node per distinct email / phone (and 微信 / QQ), in groups: 邮箱, 手机号, then the rest */
  val ids: List<Identity>
  /** node id -> the identity ids it stands for (duplicates that weren't merged share one node) */
  val members: Map<String, List<String>>
  /** apps, ordered by the first node they belong to so threads cross as little as possible */
  val apps: List<Account>
  /** threads: node id -> app id (only App ↔ identity; a 微信 / QQ binding is a tag on its node) */
  val threads: List<Pair<String, String>>

  init {
    val all = data.identities
    val ordered = all.filter { it.type == "email" } + all.filter { it.type == "phone" } + all.filter { it.type != "email" && it.type != "phone" }
    val m = LinkedHashMap<String, MutableList<String>>(); val keyNode = HashMap<String, String>()
    for (i in ordered) { val k = idKey(i) ?: i.id; val n = keyNode[k]; if (n != null) m[n]!!.add(i.id) else { keyNode[k] = i.id; m[i.id] = mutableListOf(i.id) } }
    members = m
    ids = ordered.filter { it.id in m }
    val rank = HashMap<String, Int>().apply { ids.forEachIndexed { k, i -> m[i.id]!!.forEach { put(it, k) } } }
    apps = data.accounts.sortedWith(Comparator { x, y ->
      val a = x.identityIds.mapNotNull { rank[it] }.minOrNull() ?: 999; val b = y.identityIds.mapNotNull { rank[it] }.minOrNull() ?: 999
      if (a != b) a - b else nameOrder.compare(x.name, y.name)
    })
    threads = ids.flatMap { i -> apps.filter { inNode(it, i.id) }.map { i.id to it.id } }
  }

  /** A card picked with one tap: its Apps move together to the very top of the right column, the rest (dimmed)
   *  keep their order below them. App indices in row order; same rule as MapLayout.arrange (iOS). */
  fun arrange(linked: List<Boolean>): List<Int> {
    val n = linked.size
    return (0 until n).filter { linked[it] } + (0 until n).filter { !linked[it] }
  }

  /** the left column's group of each node: 0 邮箱, 1 手机号, 2 the rest (微信 / QQ / logins) */
  val groups: List<Int> get() = ids.map { when (it.type) { "email" -> 0; "phone" -> 1; else -> 2 } }

  /** Where the left column draws its cards: [y] per node (in [ids] order), [labelY] per group (null = no label),
   *  and [pinGroup], the group whose name sits above a pinned card (null when nothing is pinned). */
  class Left(val y: List<Float>, val labelY: List<Float?>, val pinGroup: Int?, val height: Float)

  /** The left column for one pinned card (one tap / 只看它), or pinned = -1 for the column as laid out. */
  fun left(pinned: Int, cardH: Float, cardGap: Float, groupGap: Float, top: Float = 22f): Left =
    left(listOf(pinned), cardH, cardGap, groupGap, top)

  /** The left column with some cards pinned (one tap on a card: that card; one tap on an App: the cards it is
   *  threaded to). Pinned cards float to the very top in their own order, with their group's name above them when
   *  they share one group; the others keep their order below, each group under its own label again (a group whose
   *  cards are all pinned has no label below). Rows are cardH + cardGap apart, plus groupGap before each group;
   *  labels sit `top` above their first card. Same rule as MapLayout.column (iOS). */
  fun left(pinned: List<Int>, cardH: Float, cardGap: Float, groupGap: Float, top: Float = 22f): Left {
    val g = groups
    val pins = ids.indices.filter { it in pinned }
    val n = pins.size
    val order = pins + ids.indices.filter { it !in pins }
    val y = MutableList(ids.size) { 0f }; val label = MutableList<Float?>(3) { null }
    var gaps = 0f; var bottom = top
    order.forEachIndexed { r, k ->
      val inPin = r < n
      val start = r == 0 || r == n || (!inPin && g[k] != g[order[r - 1]])
      if (start && r > 0) gaps += groupGap
      y[k] = r * (cardH + cardGap) + gaps + top
      if (start && !inPin) label[g[k]] = y[k] - top
      bottom = y[k] + cardH
    }
    val pinGroup = if (n > 0 && pins.all { g[it] == g[pins[0]] }) g[pins[0]] else null
    return Left(y, label, pinGroup, bottom)
  }

  /** One tap on an App: the cards it is threaded to (indices into [ids]), which float to the top of the left column. */
  fun cardsOf(app: Account): List<Int> = ids.indices.filter { inNode(app, ids[it].id) }

  fun inNode(a: Account, node: String): Boolean { val g = members[node] ?: return false; return a.identityIds.any { it in g } }

  /** the App a focus is on, when the focus is an App ("a:<id>") rather than an identity node */
  fun focusedApp(focus: String?): Account? = focus?.takeIf { it.startsWith(APP) }?.let { f -> apps.firstOrNull { APP + it.id == f } }

  /** the focused node after a change: kept while it is a node; an identity that now sits inside another node
   *  (a duplicate) moves to that node; anything deleted means no focus (never a focus on something that is gone).
   *  An App focus ("a:<id>") stays while its App does. */
  fun resolve(focus: String?): String? {
    if (focus == null || focus in members) return focus
    if (focus.startsWith(APP)) return focus.takeIf { focusedApp(it) != null }
    return members.entries.firstOrNull { focus in it.value }?.key
  }
}
