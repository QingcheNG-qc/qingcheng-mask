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
            val assets = release.optJSONArray("assets") ?: return@withContext null
            val candidates = mutableListOf<ManagerApkCandidate>()

            for (index in 0 until assets.length()) {
                val asset = assets.optJSONObject(index) ?: continue
                val parsed = parseApkName(asset.optString("name")) ?: continue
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
            val parsed = parseApkName(entry.name.substringAfterLast('/')) ?: return@mapNotNull null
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

    private fun parseApkName(fileName: String): ParsedApkName? {
        val match = managerApkPattern.matchEntire(fileName) ?: return null
        val versionCode = match.groupValues[2].toIntOrNull() ?: return null
        return ParsedApkName(
            versionName = match.groupValues[1],
            versionCode = versionCode,
            abi = match.groupValues[3],
            fileName = fileName,
        )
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
        return latestCandidates.firstOrNull { it.abi == "universal" }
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
