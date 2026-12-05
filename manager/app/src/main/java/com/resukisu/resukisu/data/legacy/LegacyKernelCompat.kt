package com.resukisu.resukisu.data.legacy

import com.resukisu.resukisu.KernelVersion
import com.resukisu.resukisu.data.shell.KsuCliRepository
import com.resukisu.resukisu.getKernelVersion
import com.topjohnwu.superuser.ShellUtils

/**
 * Compatibility switch shared by the 4.x patch route and the SELinux hide switch.
 *
 * 3.x/4.x devices cannot use the modern GKI boot-patch path, and their SELinux hide
 * feature is represented by the KernelPatch marker below instead of a ksud feature.
 * 5.x/6.x devices keep the original ReSukiSU implementation untouched.
 */
object LegacyKernelCompat {
    const val SELINUX_HIDE_MARKER = "/data/adb/ap/selinux_hide"

    fun isLegacy(kernel: KernelVersion): Boolean =
        kernel.major >= 3 && kernel.major <= 4

    fun isLegacyDevice(): Boolean = isLegacy(getKernelVersion())

    fun isSelinuxHideEnabled(ksuCliRepository: KsuCliRepository): Boolean {
        val shell = ksuCliRepository.getRootShell()
        val value = ShellUtils.fastCmd(
            shell,
            "test -f $SELINUX_HIDE_MARKER && echo 1 || echo 0"
        ).trim()
        return value == "1"
    }

    fun setSelinuxHideEnabled(
        ksuCliRepository: KsuCliRepository,
        enabled: Boolean,
    ): Boolean {
        val shell = ksuCliRepository.getRootShell()
        val command = if (enabled) {
            "mkdir -p /data/adb/ap && touch $SELINUX_HIDE_MARKER && " +
                "test -f $SELINUX_HIDE_MARKER"
        } else {
            "rm -f $SELINUX_HIDE_MARKER && ! test -f $SELINUX_HIDE_MARKER"
        }
        return ShellUtils.fastCmdResult(shell, command)
    }
}
