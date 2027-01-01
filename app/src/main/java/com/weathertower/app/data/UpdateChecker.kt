package com.weathertower.app.data

import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * GitHub Releases 기반 앱 내 원클릭 자동 업데이트.
 * - `https://api.github.com/repos/hyeongi-kim/weather-tower-app/releases/latest` (공개 저장소, 토큰 불필요)
 * - 릴리스 본문에 `versionCode: 4` 같은 줄이 있으면 그 값을, 없으면 tag(`v2.3`)를 현재 버전과 비교한다.
 * - APK 자산을 내려받아 FileProvider URI로 시스템 설치 창을 띄우는 것은 MainActivity가 맡는다.
 */
object UpdateChecker {
    const val REPO = "hyeongi-kim/weather-tower-app"
    const val LATEST_RELEASE_URL = "https://api.github.com/repos/$REPO/releases/latest"
    const val GITHUB_ACCEPT = "application/vnd.github+json"

    data class ReleaseAsset(
        val name: String,
        val downloadUrl: String,
        val sizeBytes: Long,
        val digest: String?,
    )

    data class LatestRelease(
        val tag: String,
        val title: String,
        val notes: String,
        val publishedAt: String,
        val versionCode: Int?,
        val assets: List<ReleaseAsset>,
    )

    fun normalizeTag(tag: String): String = tag.trim().removePrefix("v").removePrefix("V")

    /** 릴리스 본문에서 `versionCode: 4`, `versionCode=4` 같은 표기를 찾는다. */
    fun parseVersionCode(text: String?): Int? {
        if (text.isNullOrBlank()) return null
        val match = Regex("(?i)version\\s*_?code\\s*[:=]\\s*(\\d+)").find(text) ?: return null
        return match.groupValues[1].toIntOrNull()
    }

    fun parseLatestRelease(json: String): LatestRelease? {
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val tag = obj.optString("tag_name").trim()
        if (tag.isEmpty()) return null
        val notes = obj.optString("body")
        val assets = ArrayList<ReleaseAsset>()
        val array = obj.optJSONArray("assets")
        if (array != null) {
            for (i in 0 until array.length()) {
                val a = array.optJSONObject(i) ?: continue
                val url = a.optString("browser_download_url").trim()
                val name = a.optString("name").trim()
                if (url.isEmpty() || name.isEmpty()) continue
                val digest = a.optString("digest").trim().takeIf { it.isNotEmpty() }
                assets += ReleaseAsset(name, url, a.optLong("size", 0L), digest)
            }
        }
        return LatestRelease(
            tag = tag,
            title = obj.optString("name").trim().ifEmpty { tag },
            notes = notes.trim(),
            publishedAt = obj.optString("published_at").trim(),
            versionCode = parseVersionCode(notes),
            assets = assets,
        )
    }

    /** "2.10 > 2.9" 처럼 점으로 나눈 숫자를 자릿수와 무관하게 비교한다. (-1/0/1) */
    fun compareVersionNames(a: String, b: String): Int {
        val pa = normalizeTag(a).split('.', '-', ' ')
        val pb = normalizeTag(b).split('.', '-', ' ')
        val n = maxOf(pa.size, pb.size)
        for (i in 0 until n) {
            val x = pa.getOrNull(i)?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0
            val y = pb.getOrNull(i)?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0
            if (x != y) return if (x > y) 1 else -1
        }
        return 0
    }

    /**
     * 새 버전 여부. 릴리스에 versionCode가 적혀 있으면 그 값을 우선 비교하고,
     * 없거나 같으면 tag(예: v2.3)와 현재 VERSION_NAME을 비교한다.
     */
    fun isNewer(currentVersionName: String, currentVersionCode: Int, release: LatestRelease): Boolean {
        val latestCode = release.versionCode
        if (latestCode != null && latestCode != currentVersionCode) return latestCode > currentVersionCode
        return compareVersionNames(release.tag, currentVersionName) > 0
    }

    fun pickApkAsset(release: LatestRelease): ReleaseAsset? {
        val apks = release.assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        if (apks.isEmpty()) return null
        return apks.firstOrNull { it.name.contains("weather-tower", ignoreCase = true) } ?: apks.first()
    }

    /** GitHub Releases API 호출(공개 저장소 — 토큰 없이 시간당 60회). 실패하면 null. */
    fun fetchLatest(timeoutMs: Int = 8000): LatestRelease? {
        return try {
            val json = WeatherApi.getJson(
                LATEST_RELEASE_URL,
                timeoutMs = timeoutMs,
                userAgent = WeatherApi.USER_AGENT,
                accept = GITHUB_ACCEPT,
            )
            parseLatestRelease(json)
        } catch (t: Throwable) {
            null
        }
    }

    /**
     * APK 다운로드. 진행률(0~100)을 onProgress로 알린다.
     * 임시 파일(.part)에 받은 뒤 크기가 맞을 때만 대상 경로로 옮긴다.
     */
    fun downloadApk(
        url: String,
        dest: File,
        onProgress: (Int) -> Unit = {},
        timeoutMs: Int = 30000,
    ): Boolean {
        var connection: HttpURLConnection? = null
        var tmp: File? = null
        try {
            dest.parentFile?.mkdirs()
            tmp = File(dest.parentFile, dest.name + ".part")
            if (tmp.exists()) tmp.delete()
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = timeoutMs
                instanceFollowRedirects = true
                useCaches = false
                setRequestProperty("User-Agent", WeatherApi.USER_AGENT)
                setRequestProperty("Accept", "application/octet-stream")
            }
            val code = connection.responseCode
            if (code !in 200..299) return false
            val total = connection.contentLengthLong
            var readTotal = 0L
            var lastPct = -1
            connection.inputStream.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        readTotal += n
                        if (total > 0) {
                            val pct = ((readTotal * 100) / total).toInt().coerceIn(0, 100)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                    out.flush()
                }
            }
            if (total > 0 && readTotal != total) {
                tmp.delete()
                return false
            }
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.delete()
                return false
            }
            onProgress(100)
            return true
        } catch (t: Throwable) {
            runCatching { tmp?.delete() }
            return false
        } finally {
            connection?.disconnect()
        }
    }

    fun sha256Hex(file: File): String? {
        return runCatching {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull()
    }

    /** 내려받은 APK 검증: 자산 크기 + GitHub이 알려 준 sha256 digest(있으면). */
    fun verifyDownload(file: File, asset: ReleaseAsset): Boolean {
        if (!file.exists()) return false
        if (asset.sizeBytes > 0 && file.length() != asset.sizeBytes) return false
        val digest = asset.digest?.trim()?.lowercase()
        if (digest != null && digest.startsWith("sha256:")) {
            val expected = digest.removePrefix("sha256:").trim()
            val actual = sha256Hex(file) ?: return false
            return actual.equals(expected, ignoreCase = true)
        }
        return true
    }

    /** 릴리스 본문에서 업데이트 UI에 보여 줄 요약만 남긴다(versionCode 메타 줄 제거). */
    fun displayNotes(release: LatestRelease): String {
        val lines = release.notes.lines().filterNot { line ->
            Regex("(?i)^\\s*[-*]?\\s*version\\s*_?code\\s*[:=]").containsMatchIn(line)
        }
        return lines.joinToString("\n").trim().ifEmpty { "변경 사항 요약이 없습니다." }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0) return ""
        if (bytes < 1024 * 1024) return "${(bytes + 1023) / 1024} KB"
        return String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    }
}
