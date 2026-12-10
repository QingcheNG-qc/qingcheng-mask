package com.resukisu.resukisu.data.update

import android.os.Build
import android.util.Log
import com.resukisu.resukisu.BuildConfig
import com.resukisu.resukisu.data.network.NetworkRequestRepository
import com.resukisu.resukisu.domain.model.ManagerApkSource
import com.resukisu.resukisu.domain.model.ManagerUpdateChannel
import com.resukisu.resukisu.domain.model.ManagerUpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

class ManagerUpdateRepository(
    private val networkRequestRepository: NetworkRequestRepository,
) {
    private companion object {
        const val UPDATE_CALL_TIMEOUT_SECONDS = 8L
        const val TAG = "ManagerUpdateRepository"

        // 倾城自建更新源（仅 Gitee，不访问 GitHub）
        const val REPOSITORY = "z20121226/qingcheng-mask"
        const val GITEE_RELEASE_API = "https://gitee.com/api/v5/repos/$REPOSITORY/releases/latest"
        val API_HEADERS = mapOf(
            "Accept" to "application/json",
            "User-Agent" to "Qingcheng-Mask-Updater",
        )

        const val UNIVERSAL_ABI = "universal"
    }

    private val managerApkPattern = Regex(
        "^ReSukiSU_(.+)_(\\d+)-(arm64-v8a|armeabi-v7a|x86_64|universal)-release\\.apk$"
    )
    private val legacyApkPattern = Regex(
        "^qingcheng-mask-v?([0-9]+\\.[0-9]+\\.[0-9]+(?:\\.[0-9]+)?)(?:[-_](arm64-v8a|armeabi-v7a|x86_64|universal))?\\.apk$",
        RegexOption.IGNORE_CASE,
    )

    suspend fun checkStableUpdate(): ManagerUpdateInfo? =
        fetchLatestRelease(ManagerUpdateChannel.STABLE)

    /**
     * Gitee 没有 GitHub Actions 的 nightly 构建，Beta 频道与稳定频道共用最新 Release。
     * 保留该入口是为了不改变上层 [CheckManagerUpdateUseCase] 与 UI 的调用契约。
     */
    suspend fun checkBetaUpdate(): ManagerUpdateInfo? =
        fetchLatestRelease(ManagerUpdateChannel.BETA)

    private suspend fun fetchLatestRelease(channel: ManagerUpdateChannel): ManagerUpdateInfo? =
        withContext(Dispatchers.IO) {
            val supportedAbis = Build.SUPPORTED_ABIS.toList()
            val release = requestJson(GITEE_RELEASE_API) ?: return@withContext null
            val changelog = release.optString("body")
            val tagName = normalizeVersionName(release.optString("tag_name"))
            val assets = release.optJSONArray("assets") ?: return@withContext null
            val candidates = mutableListOf<ManagerApkCandidate>()

            for (index in 0 until assets.length()) {
                val asset = assets.optJSONObject(index) ?: continue
                val name = asset.optString("name")
                val parsed = parseApkName(name, tagName) ?: continue
                val downloadUrl = asset.optString("browser_download_url")
                if (downloadUrl.isBlank()) continue

                candidates += ManagerApkCandidate(
                    versionName = parsed.versionName,
                    versionCode = parsed.versionCode,
                    abi = parsed.abi,
                    fileName = parsed.fileName,
                    source = ManagerApkSource.DirectApk(downloadUrl),
                )
            }

            selectCandidate(candidates, supportedAbis)
                ?.toUpdateInfo(channel, changelog)
        }

    fun findNightlyApkEntry(
        entries: List<ZipEntryMetadata>,
        expectedVersionCode: Int,
        preferredAbi: String,
    ): ZipEntryMetadata? {
        val candidates = entries.mapNotNull { entry ->
            val parsed = parseApkName(entry.name.substringAfterLast('/'), null) ?: return@mapNotNull null
            if (parsed.versionCode == expectedVersionCode) entry to parsed else null
        }

        candidates.firstOrNull { (_, parsed) -> parsed.abi == preferredAbi }
            ?.first
            ?.let { return it }
        return candidates.firstOrNull { (_, parsed) -> parsed.abi == UNIVERSAL_ABI }?.first
    }

    private suspend fun requestJson(url: String): JSONObject? = networkRequestRepository
        .fetch(
            url = url,
            headers = API_HEADERS,
            forceNetwork = true,
            callTimeoutSeconds = UPDATE_CALL_TIMEOUT_SECONDS,
        )
        .onFailure { Log.w(TAG, "Gitee update request failed", it) }
        .mapCatching { JSONObject(it) }
        .getOrNull()

    private fun parseApkName(fileName: String, releaseVersionName: String?): ParsedApkName? {
        managerApkPattern.matchEntire(fileName)?.let { match ->
            val versionCode = match.groupValues[2].toIntOrNull() ?: return null
            return ParsedApkName(
                versionName = normalizeVersionName(match.groupValues[1]),
                versionCode = versionCode,
                abi = match.groupValues[3],
                fileName = fileName,
            )
        }

        legacyApkPattern.matchEntire(fileName)?.let { match ->
            val versionName = normalizeVersionName(match.groupValues[1])
            val versionCode = versionCodeFromName(versionName)
                ?: releaseVersionName?.let(::versionCodeFromName)
                ?: return null
            val abi = match.groupValues[2].ifBlank { UNIVERSAL_ABI }
            return ParsedApkName(
                versionName = versionName,
                versionCode = versionCode,
                abi = abi,
                fileName = fileName,
            )
        }

        // Fallback: any apk asset in latest release, use release tag version.
        if (fileName.endsWith(".apk", ignoreCase = true) && !releaseVersionName.isNullOrBlank()) {
            val versionCode = versionCodeFromName(releaseVersionName) ?: return null
            val abi = detectAbi(fileName)
            return ParsedApkName(
                versionName = releaseVersionName,
                versionCode = versionCode,
                abi = abi,
                fileName = fileName,
            )
        }
        return null
    }

    private fun selectCandidate(
        candidates: List<ManagerApkCandidate>,
        supportedAbis: List<String>,
    ): ManagerApkCandidate? {
        val latestVersionCode = candidates.maxOfOrNull { it.versionCode } ?: return null
        if (latestVersionCode <= BuildConfig.VERSION_CODE) return null

        val latestCandidates = candidates.filter { it.versionCode == latestVersionCode }
        supportedAbis.forEach { abi ->
            latestCandidates.firstOrNull { it.abi == abi }?.let { return it }
        }
        return latestCandidates.firstOrNull { it.abi == UNIVERSAL_ABI }
            ?: latestCandidates.firstOrNull()
    }

    private fun normalizeVersionName(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return trimmed
        return if (trimmed.startsWith("v", ignoreCase = true)) trimmed else "v$trimmed"
    }

    private fun versionCodeFromName(versionName: String): Int? {
        val parts = versionName.removePrefix("v").removePrefix("V").split('.')
        if (parts.size < 3) return null
        val major = parts[0].toIntOrNull() ?: return null
        val minor = parts[1].toIntOrNull() ?: return null
        val patch = parts[2].toIntOrNull() ?: return null
        if (major < 0 || minor < 0 || patch < 0) return null
        return major * 10000 + minor * 100 + patch
    }

    private fun detectAbi(name: String): String {
        val lower = name.lowercase()
        return when {
            "arm64-v8a" in lower || "arm64" in lower -> "arm64-v8a"
            "armeabi-v7a" in lower || "armeabi" in lower -> "armeabi-v7a"
            "x86_64" in lower -> "x86_64"
            "x86" in lower -> "x86_64"
            else -> UNIVERSAL_ABI
        }
    }

    private data class ParsedApkName(
        val versionName: String,
        val versionCode: Int,
        val abi: String,
        val fileName: String,
    )

    private data class ManagerApkCandidate(
        val versionName: String,
        val versionCode: Int,
        val abi: String,
        val fileName: String,
        val source: ManagerApkSource,
    ) {
        fun toUpdateInfo(
            channel: ManagerUpdateChannel,
            changelog: String = "",
        ) = ManagerUpdateInfo(
            channel = channel,
            versionCode = versionCode,
            versionName = versionName,
            abi = abi,
            fileName = fileName,
            source = source,
            changelog = changelog,
        )
    }
}
