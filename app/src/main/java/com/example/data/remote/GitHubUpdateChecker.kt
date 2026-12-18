package com.example.data.remote

import android.util.Log
import com.example.data.model.AppUpdateConfigDoc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object GitHubUpdateChecker {
    private const val TAG = "GitHubUpdateChecker"
    private val REPO_REGEX = Regex("^[a-zA-Z0-9._-]+/[a-zA-Z0-9._-]+$")
    private val CODE_TAG_REGEX = Regex("VERSION_CODE=(\\d+)")

    fun isValidRepo(raw: String): Boolean = REPO_REGEX.matches(raw.trim())

    suspend fun fetchLatestRelease(rawRepo: String): AppUpdateConfigDoc? = withContext(Dispatchers.IO) {
        val repo = rawRepo.trim().removePrefix("https://github.com/").trim('/')
        if (!isValidRepo(repo)) return@withContext null

        var conn: HttpURLConnection? = null
        try {
            val endpoint = URL("https://api.github.com/repos/$repo/releases/latest")
            conn = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "ClinicQueue-Android")
            }

            if (conn.responseCode !in 200..299) {
                Log.w(TAG, "GitHub release check returned HTTP ${conn.responseCode}")
                return@withContext null
            }

            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val root = JSONObject(body)
            val tagName = root.optString("tag_name", "").trim()
            val releaseBody = root.optString("body", "").trim()
            val assets = root.optJSONArray("assets") ?: return@withContext null

            var apkUrl = ""
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name", "")
                val url = asset.optString("browser_download_url", "")
                if (name.endsWith(".apk", ignoreCase = true) && url.startsWith("https://")) {
                    apkUrl = url
                    break
                }
            }
            if (apkUrl.isBlank()) return@withContext null

            val parsedCode = parseVersionCode(tagName, releaseBody) ?: return@withContext null
            val displayVersion = tagName.removePrefix("v").removePrefix("V").ifBlank { parsedCode.toString() }
            val cleanNotes = releaseBody
                .lineSequence()
                .filterNot { it.contains("VERSION_CODE=") }
                .joinToString("\n")
                .trim()
                .take(400)

            AppUpdateConfigDoc(
                id = "github_latest",
                latestVersionCode = parsedCode.toLong(),
                latestVersionName = displayVersion.take(32),
                apkUrl = apkUrl,
                releaseNotes = cleanNotes,
                forceUpdate = false,
                githubRepo = repo
            )
        } catch (e: Exception) {
            Log.w(TAG, "GitHub release check failed: ${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun parseVersionCode(tagName: String, body: String): Int? {
        // Prefer explicit VERSION_CODE=N emitted by our GitHub Actions workflow
        val explicit = CODE_TAG_REGEX.find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (explicit != null && explicit > 0) return explicit

        // Fallback: parse v1.N -> 1 + N (matches workflow tag format)
        val nums = Regex("\\d+").findAll(tagName).mapNotNull { it.value.toIntOrNull() }.toList()
        return when {
            nums.size >= 2 && nums[0] == 1 -> 1 + nums[1]
            nums.size == 1 -> nums[0]
            else -> null
        }
    }
}
