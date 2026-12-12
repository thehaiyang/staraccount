package com.hy.star

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

// 检查更新 / 软件更新: the pure parts (no Android, no network), unit-tested in UpdateCheckTest.

/** version numbers like 2.6 / 2.6.1 (an optional leading v). Anything else is not comparable. */
object VersionCmp {
  fun parse(v: String?): List<Int>? {
    val s = v?.trim()?.removePrefix("v")?.removePrefix("V") ?: return null
    if (s.isEmpty()) return null
    val parts = s.split('.')
    if (parts.size > 4) return null
    return parts.map { p -> if (p.isEmpty() || p.length > 6 || !p.all { it in '0'..'9' }) return null else p.toInt() }
  }
  /** <0 / 0 / >0, or null when either side is not a version number. 2.6 == 2.6.0 */
  fun compare(a: String?, b: String?): Int? {
    val x = parse(a) ?: return null
    val y = parse(b) ?: return null
    for (i in 0 until maxOf(x.size, y.size)) {
      val d = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 })
      if (d != 0) return d
    }
    return 0
  }
  fun isNewer(remote: String?, installed: String?): Boolean = (compare(remote, installed) ?: 0) > 0
  /** a released build: CI test builds are "dev" (Android) / "0.0" (iOS) and never check by themselves */
  fun isRelease(installed: String?): Boolean = parse(installed)?.any { it > 0 } == true
}

/**
 * 一个可下载的版本。两个来源都能读：
 *   - GitHub Releases API 的 `releases/latest`（现在的来源：版本号取 `tag_name`，更新日志取 `body` 的 markdown 列表）
 *   - 老的 version.json（`version` / `notes` / `url` / `password` / `github`，网页版仍在用，读起来兼容）
 */
data class UpdateInfo(
  val version: String,
  /** 更新日志，已经从 markdown 里拆成一行一条 */
  val notes: List<String>,
  /** 点「去下载」打开的地址：Release 里附了 .apk 就直接下包，否则是 Release 页面 */
  val url: String,
  /** Release 页面（关于页 / 软件更新页展示「查看发布页」用） */
  val page: String?,
  /** 发布日期，形如 2026-12-12 */
  val publishedAt: String?,
) {
  companion object {
    /** 检查更新的仓库：读取 https://api.github.com/repos/<REPO>/releases/latest */
    const val REPO = "thehaiyang/staraccount"
    const val API = "https://api.github.com/repos/$REPO/releases/latest"
    const val RELEASES = "https://github.com/$REPO/releases"
    const val REPO_URL = "https://github.com/$REPO"
    /** 老 version.json 没写 url 时用的兜底 */
    const val DEFAULT_URL = RELEASES
    private const val MAX_NOTES = 20
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun str(o: JsonObject, k: String): String? = (o[k] as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()
    private fun safeUrl(s: String?): String? = s?.takeIf { it.startsWith("https://") && it.length < 400 }

    /**
     * markdown 正文 → 一行一条的更新日志：
     * 去掉列表符号 / 标题井号 / 引用符号、`**粗体**` 与反引号，`[文字](链接)` 只留文字，
     * 丢掉「Full Changelog」这类噪音行，最多 [MAX_NOTES] 条、每条 200 字。
     */
    fun notesOf(body: String?): List<String> = body.orEmpty()
      .replace("\r\n", "\n").lines()
      .map { raw ->
        raw.trim()
          // - / * / + / 1. 这类列表前缀
          .removePrefix("- ").removePrefix("* ").removePrefix("+ ")
          .replace(Regex("^\\d+[.)]\\s+"), "")
          .trimStart('#', '>', ' ')
          .replace(Regex("\\[([^]]*)]\\([^)]*\\)"), "$1")   // [文字](链接) → 文字
          .replace("**", "").replace("__", "").replace("`", "")
          .trim()
      }
      .filter { it.isNotEmpty() && it.length <= 200 }
      .filterNot { it.startsWith("Full Changelog", ignoreCase = true) || it.startsWith("What's Changed", ignoreCase = true) }
      .take(MAX_NOTES)

    /** GitHub Releases API 的一条 release */
    private fun fromRelease(o: JsonObject): UpdateInfo? {
      val v = str(o, "tag_name")?.removePrefix("v") ?: return null
      if (VersionCmp.parse(v) == null) return null
      val page = safeUrl(str(o, "html_url"))
      // 有多个 .apk 时挑最合适的一个：名字里带 universal 的 → app-release.apk → 其它
      fun rank(n: String) = when {
        n.contains("universal", ignoreCase = true) -> 0
        n == "app-release.apk" -> 1
        else -> 2
      }
      val apk = (o["assets"] as? JsonArray).orEmpty()
        .mapNotNull { (it as? JsonObject)?.let { a -> str(a, "name")?.let { n -> n to safeUrl(str(a, "browser_download_url")) } } }
        .filter { (n, u) -> n.endsWith(".apk", ignoreCase = true) && u != null }
        .minByOrNull { (n, _) -> rank(n) }
        ?.second
      return UpdateInfo(
        version = v,
        notes = notesOf(str(o, "body")),
        url = apk ?: page ?: RELEASES,
        page = page,
        publishedAt = str(o, "published_at")?.take(10)?.takeIf { it.length == 10 },
      )
    }

    /** 老的版本文件（网页版 huichen.dev 那种），保持可读 */
    private fun fromVersionFile(o: JsonObject): UpdateInfo? {
      val v = str(o, "version")?.removePrefix("v") ?: return null
      if (VersionCmp.parse(v) == null) return null
      val notes = (o["notes"] as? JsonArray).orEmpty()
        .mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.trim()?.take(200) }
        .filter { it.isNotEmpty() }.take(10)
      return UpdateInfo(v, notes, safeUrl(str(o, "url")) ?: DEFAULT_URL, safeUrl(str(o, "github")), null)
    }

    fun parse(text: String): UpdateInfo? = runCatching {
      val o = json.parseToJsonElement(text).jsonObject
      if (o.containsKey("tag_name")) fromRelease(o) else fromVersionFile(o)
    }.getOrNull()
  }
}

/** once a day at most; only a check that got a readable answer counts (a failed one retries next launch) */
object UpdateRules {
  const val DAY = 24 * 60 * 60 * 1000L
  fun due(auto: Boolean, installed: String?, last: Long, now: Long): Boolean =
    auto && VersionCmp.isRelease(installed) && (now - last !in 0 until DAY)
  /** the "last checked" time to keep after a fetch */
  fun lastAfter(fetched: Boolean, last: Long, now: Long): Long = if (fetched) now else last
  /** the automatic popup: newer than installed and not skipped */
  fun popup(info: UpdateInfo, installed: String?, skipped: String?): Boolean =
    VersionCmp.isNewer(info.version, installed) && skipped != info.version
}

/** what the 软件更新 page shows */
sealed class UpdateScreen {
  data object Checking : UpdateScreen()
  /** 网络不通 / 限流 / 返回的内容读不出来 */
  data object Failed : UpdateScreen()
  /** 仓库在，但还没有发布任何 Release（GitHub 对 `releases/latest` 回 404） */
  data object NoRelease : UpdateScreen()
  /** up to date; the notes are the latest Release's changelog either way (抓取自动，页面常看常新) */
  data class Latest(val notes: List<String>) : UpdateScreen()
  /** a newer version (a skipped one too: the page always shows it) */
  data class Newer(val info: UpdateInfo) : UpdateScreen()
  /** CI test build: the latest release, whatever its number */
  data class TestBuild(val info: UpdateInfo) : UpdateScreen()
  companion object {
    fun of(info: UpdateInfo?, installed: String?): UpdateScreen = when {
      info == null -> Failed
      !VersionCmp.isRelease(installed) -> TestBuild(info)
      VersionCmp.isNewer(info.version, installed) -> Newer(info)
      else -> Latest(info.notes)
    }
    /** one fetch result → the page state (NoRelease 和 Failed 是两件事：一个是「还没发版」，一个是「没连上」) */
    fun of(f: Fetch, installed: String?): UpdateScreen = when (f) {
      is Fetch.Ok -> of(f.info, installed)
      Fetch.Missing -> NoRelease
      Fetch.Error -> Failed
    }
  }
}

/** 一次检查的结果：拿到版本、仓库里还没有 Release、或者没查成 */
sealed class Fetch {
  data class Ok(val info: UpdateInfo) : Fetch()
  data object Missing : Fetch()
  data object Error : Fetch()
}
