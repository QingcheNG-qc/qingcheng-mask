package com.resukisu.resukisu.data.kernel

import android.app.Application
import com.resukisu.resukisu.Natives
import com.resukisu.resukisu.Natives.KernelPatchImplementation
import com.resukisu.resukisu.data.legacy.LegacyKernelCompat
import com.resukisu.resukisu.data.shell.KsuCliRepository
import com.resukisu.resukisu.data.system.isSELinuxPermissive
import com.resukisu.resukisu.domain.model.KernelFeatureSettings
import com.resukisu.resukisu.domain.model.KernelStatus
import com.resukisu.resukisu.domain.model.ManagerRecord
import com.resukisu.resukisu.domain.model.ManagerRuntimeInfo
import com.resukisu.resukisu.getKernelVersion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class KernelRepository(
    private val application: Application,
    private val ksuCliRepository: KsuCliRepository,
) {
    suspend fun getStatus(): KernelStatus = withContext(Dispatchers.IO) {
        val kernelVersion = getKernelVersion()
        val nativeIsManager = runCatching { Natives.isManager }.getOrDefault(false)
        val kernelPatchImplementation = runCatching {
            Natives.getKernelPatchImplementation()
        }.getOrDefault(KernelPatchImplementation.NONE)
        val isLegacyDevice = LegacyKernelCompat.isLegacy(kernelVersion)
        val nativeVersion = runCatching { Natives.version }.getOrDefault(-1)
        val isRootAvailable = runCatching { ksuCliRepository.rootAvailable() }.getOrDefault(false)
        // 4.x uses kpimg/kptools (KernelPatch) route. After flashing, native isManager may be false
        // but KernelPatch/root evidence exists; surface that as "installed" for status/UI.
        val legacyPatched = isLegacyDevice &&
            (kernelPatchImplementation != KernelPatchImplementation.NONE || (isRootAvailable && nativeVersion > 0))
        val ksuVersion = when {
            nativeIsManager -> nativeVersion.takeIf { it >= 0 }
            legacyPatched -> nativeVersion.takeIf { it > 0 } ?: 0
            else -> null
        }
        val kernelUapi = if (nativeIsManager) Natives.kernelUAPIVersion else null
        val managerUapi = runCatching { Natives.managerUAPIVersion }.getOrDefault(1)
        val fullVersion = runCatching { Natives.getFullVersion() }.getOrDefault("Unknown")
        val nativeFullFeatured = runCatching { Natives.isFullFeatured() }.getOrDefault(false)
        val isFullFeatured = isRootAvailable && (nativeFullFeatured || legacyPatched)
        KernelStatus(
            isManager = nativeIsManager,
            ksuVersion = ksuVersion,
            managerUAPIVersion = managerUapi,
            kernelUAPIVersion = kernelUapi,
            ksuFullVersion = "$fullVersion (${nativeVersion.coerceAtLeast(0)}/$kernelUapi)",
            lkmMode = ksuVersion?.let { if (kernelVersion.isGKI()) Natives.isLkmMode else null },
            kernelVersion = kernelVersion,
            isRootAvailable = isRootAvailable,
            isFullFeatured = isFullFeatured,
            isSELinuxPermissive = runCatching { isSELinuxPermissive() }.getOrDefault(false),
            isOfficialSignature = runCatching {
                ksuCliRepository.isOfficialSignature(application.packageResourcePath)
            }.getOrDefault(false),
            kernelPatchImplementation = kernelPatchImplementation,
            hookType = runCatching { Natives.getHookType() }.getOrDefault(""),
            isSafeMode = runCatching { Natives.isSafeMode }.getOrDefault(false),
            isLateLoadMode = runCatching { Natives.isLateLoadMode }.getOrDefault(false),
            isPrBuild = runCatching { Natives.isPrBuild }.getOrDefault(false),
        )
    }

    suspend fun getManagerRuntimeInfo(): ManagerRuntimeInfo = withContext(Dispatchers.IO) {
        ManagerRuntimeInfo(
            managers = runCatching { Natives.getManagersList()?.managers.orEmpty() }
                .getOrDefault(emptyList())
                .map { ManagerRecord(it.uid, it.signatureIndex) },
            dynamicSignatureEnabled = runCatching {
                Natives.getDynamicManager()?.isValid() == true
            }.getOrDefault(false),
        )
    }

    suspend fun getFeatureSettings(): KernelFeatureSettings = withContext(Dispatchers.IO) {
        val legacy = LegacyKernelCompat.isLegacyDevice()
        KernelFeatureSettings(
            suEnabled = runCatching { Natives.isSuEnabled() }.getOrDefault(false),
            kernelUmountEnabled = runCatching { Natives.isKernelUmountEnabled() }.getOrDefault(false),
            suLogEnabled = runCatching { Natives.isSuLogEnabled() }.getOrDefault(false),
            selinuxHideEnabled = runCatching {
                if (legacy) LegacyKernelCompat.isSelinuxHideEnabled(ksuCliRepository)
                else Natives.isSelinuxHideEnabled()
            }.getOrDefault(false),
            defaultUmountModules = runCatching { Natives.isDefaultUmountModules() }.getOrDefault(
                false
            ),
        )
    }

    suspend fun setSuEnabled(enabled: Boolean): Boolean = saveFeature {
        Natives.setSuEnabled(enabled)
    }

    suspend fun setKernelUmountEnabled(enabled: Boolean): Boolean = saveFeature {
        Natives.setKernelUmountEnabled(enabled)
    }

    suspend fun setSuLogEnabled(enabled: Boolean): Boolean = saveFeature {
        Natives.setSuLogEnabled(enabled)
    }

    suspend fun setSelinuxHideEnabled(enabled: Boolean): Int = withContext(Dispatchers.IO) {
        if (LegacyKernelCompat.isLegacyDevice()) {
            // 4.x has no native ReSukiSU selinux_hide feature: use KernelPatch marker file only.
            // Do not touch FolkPatch fpHide/fpUmount/fpPathHide/fpSpoof features.
            return@withContext if (LegacyKernelCompat.setSelinuxHideEnabled(ksuCliRepository, enabled)) {
                0
            } else {
                -1
            }
        }
        Natives.setSelinuxHideEnabled(enabled).also {
            ksuCliRepository.execKsud("feature save", true)
        }
    }

    suspend fun setDefaultUmountModules(enabled: Boolean): Boolean =
        withContext(Dispatchers.IO) { Natives.setDefaultUmountModules(enabled) }

    fun isLateLoadMode(): Boolean = runCatching { Natives.isLateLoadMode }.getOrDefault(false)

    private suspend fun saveFeature(block: () -> Boolean): Boolean = withContext(Dispatchers.IO) {
        block().also { success ->
            if (success) ksuCliRepository.execKsud("feature save", true)
        }
    }
}
