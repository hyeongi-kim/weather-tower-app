package com.weathertower.app

import com.weathertower.app.data.UpdateChecker
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpdateCheckerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun releaseJson(
        tag: String = "v2.3",
        body: String = "- 자동 업데이트 추가\n- 레이더 지도 개선\n- versionCode: 5",
        assets: JSONArray = JSONArray().put(
            JSONObject()
                .put("name", "weather-tower-app-v2.3-debug.apk")
                .put("browser_download_url", "https://github.com/hyeongi-kim/weather-tower-app/releases/download/v2.3/weather-tower-app-v2.3-debug.apk")
                .put("size", 2700000)
                .put("digest", "sha256:abc123"),
        ),
    ): String = JSONObject()
        .put("tag_name", tag)
        .put("name", "날씨 관제탑 $tag")
        .put("body", body)
        .put("published_at", "2027-01-02T03:00:00Z")
        .put("assets", assets)
        .toString()

    @Test
    fun parsesLatestReleaseTagNotesVersionCodeAndAssets() {
        val release = UpdateChecker.parseLatestRelease(releaseJson())
        assertNotNull(release)
        release!!
        assertEquals("v2.3", release.tag)
        assertEquals("날씨 관제탑 v2.3", release.title)
        assertEquals(5, release.versionCode)
        assertEquals(1, release.assets.size)
        assertEquals("weather-tower-app-v2.3-debug.apk", release.assets[0].name)
        assertEquals(2700000L, release.assets[0].sizeBytes)
        assertEquals("sha256:abc123", release.assets[0].digest)
        assertTrue(release.assets[0].downloadUrl.startsWith("https://github.com/hyeongi-kim/weather-tower-app/releases/download/"))
        assertTrue(UpdateChecker.displayNotes(release).contains("레이더 지도 개선"))
        assertFalse(UpdateChecker.displayNotes(release).contains("versionCode"))
    }

    @Test
    fun parseLatestReleaseRejectsBrokenOrTaglessJson() {
        assertNull(UpdateChecker.parseLatestRelease("not json"))
        assertNull(UpdateChecker.parseLatestRelease("{}"))
        assertNull(UpdateChecker.parseLatestRelease(JSONObject().put("tag_name", "  ").toString()))
    }

    @Test
    fun parseVersionCodeReadsCommonSpellings() {
        assertEquals(4, UpdateChecker.parseVersionCode("versionCode: 4"))
        assertEquals(12, UpdateChecker.parseVersionCode("... versionCode=12 ..."))
        assertEquals(7, UpdateChecker.parseVersionCode("app version code: 7"))
        assertNull(UpdateChecker.parseVersionCode("변경 사항만 있음"))
        assertNull(UpdateChecker.parseVersionCode(null))
    }

    @Test
    fun comparesVersionNamesNumericallyNotLexically() {
        assertTrue(UpdateChecker.compareVersionNames("v2.10", "2.9") > 0)
        assertTrue(UpdateChecker.compareVersionNames("2.3", "v2.2") > 0)
        assertEquals(0, UpdateChecker.compareVersionNames("v2.2", "2.2"))
        assertTrue(UpdateChecker.compareVersionNames("2.2", "2.2.1") < 0)
        assertTrue(UpdateChecker.compareVersionNames("3.0", "2.99") > 0)
    }

    @Test
    fun isNewerPrefersVersionCodeAndFallsBackToTag() {
        val release = UpdateChecker.parseLatestRelease(releaseJson(tag = "v2.3", body = "versionCode: 5"))!!
        // 현재 2.2(코드 4) < 새 릴리스 코드 5
        assertTrue(UpdateChecker.isNewer("2.2", 4, release))
        // 이미 같은 코드(5)이고 이름도 2.3 → 새 버전 아님
        assertFalse(UpdateChecker.isNewer("2.3", 5, release))
        // 코드가 같아도 tag가 더 높으면 새 버전
        assertTrue(UpdateChecker.isNewer("2.2", 5, release))
        // versionCode가 본문에 없으면 tag vs 현재 버전 이름으로 비교
        val noCode = UpdateChecker.parseLatestRelease(releaseJson(tag = "v2.3", body = "변경 사항"))!!
        assertNull(noCode.versionCode)
        assertTrue(UpdateChecker.isNewer("2.2", 4, noCode))
        assertFalse(UpdateChecker.isNewer("2.3", 4, noCode))
        // 옛 릴리스는 새 버전이 아니다
        val older = UpdateChecker.parseLatestRelease(releaseJson(tag = "v2.1", body = "versionCode: 3"))!!
        assertFalse(UpdateChecker.isNewer("2.2", 4, older))
    }

    @Test
    fun pickApkAssetChoosesTheApkAsset() {
        val assets = JSONArray()
            .put(JSONObject().put("name", "notes.txt").put("browser_download_url", "https://example.com/notes.txt").put("size", 10))
            .put(JSONObject().put("name", "weather-tower-app-v2.3-debug.apk").put("browser_download_url", "https://example.com/app.apk").put("size", 100))
            .put(JSONObject().put("name", "other.apk").put("browser_download_url", "https://example.com/other.apk").put("size", 50))
        val release = UpdateChecker.parseLatestRelease(releaseJson(assets = assets))!!
        val picked = UpdateChecker.pickApkAsset(release)
        assertNotNull(picked)
        assertEquals("weather-tower-app-v2.3-debug.apk", picked!!.name)

        val noApk = UpdateChecker.parseLatestRelease(
            releaseJson(assets = JSONArray().put(JSONObject().put("name", "readme.md").put("browser_download_url", "https://example.com/r.md"))),
        )!!
        assertNull(UpdateChecker.pickApkAsset(noApk))
    }

    @Test
    fun verifyDownloadChecksSizeAndSha256Digest() {
        val file = tempFolder.newFile("update.apk")
        file.writeBytes(ByteArray(4096) { (it % 251).toByte() })
        val sha = UpdateChecker.sha256Hex(file)!!
        assertEquals(64, sha.length)

        val good = UpdateChecker.ReleaseAsset("a.apk", "https://example.com/a.apk", 4096, "sha256:$sha")
        assertTrue(UpdateChecker.verifyDownload(file, good))
        // digest 대소문자 무시
        assertTrue(UpdateChecker.verifyDownload(file, good.copy(digest = "SHA256:${sha.uppercase()}")))
        // 크기 불일치
        assertFalse(UpdateChecker.verifyDownload(file, good.copy(sizeBytes = 4095)))
        // digest 불일치(다른 파일)
        assertFalse(UpdateChecker.verifyDownload(file, good.copy(digest = "sha256:" + "0".repeat(64))))
        // digest가 없으면 크기만 확인
        assertTrue(UpdateChecker.verifyDownload(file, good.copy(digest = null)))
        // 없는 파일
        assertFalse(UpdateChecker.verifyDownload(java.io.File(tempFolder.root, "missing.apk"), good))
    }

    @Test
    fun formatsByteSizes() {
        assertEquals("", UpdateChecker.formatBytes(0))
        assertEquals("512 KB", UpdateChecker.formatBytes(512 * 1024))
        assertEquals("2.6 MB", UpdateChecker.formatBytes(2_700_000))
    }
}
