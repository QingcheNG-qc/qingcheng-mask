package com.qingcheng.mask.data.kernel

import android.app.Application
import com.qingcheng.mask.Natives
import com.qingcheng.mask.Natives.KernelPatchImplementation
import com.qingcheng.mask.data.legacy.LegacyKernelCompat
import com.qingcheng.mask.data.shell.KsuCliRepository
import com.qingcheng.mask.data.system.isSELinuxPermissive
import com.qingcheng.mask.domain.model.KernelFeatureSettings
import com.qingcheng.mask.domain.model.KernelStatus
import com.qingcheng.mask.domain.model.ManagerRecord
import com.qingcheng.mask.domain.model.ManagerRuntimeInfo
import com.qingcheng.mask.getKernelVersion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class KernelRepository(
    private val application: Application,
    private val ksuCliRepository: KsuCliRepository,
    private val kpmControlRepository: com.qingcheng.mask.data.kpm.KpmControlRepository,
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
        // and KernelSU ioctl/prctl probes stay silent on a KernelPatch kernel; apd is the runtime
        // proof that our KernelPatch/kpimg image is actually booted.
        val legacyKernelPatchActive = isLegacyDevice && isRootAvailable && runCatching {
            kpmControlRepository.ensureBootPolicyDeployed(android.os.Process.myUid())
                .also { res ->
                    if (!res.ok) android.util.Log.w(
                        "KernelRepository",
                        "boot policy deploy failed: ${res.command} ${res.output}",
                    )
                }
            ksuCliRepository.isLegacyKernelPatchActive()
        }.getOrDefault(false)
        val legacyPatched = isLegacyDevice &&
            (kernelPatchImplementation != KernelPatchImplementation.NONE ||
                (isRootAvailable && (nativeVersion > 0 || legacyKernelPatchActive)))
        // Jailbreak / external escalation (5.x/6.x): the su redirect works but the
        // KernelSU ioctl identity probes stay silent, so keep the working root visible
        // instead of reporting "not installed".
        val externalRoot = !isLegacyDevice && isRootAvailable && !nativeIsManager
        val ksuVersion = when {
            nativeIsManager -> nativeVersion.takeIf { it >= 0 }
            legacyPatched -> nativeVersion.takeIf { it > 0 } ?: 0
            externalRoot -> nativeVersion.takeIf { it > 0 } ?: 0
            else -> null
        }
        val kernelUapi = if (nativeIsManager) Natives.kernelUAPIVersion else null
        val managerUapi = runCatching { Natives.managerUAPIVersion }.getOrDefault(1)
        val fullVersion = runCatching { Natives.getFullVersion() }.getOrDefault("Unknown")
        val nativeFullFeatured = runCatching { Natives.isFullFeatured() }.getOrDefault(false)
        val isFullFeatured = isRootAvailable && (nativeFullFeatured || legacyPatched || externalRoot)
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
            // 4.x has no native selinux_hide feature: use KernelPatch marker file only.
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
