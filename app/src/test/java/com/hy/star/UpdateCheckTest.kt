package com.hy.star

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 检查更新: version comparison, the GitHub Release reader (version = tag_name, 更新日志 = body) and the legacy file */
class UpdateCheckTest {
  @Test fun compare() {
    assertTrue(VersionCmp.isNewer("2.7", "2.6"))
    assertTrue(VersionCmp.isNewer("2.6.1", "2.6"))
    assertTrue(VersionCmp.isNewer("2.10", "2.9"))      // numeric, not string order
    assertTrue(VersionCmp.isNewer("3.0", "2.99.9"))
    assertTrue(VersionCmp.isNewer("v2.7", "2.6"))
    assertFalse(VersionCmp.isNewer("2.6", "2.6"))
    assertFalse(VersionCmp.isNewer("2.6.0", "2.6"))
    assertFalse(VersionCmp.isNewer("2.6", "2.6.1"))
    assertFalse(VersionCmp.isNewer("2.5", "2.6"))
    assertEquals(0, VersionCmp.compare("2.6", "2.6.0"))
    assertEquals(-1, Integer.signum(VersionCmp.compare("2.3.3", "2.3.10")!!))
  }

  @Test fun notVersions() {
    assertNull(VersionCmp.compare("2.7", "dev"))
    assertNull(VersionCmp.compare("2.7-beta", "2.6"))
    assertNull(VersionCmp.compare("", "2.6"))
    assertNull(VersionCmp.compare("2..6", "2.6"))
    assertNull(VersionCmp.compare(null, "2.6"))
    assertFalse(VersionCmp.isNewer("abc", "2.6"))
    assertFalse(VersionCmp.isNewer("2.7", "dev"))      // not comparable: no popup
  }

  @Test fun releaseBuilds() {
    assertTrue(VersionCmp.isRelease("2.6"))
    assertTrue(VersionCmp.isRelease("1.0.0"))
    assertTrue(VersionCmp.isRelease("2.3.3"))
    assertFalse(VersionCmp.isRelease("dev"))           // Android CI test build
    assertFalse(VersionCmp.isRelease("0.0"))           // iOS CI test build
    assertFalse(VersionCmp.isRelease(null))
  }

  /** the shape GitHub's `releases/latest` returns (trimmed to what we read) */
  private val ghRelease = """
    {
      "url": "https://api.github.com/repos/thehaiyang/staraccount/releases/1",
      "html_url": "https://github.com/thehaiyang/staraccount/releases/tag/v1.2.0",
      "tag_name": "v1.2.0",
      "name": "星流账号 1.2.0",
      "published_at": "2026-12-12T09:30:00Z",
      "body": "## 更新内容\n- 导出备份支持验证码和密码\n- 软件更新改走 GitHub Releases\n\n### 修复\n* 清空数据后墓碑归属错误\n\n**Full Changelog**: https://github.com/x/y/compare/v1.1.0...v1.2.0",
      "assets": [
        { "name": "notes.txt", "browser_download_url": "https://github.com/thehaiyang/staraccount/releases/download/v1.2.0/notes.txt" },
        { "name": "app-release.apk", "browser_download_url": "https://github.com/thehaiyang/staraccount/releases/download/v1.2.0/app-release.apk" }
      ]
    }
  """.trimIndent()

  @Test fun readsGitHubRelease() {
    val i = UpdateInfo.parse(ghRelease)
    assertNotNull(i)
    assertEquals("1.2.0", i!!.version)                       // the leading v goes away
    assertEquals("https://github.com/thehaiyang/staraccount/releases/tag/v1.2.0", i.page)
    assertEquals("2026-12-12", i.publishedAt)
    // 更新日志 is grabbed from the markdown body, one line per change
    assertEquals(listOf("更新内容", "导出备份支持验证码和密码", "软件更新改走 GitHub Releases", "修复", "清空数据后墓碑归属错误"), i.notes)
    // the .apk asset wins over the Release page
    assertEquals("https://github.com/thehaiyang/staraccount/releases/download/v1.2.0/app-release.apk", i.url)
  }

  @Test fun releaseWithoutApkFallsBackToThePage() {
    val i = UpdateInfo.parse(ghRelease.replace("\"name\": \"app-release.apk\"", "\"name\": \"app-release.aab\""))!!
    assertEquals("https://github.com/thehaiyang/staraccount/releases/tag/v1.2.0", i.url)
  }

  @Test fun notesFromMarkdown() {
    val body = """
      # v1.1.0
      - 新增 [验证码同步](https://example.com/x) 的独立文件
      * `KeePass` 导入修好了
      1. 第三条
      > 引用行
      Full Changelog: https://github.com/x/y/compare
      ${"长".repeat(220)}
    """.trimIndent()
    val n = UpdateInfo.notesOf(body)
    assertEquals(listOf("v1.1.0", "新增 验证码同步 的独立文件", "KeePass 导入修好了", "第三条", "引用行"), n)
    assertEquals("正文里没有列表就不是日志", emptyList<String>(), UpdateInfo.notesOf(""))
    assertTrue("空 body 也不会崩", UpdateInfo.notesOf(null).isEmpty())
  }

  @Test fun legacyVersionJsonStillReads() {
    val i = UpdateInfo.parse("""{"version":"2.7","notes":["新功能","修复"],"url":"https://example.com/dl","password":"0874","github":"https://github.com/Ckxkx/account-atlas/releases/latest"}""")
    assertNotNull(i)
    assertEquals("2.7", i!!.version)
    assertEquals(listOf("新功能", "修复"), i.notes)
    assertEquals("https://example.com/dl", i.url)
    assertEquals("https://github.com/Ckxkx/account-atlas/releases/latest", i.page)
    assertNull(i.publishedAt)
    // missing / unsafe fields fall back, a bad version means no update info at all
    val j = UpdateInfo.parse("""{"version":"v2.8","url":"http://evil.example","notes":"x"}""")!!
    assertEquals("2.8", j.version)
    assertEquals(UpdateInfo.RELEASES, j.url)
    assertTrue(j.notes.isEmpty())
    assertNull(UpdateInfo.parse("""{"version":"latest"}"""))
    assertNull(UpdateInfo.parse("""{"tag_name":"nightly"}"""))
    assertNull(UpdateInfo.parse("<html>404</html>"))
    assertNull(UpdateInfo.parse(""))
  }

  @Test fun onceADayOnlyAfterASuccessfulFetch() {
    val day = UpdateRules.DAY
    val t0 = 1_700_000_000_000L
    assertTrue(UpdateRules.due(true, "2.6", 0L, t0))                 // never checked
    assertFalse(UpdateRules.due(false, "2.6", 0L, t0))               // 自动检查更新 off
    assertFalse(UpdateRules.due(true, "dev", 0L, t0))                // test builds never check by themselves
    assertFalse(UpdateRules.due(true, "2.6", t0, t0 + day - 1))      // checked less than a day ago
    assertTrue(UpdateRules.due(true, "2.6", t0, t0 + day))
    assertTrue(UpdateRules.due(true, "2.6", t0 + day, t0))           // clock moved back: check
    // a failed check (offline / 404 / bad file) keeps the old date, so the next launch tries again
    assertEquals(t0, UpdateRules.lastAfter(false, t0, t0 + 2 * day))
    assertTrue(UpdateRules.due(true, "2.6", UpdateRules.lastAfter(false, 0L, t0), t0 + 1))
    // a successful one counts as the day's check
    assertEquals(t0 + 5, UpdateRules.lastAfter(true, t0, t0 + 5))
    assertFalse(UpdateRules.due(true, "2.6", UpdateRules.lastAfter(true, 0L, t0), t0 + 1))
  }

  @Test fun popupRespectsSkip() {
    val i = UpdateInfo.parse("""{"version":"2.7"}""")!!
    assertTrue(UpdateRules.popup(i, "2.6", null))
    assertFalse(UpdateRules.popup(i, "2.6", "2.7"))                  // 跳过此版本
    assertTrue(UpdateRules.popup(i, "2.6", "2.6.1"))
    assertFalse(UpdateRules.popup(i, "2.7", null))
  }

  @Test fun updatePageStates() {
    val v27 = UpdateInfo.parse("""{"version":"2.7","notes":["新功能"]}""")!!
    assertEquals(UpdateScreen.Failed, UpdateScreen.of(null, "2.6"))
    assertEquals(UpdateScreen.Newer(v27), UpdateScreen.of(v27, "2.6"))
    // up to date: the latest Release's 更新日志 is shown either way (抓取自动)
    assertEquals(UpdateScreen.Latest(listOf("新功能")), UpdateScreen.of(v27, "2.7"))
    assertEquals(UpdateScreen.Latest(listOf("新功能")), UpdateScreen.of(v27, "2.7.0"))
    assertEquals(UpdateScreen.Latest(listOf("新功能")), UpdateScreen.of(v27, "2.8"))
    // CI test builds always see the latest release
    assertEquals(UpdateScreen.TestBuild(v27), UpdateScreen.of(v27, "dev"))
    assertEquals(UpdateScreen.Failed, UpdateScreen.of(null, "dev"))
  }

  @Test fun picksTheBestApkAsset() {
    // 真实 Release 常常挂多个 .apk（arm64 / x86_64 / wear），优先 universal，其次 app-release.apk
    fun rel(vararg names: String) = """
      {"tag_name":"v2.0.0","html_url":"https://github.com/thehaiyang/staraccount/releases/tag/v2.0.0",
       "assets":[${names.joinToString(",") { "{\"name\":\"$it\",\"browser_download_url\":\"https://gh/$it\"}" }}]}
    """.trimIndent()
    assertEquals("https://gh/app-arm64-v8a.apk", UpdateInfo.parse(rel("app-arm64-v8a.apk", "app-x86_64.apk"))!!.url)
    assertEquals("https://gh/staraccount-universal.apk", UpdateInfo.parse(rel("app-arm64-v8a.apk", "staraccount-universal.apk"))!!.url)
    assertEquals("https://gh/app-release.apk", UpdateInfo.parse(rel("other.apk", "app-release.apk"))!!.url)
  }

  @Test fun noReleaseIsNotAFailure() {
    // 仓库还在、GitHub 对 `releases/latest` 回 404：说的是「还没发版」，不是「没连上」
    val v = UpdateInfo.parse("""{"version":"1.0.0"}""")!!
    assertEquals(UpdateScreen.NoRelease, UpdateScreen.of(Fetch.Missing, "1.0.0"))
    assertEquals(UpdateScreen.Failed, UpdateScreen.of(Fetch.Error, "1.0.0"))
    assertEquals(UpdateScreen.Newer(v), UpdateScreen.of(Fetch.Ok(v), "0.9"))
    assertEquals(UpdateScreen.TestBuild(v), UpdateScreen.of(Fetch.Ok(v), "dev"))
  }

  @Test fun repoConstantsPointAtTheProject() {
    assertEquals("https://api.github.com/repos/thehaiyang/staraccount/releases/latest", UpdateInfo.API)
    assertEquals("https://github.com/thehaiyang/staraccount/releases", UpdateInfo.RELEASES)
    assertEquals("https://github.com/thehaiyang/staraccount", UpdateInfo.REPO_URL)
  }
}
