package com.qingcheng.mask.data.legacy

import com.qingcheng.mask.data.shell.KsuCliRepository
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ShellUtils

/**
 * 4.x su bridge for KernelPatch/FolkPatch kernels.
 *
 * On 3.x/4.x the kernel is patched with kpimg. Grants go through the
 * KernelPatch supercall (libqcsutest.so) so su no longer depends on apd;
 * apd's package_config is kept in sync for the UI and legacy modules.
 * KernelSU's own allowlist ioctl is not answered by that kernel.
 */
class LegacySuRepository(
    private val ksuCliRepository: KsuCliRepository,
    private val legacyPatchRepository: LegacyPatchRepository,
) {
    companion object {
        const val CONFIG = "/data/adb/ap/package_config"
        private const val BACKUP_DIR = "/data/adb/qingcheng"
        private const val BACKUP = "$BACKUP_DIR/package_config.bak"
        private const val MARKER = "legacy-su:"
    }

    @Volatile
    private var active: Boolean? = null

    fun isActive(): Boolean {
        active?.let { return it }
        if (!LegacyKernelCompat.isLegacyDevice()) {
            active = false
            return false
        }
        val shell = ksuCliRepository.getRootShell()
        if (!shell.isRoot) {
            return false
        }
        active = true
        return true
    }

    /** uid -> allow flag parsed from apd's package_config. */
    fun readAllowedUids(): Map<Int, Boolean> {
        val shell = ksuCliRepository.getRootShell()
        if (!shell.isRoot) return emptyMap()
        val text = ShellUtils.fastCmd(shell, "cat $CONFIG 2>/dev/null")
        val result = linkedMapOf<Int, Boolean>()
        text.lineSequence().forEach { line ->
            val parts = line.trim().split(',')
            if (parts.size != 6) return@forEach
            val uid = parts[3].trim().toIntOrNull() ?: return@forEach
            val allow = parts[2].trim() == "1"
            result[uid] = (result[uid] ?: false) || allow
        }
        return result
    }

    fun isAllowed(uid: Int): Boolean = readAllowedUids()[uid] == true

    /**
     * Grants through the KernelPatch supercall first, then syncs /data/adb/ap/package_config.
     * The package_config row is what survives KernelPatch config reloads (reload-cfg rebuilds
     * the kernel-side allowlist from that file), so both steps must succeed; a grant that
     * only lives in kernel kstorage is silently dropped on the next reload and the app
     * loses root.
     */
    fun setAllowed(packageName: String, uid: Int, allowed: Boolean): Boolean {
        if (uid <= 0) return false
        val shell = ksuCliRepository.getRootShell()
        if (!shell.isRoot) return false
        val managerUid = android.os.Process.myUid()
        if (uid == managerUid && !allowed) return false
        val configSynced = apdSetAllowed(shell, packageName, uid, allowed)
        kernelGrant(shell, uid, allowed)
        if (allowed && !verifyGrant(shell, uid)) return false
        return configSynced
    }

    /** Confirms the kernel-side profile exists after grant (guards against reload drops). */
    private fun verifyGrant(shell: Shell, uid: Int): Boolean {
        val helper = runCatching { ksuCliRepository.getQcsutestPath() }.getOrNull() ?: return false
        val key = legacyPatchRepository.superkey()
        val out = ShellUtils.fastCmd(shell, "${shellQuote(helper)} ${shellQuote(key)} profile $uid").trim()
        return out.contains("uid=$uid")
    }

    /**
     * SUPER_CALL_SU_GRANT_UID / REVOKE_UID via the bundled helper. The allowlist
     * lives in the kernel (kstorage), so su works without apd.
     */
    private fun kernelGrant(shell: Shell, uid: Int, allowed: Boolean): Boolean {
        val helper = runCatching { ksuCliRepository.getQcsutestPath() }.getOrNull() ?: return false
        val key = legacyPatchRepository.superkey()
        val action = if (allowed) "grant $uid u:r:magisk:s0" else "revoke $uid"
        val out = ShellUtils.fastCmd(shell, "${shellQuote(helper)} ${shellQuote(key)} $action").trim()
        return out.contains(if (allowed) "grant_ret=0" else "revoke_ret=0")
    }

    /**
     * Rewrites the apd entry for [packageName]/[uid]. A backup is kept in
     * /data/adb/qingcheng before writing, and the new file is validated first.
     */
    private fun apdSetAllowed(shell: Shell, packageName: String, uid: Int, allowed: Boolean): Boolean {
        val pkg = shellQuote(packageName)
        val allow = if (allowed) 1 else 0
        val script = """
            CFG=$CONFIG
            test -r "${'$'}CFG" || { echo ${MARKER}err=no_config; exit 3; }
            mkdir -p $BACKUP_DIR || { echo ${MARKER}err=no_dir; exit 4; }
            cp -f "${'$'}CFG" $BACKUP || { echo ${MARKER}err=no_backup; exit 5; }
            PKG=$pkg; TARGET=$uid; ALLOW=$allow
            TMP=$BACKUP_DIR/package_config.new
            awk -F, -v OFS=, -v pkg="${'$'}PKG" -v uid="${'$'}TARGET" -v allow="${'$'}ALLOW" '
                { if (${'$'}1 == pkg || ${'$'}4 == uid) { if (allow == 1) { ${'$'}2 = 0; ${'$'}3 = 1; ${'$'}4 = uid; if (${'$'}6 == "") ${'$'}6 = "u:r:magisk:s0" } else { ${'$'}2 = 1; ${'$'}3 = 0 } } print }
            ' "${'$'}CFG" > "${'$'}TMP" || { echo ${MARKER}err=awk; rm -f "${'$'}TMP"; exit 6; }
            if ! grep -q "^${'$'}{PKG}," "${'$'}TMP" && [ "${'$'}ALLOW" = "1" ]; then
                echo "${'$'}PKG,0,1,${'$'}TARGET,0,u:r:magisk:s0" >> "${'$'}TMP"
            fi
            if ! awk -F, 'NF != 0 && NF != 6 { exit 1 } NF == 6 && $4 != "uid" && $4 !~ /^[0-9]+$/ { exit 1 }' "${'$'}TMP"; then
                echo ${MARKER}err=invalid; rm -f "${'$'}TMP"; exit 7
            fi
            cat "${'$'}TMP" > "${'$'}CFG" || { echo ${MARKER}err=write; rm -f "${'$'}TMP"; exit 8; }
            rm -f "${'$'}TMP"
            echo "${MARKER}ok allow=${'$'}ALLOW uid=${'$'}TARGET"
        """.trimIndent()
        val output = ShellUtils.fastCmd(shell, script).trim()
        return output.contains("${MARKER}ok")
    }

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
