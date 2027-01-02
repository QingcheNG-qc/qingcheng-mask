package com.qingcheng.mask.data.kpm

import android.app.Application
import com.qingcheng.mask.data.shell.KsuCliRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Result of one qc-kpmctl invocation: the exact command plus its combined output. */
data class KpmCommandResult(
    val ok: Boolean,
    val command: String,
    val output: String,
) {
    /** Treat exit-code failures and qc-kpmctl's `err:` / `err=` lines as failures. */
    val failed: Boolean
        get() {
            return !ok || output.lineSequence()
                .map { it.trim() }
                .any { it.isNotEmpty() && (it.startsWith("err:") || it.startsWith("err=")) }
        }
}

/** Package-name -> UID lookup result used by the set_uids / set_wl commands. */
data class KpmUidResolution(
    /** Comma-separated UIDs ready for qc-kpmctl. */
    val csv: String,
    /** Input tokens that could not be resolved to a UID. */
    val unresolved: List<String> = emptyList(),
    /** Distinct resolved UID count, used to warn about the 64-UID KPM limit. */
    val count: Int = 0,
)

/** Snapshot collected by [KpmControlRepository.diagnostics] for the self-check card. */
data class KpmDiagnostics(
    val status: String = "",
    val kernelRelease: String = "",
    /** match / mismatch / missing / unknown (compared against assets/patch/qcapd). */
    val qcapd: String = "",
    /** installed / missing (generated boot-policy module). */
    val bootPolicy: String = "",
    val policyConf: String = "",
    val sysctlPrev: String = "",
    val hideBl: String = "",
    /** Path of the resetprop binary used by hide_bl, or "missing". */
    val resetprop: String = "",
    val bootLog: String = "",
)

/**
 * Runtime control for KernelPatch modules (KPM) through the bundled qc-kpmctl helper.
 *
 * `libfqhd.so` is a static PIE executable shipped in jniLibs (arm64-v8a only);
 * the package manager extracts it into nativeLibraryDir, from where it is chmod'ed and
 * executed like any other binary. CLI surface, taken from the binary's own usage string:
 *
 *     qc-kpmctl <key> <hello|list|load|unload|ctl0|status|set_uids|set_all|set_wl> [args]
 *
 * `<key>` is the KernelPatch superkey used when the kernel was patched (the same value
 * LegacyPatchRepository feeds to `kptools -S`). The tool reports failures as plain
 * `err=...` lines: no_kp (no KernelPatch in this kernel), no_path, no_name,
 * unknown_cmd, ctl0_args.
 *
 * Everything runs on a root shell because the supercall interface is not reachable
 * from an unprivileged process.
 */
class KpmControlRepository(
    private val application: Application,
    private val ksuCliRepository: KsuCliRepository,
    private val legacyPatchRepository: com.qingcheng.mask.data.legacy.LegacyPatchRepository,
) {
    companion object {
        const val BINARY = "libfqhd.so"

        /** Keep in sync with KPM_TARGET_UID_LIMIT in LegacyPatchRepository. */
        const val MAX_UIDS = 64

        /** Keep in sync with QC_MAX_WL_UIDS in qc_hide.c. */
        const val MAX_WL_UIDS = 32
    }

    /** True when the extracted helper exists (arm64-only builds ship it). */
    fun binaryAvailable(): Boolean = binaryFile()?.isFile == true

    /**
     * One-shot deployment of the QingcheNG runtime on a freshly patched 4.x boot:
     * qcapd at /data/adb/apd (the kpimg's su redirect target), own_lifecycle marker,
     * superkey, qc-kpmctl, boot-policy module and resetprop. Idempotent: skipped when
     * /data/adb/qingcheng/superkey already exists. Runs automatically once the manager
     * first sees root, so granted apps survive KernelPatch config reloads and module
     * lifecycle works without FolkPatch's apd.
     */
    suspend fun ensureBootPolicyDeployed(managerUid: Int): KpmCommandResult =
        withContext(Dispatchers.IO) {
            val check = runRoot(
                "if [ -f /data/adb/qingcheng/superkey ] && [ -f /data/adb/qingcheng/qcapd ] && " +
                    "cmp -s /data/adb/apd /data/adb/qingcheng/qcapd; then echo deployed; else echo missing; fi",
                "boot-policy-check",
            )
            if (check.output.trim() == "deployed") {
                return@withContext KpmCommandResult(true, "boot-policy", "already deployed")
            }
            val key = legacyPatchRepository.superkey()
            val res = installBootPolicy(
                key = key,
                mode = "list",
                uids = managerUid.toString(),
                wl = managerUid.toString(),
            )
            // Verify the daemon really landed: a stale Text-file-busy or a wrong
            // /data/adb/apd (FolkPatch apd / resetprop) must surface as failure.
            val verify = runRoot(
                "cmp -s /data/adb/apd /data/adb/qingcheng/qcapd && echo ok || echo mismatch",
                "boot-policy-verify",
            )
            if (verify.output.trim() != "ok") {
                return@withContext KpmCommandResult(
                    false,
                    "boot-policy",
                    res.output + "\nerr=apd_verify_failed (see boot-policy-verify)",
                )
            }
            res
        }

    private fun binaryFile(): File? =
        runCatching { File(application.applicationInfo.nativeLibraryDir, BINARY) }.getOrNull()

    /** Run `qc-kpmctl <key> <args>` and return the exact command with its output. */
    suspend fun run(key: String, args: String): KpmCommandResult = withContext(Dispatchers.IO) {
        val binary = binaryFile()
        if (binary == null || !binary.isFile) {
            return@withContext KpmCommandResult(false, args, "err=no_binary ($BINARY missing)")
        }

        // Some package managers extract native libs without the execute bit.
        runCatching {
            ksuCliRepository.getRootShell().newJob()
                .add("chmod 0755 ${shellQuote(binary.absolutePath)}")
                .to(ArrayList<String>(), ArrayList<String>())
                .exec()
        }

        val command = "${shellQuote(binary.absolutePath)} ${shellQuote(key)} $args"
        val out = ArrayList<String>()
        val err = ArrayList<String>()
        val result = ksuCliRepository.getRootShell().newJob()
            .add(command)
            .to(out, err)
            .exec()
        val text = buildString {
            out.forEach { append(it).append('\n') }
            err.forEach { append(it).append('\n') }
        }.trimEnd()
        KpmCommandResult(result.isSuccess, command, text)
    }

    suspend fun hello(key: String): KpmCommandResult = run(key, "hello")

    suspend fun list(key: String): KpmCommandResult = run(key, "list")

    suspend fun status(key: String): KpmCommandResult = run(key, "status")

    suspend fun load(key: String, path: String): KpmCommandResult =
        run(key, "load ${shellQuote(path.trim())}")

    suspend fun unload(key: String, name: String): KpmCommandResult =
        run(key, "unload ${shellQuote(name.trim())}")

    suspend fun setUids(key: String, uids: String): KpmCommandResult =
        run(key, "set_uids ${shellQuote(uids.trim())}")

    /** Run a user-supplied argument string (subcommand list is validated by the UI). */
    suspend fun raw(key: String, args: String): KpmCommandResult = run(key, args.trim())

    /**
     * Resolve a mixed list of numeric UIDs and package names into a UID CSV.
     *
     * `pm list packages -U` runs as root, so Android 11+ package visibility rules do not
     * hide targets. Package names are kept in input order; duplicates collapse.
     */
    suspend fun resolveUids(input: String): KpmUidResolution = withContext(Dispatchers.IO) {
        val tokens = input.split(',', ' ', '\n', '\t')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return@withContext KpmUidResolution("")

        val uidByPackage = HashMap<String, Int>()
        runCatching {
            val out = ArrayList<String>()
            ksuCliRepository.getRootShell().newJob()
                .add("pm list packages -U")
                .to(out, ArrayList<String>())
                .exec()
            out.forEach { line ->
                val text = line.trim()
                if (!text.startsWith("package:")) return@forEach
                val uidIndex = text.indexOf(" uid:")
                if (uidIndex <= "package:".length) return@forEach
                val pkg = text.substring("package:".length, uidIndex)
                val uid = text.substring(uidIndex + " uid:".length)
                    .trim()
                    .substringBefore(' ')
                    .toIntOrNull() ?: return@forEach
                uidByPackage[pkg] = uid
            }
        }

        val ordered = LinkedHashSet<Int>()
        val unresolved = ArrayList<String>()
        for (token in tokens) {
            val uid = token.toIntOrNull()?.takeIf { it >= 0 } ?: uidByPackage[token]
            if (uid == null) {
                unresolved.add(token)
            } else {
                ordered.add(uid)
            }
        }
        KpmUidResolution(
            csv = ordered.joinToString(","),
            unresolved = unresolved,
            count = ordered.size,
        )
    }

    /**
     * Pass a raw control string to qc-hide's KPM_CTL0 handler (set_avc / set_uname / set_wl /
     * set_all / ...). qc-kpmctl's ctl0 syntax is `ctl0 <kpm-name> <ctl-args...>` (argc >= 5);
     * the control string is sent as one quoted argument and joined back by qc-kpmctl.
     */
    suspend fun ctl0(key: String, ctl: String): KpmCommandResult =
        run(key, "ctl0 qc-hide ${shellQuote(ctl)}")

    /**
     * Persist the hide policy and install a tiny root module whose post-fs-data.sh +
     * service.sh re-apply it. The KPM starts before the kernel init hand-off and otherwise
     * waits for a ctl call.
     *
     * policy.conf is written atomically (tmp + chmod 0600 + mv). Optional keys:
     * `avc=on|off` and `uname=<release>|<version>` are applied by the boot script after
     * the UID gate. The original dmesg_restrict / kptr_restrict values are recorded once
     * to sysctl.prev so the manager can restore them.
     */
    suspend fun installBootPolicy(
        key: String,
        mode: String,
        uids: String,
        wl: String,
        avc: String = "",
        uname: String = "",
    ): KpmCommandResult =
        withContext(Dispatchers.IO) {
            val binary = binaryFile()
            if (binary == null || !binary.isFile) {
                return@withContext KpmCommandResult(false, "boot-policy", "err=no_binary ($BINARY missing)")
            }
            val selfUid = application.applicationInfo.uid.toString()
            val wlParts = wl.split(',', ' ', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
            if (mode == "all" && selfUid !in wlParts) {
                if (wlParts.size >= MAX_WL_UIDS) wlParts.removeAt(wlParts.size - 1)
                wlParts.add(selfUid)
            }
            val policy = buildString {
                append("mode=$mode\nuids=${uids.trim()}\nwl=${wlParts.joinToString(",")}\n")
                if (avc == "on" || avc == "off") append("avc=$avc\n")
                if (uname.isNotBlank() && uname.contains('|')) append("uname=${uname.trim()}\n")
            }
            val service = asset("boot/service.sh")
            val postFsData = asset("boot/post-fs-data.sh")
            val moduleProp = asset("boot/module.prop")
            val hideBl = asset("boot/hidebl.sh")
            // qcapd is a prebuilt ELF daemon (assets/patch/qcapd); libresetprop.so is the
            // bundled resetprop PIE (jniLibs/arm64-v8a). qcapd must land at /data/adb/apd
            // so the FP-derived kpimg's default su redirect target exists; resetprop lands
            // at /data/adb/ap/bin/resetprop, which hidebl.sh's lookup already probes.
            val qcapdWork = runCatching {
                val f = File(application.cacheDir, "qcapd")
                application.assets.open("patch/qcapd").use { input -> f.outputStream().use { input.copyTo(it) } }
                f
            }.getOrNull()
            val resetpropSrc = File(application.applicationInfo.nativeLibraryDir, "libresetprop.so")
            if (qcapdWork == null || !resetpropSrc.isFile) {
                return@withContext KpmCommandResult(false, "boot-policy", "err=native_asset_missing (patch/qcapd / libresetprop.so)")
            }
            val script = buildString {
                append("mkdir -p /data/adb/qingcheng /data/adb/modules/qingcheng-kpm /data/adb/ap/bin\n")
                append("chmod 0700 /data/adb/qingcheng\n")
                append("cp -f ${shellQuote(binary.absolutePath)} /data/adb/qingcheng/qc-kpmctl\n")
                append("chmod 0755 /data/adb/qingcheng/qc-kpmctl\n")
                append("cp -f ${shellQuote(qcapdWork.absolutePath)} /data/adb/qingcheng/qcapd\n")
                append("chmod 0755 /data/adb/qingcheng/qcapd\n")
                // A running apd (FolkPatch) makes cp over /data/adb/apd fail with
                // Text-file-busy; stop it first, then install qcapd as the daemon.
                append("kill \$(pidof apd) 2>/dev/null; sleep 1\n")
                append("cp -f /data/adb/qingcheng/qcapd /data/adb/apd && chmod 0755 /data/adb/apd\n")
                // qcapd is now the apd at the kpimg's su redirect target. Own the
                // boot lifecycle so it runs module scripts itself instead of
                // delegating to /data/adb/apd (which would be itself).
                append(": > /data/adb/qingcheng/own_lifecycle\n")
                append("chmod 0600 /data/adb/qingcheng/own_lifecycle\n")
                // /data/adb/ap/bin/resetprop may be a symlink to the old apd; cp would
                // follow it and overwrite the daemon. Break the link before copying.
                append("rm -f /data/adb/ap/bin/resetprop\n")
                append("cp -f ${shellQuote(resetpropSrc.absolutePath)} /data/adb/ap/bin/resetprop\n")
                append("chmod 0755 /data/adb/ap/bin/resetprop\n")
                append("printf '%s' ${shellQuote(key)} > /data/adb/qingcheng/superkey\n")
                append("chmod 0600 /data/adb/qingcheng/superkey\n")
                // atomic policy write: tmp file -> fsync-ish sync -> rename
                append("printf '%s' ${shellQuote(policy)} > /data/adb/qingcheng/policy.conf.tmp\n")
                append("chmod 0600 /data/adb/qingcheng/policy.conf.tmp\n")
                append("mv -f /data/adb/qingcheng/policy.conf.tmp /data/adb/qingcheng/policy.conf\n")
                // remember the original sysctls once (restore button uses this file)
                append("[ -f /data/adb/qingcheng/sysctl.prev ] || { ")
                append("printf 'dmesg_restrict=%s\\nkptr_restrict=%s\\n' ")
                append("\"$(cat /proc/sys/kernel/dmesg_restrict 2>/dev/null)\" ")
                append("\"$(cat /proc/sys/kernel/kptr_restrict 2>/dev/null)\" ")
                append("> /data/adb/qingcheng/sysctl.prev; chmod 0600 /data/adb/qingcheng/sysctl.prev; }\n")
                append("cat > /data/adb/qingcheng/hidebl.sh <<'QC_HIDEBL_EOF'\n$hideBl\nQC_HIDEBL_EOF\n")
                append("chmod 0755 /data/adb/qingcheng/hidebl.sh\n")
                append("cat > /data/adb/modules/qingcheng-kpm/module.prop <<'QC_EOF'\n$moduleProp\nQC_EOF\n")
                append("cat > /data/adb/modules/qingcheng-kpm/service.sh <<'QC_EOF'\n$service\nQC_EOF\n")
                append("cat > /data/adb/modules/qingcheng-kpm/post-fs-data.sh <<'QC_EOF'\n$postFsData\nQC_EOF\n")
                append("chmod 0755 /data/adb/modules/qingcheng-kpm/service.sh /data/adb/modules/qingcheng-kpm/post-fs-data.sh\n")
            }
            runRoot(script, "boot-policy")
        }

    /** Remove the boot policy files and the generated module. */
    suspend fun removeBootPolicy(): KpmCommandResult = withContext(Dispatchers.IO) {
        // The shell logic lives in assets/boot/remove-policy.sh so the host test suite can
        // exercise it: if hide_bl is enabled it restores the original properties before
        // clearing the marker; qcapd / backup / hidebl.sh / hidebl.prev / sysctl.prev / boot.log
        // are kept (on 4.x patched boots the kernel redirects su to qcapd).
        val scriptFile = runCatching {
            val f = File(application.cacheDir, "remove-policy.sh")
            f.writeText(asset("boot/remove-policy.sh"))
            f
        }.getOrNull() ?: return@withContext KpmCommandResult(false, "boot-policy-remove", "err=asset_failed")
        runRoot("sh ${shellQuote(scriptFile.absolutePath)}\n", "boot-policy-remove")
    }

    /** Restore dmesg_restrict / kptr_restrict from sysctl.prev recorded at first policy apply. */
    suspend fun restoreSysctl(): KpmCommandResult = withContext(Dispatchers.IO) {
        val script = """
            P=/data/adb/qingcheng/sysctl.prev
            if [ ! -r "${'$'}P" ]; then echo 'err:no_sysctl_prev'; exit 0; fi
            while IFS='=' read -r k v; do
                case "${'$'}k" in
                    dmesg_restrict|kptr_restrict)
                        case "${'$'}v" in
                            ''|*[!0-9]*) echo "err:${'$'}k=bad_value"; continue ;;
                        esac
                        if echo "${'$'}v" > "/proc/sys/kernel/${'$'}k" 2>/dev/null; then
                            echo "ok ${'$'}k=${'$'}v"
                        else
                            echo "err:${'$'}k=write_failed"
                        fi
                        ;;
                esac
            done < "${'$'}P"
        """.trimIndent()
        runRoot(script, "restore-sysctl")
    }

    /**
     * Apply or restore the hide_bl property set. Requires a resetprop binary on the device
     * (KernelSU / APatch / Magisk); without one the helper reports `err=no_resetprop`.
     */
    suspend fun hideBl(enable: Boolean): KpmCommandResult = withContext(Dispatchers.IO) {
        val scriptFile = runCatching {
            val f = File(application.cacheDir, "hidebl.sh")
            f.writeText(asset("boot/hidebl.sh"))
            f
        }.getOrNull() ?: return@withContext KpmCommandResult(false, "hide-bl", "err=asset_failed")
        val action = if (enable) "apply" else "restore"
        runRoot(
            "mkdir -p /data/adb/qingcheng\n" +
                "cp -f ${shellQuote(scriptFile.absolutePath)} /data/adb/qingcheng/hidebl.sh\n" +
                "chmod 0755 /data/adb/qingcheng/hidebl.sh\n" +
                "sh /data/adb/qingcheng/hidebl.sh $action\n",
            "hide-bl-$action",
        )
    }

    /** Read the latest boot-policy log lines written by service.sh. */
    suspend fun readBootLog(): KpmCommandResult = withContext(Dispatchers.IO) {
        runRoot("tail -n 40 /data/adb/qingcheng/boot.log 2>/dev/null || echo '(no boot.log)'", "boot-log")
    }

    /**
     * One-shot diagnostics for the KPM screen: qc-hide status, kernel release, qcapd
     * presence/asset match, boot policy files, sysctl.prev, hide_bl marker and boot log.
     */
    suspend fun diagnostics(key: String): KpmDiagnostics = withContext(Dispatchers.IO) {
        val binary = binaryFile()
        val check = runCatching {
            val f = File(application.cacheDir, "qcapd.check")
            application.assets.open("patch/qcapd").use { input -> f.outputStream().use { input.copyTo(it) } }
            f
        }.getOrNull()
        val statusCmd = if (binary != null && binary.isFile) {
            "${shellQuote(binary.absolutePath)} ${shellQuote(key)} status 2>&1"
        } else "echo 'err=no_binary'"
        val qcapdCheck = if (check != null) {
            // FP-derived kpimg redirects su to /data/adb/apd; qcapd must live there.
            "if [ ! -e /data/adb/apd ]; then echo missing; " +
                "elif cmp -s ${shellQuote(check.absolutePath)} /data/adb/apd 2>/dev/null; then echo match; " +
                "else echo mismatch; fi"
        } else "echo unknown"
        val script = buildString {
            append("echo '@@status'; $statusCmd\n")
            append("echo '@@uname'; uname -r 2>/dev/null || echo unknown\n")
            append("echo '@@qcapd'; $qcapdCheck\n")
            append("echo '@@module'; if [ -f /data/adb/modules/qingcheng-kpm/service.sh ]; then echo installed; else echo missing; fi\n")
            append("echo '@@policy'; cat /data/adb/qingcheng/policy.conf 2>/dev/null || echo missing\n")
            append("echo '@@sysctlprev'; cat /data/adb/qingcheng/sysctl.prev 2>/dev/null || echo none\n")
            append("echo '@@hidebl'; if [ -f /data/adb/qingcheng/hide_bl.enabled ]; then echo enabled; else echo disabled; fi\n")
            append("echo '@@resetprop'; RP=''; for c in /data/adb/ksu/bin/resetprop /data/adb/ap/bin/resetprop /data/adb/magisk/resetprop /system/bin/resetprop /vendor/bin/resetprop; do [ -x \"\$c\" ] && RP=\"\$c\" && break; done; [ -n \"\$RP\" ] || RP=\$(command -v resetprop 2>/dev/null); echo \"\${RP:-missing}\"\n")
            append("echo '@@bootlog'; tail -n 20 /data/adb/qingcheng/boot.log 2>/dev/null || echo none\n")
        }
        val out = ArrayList<String>()
        val err = ArrayList<String>()
        runCatching {
            ksuCliRepository.getRootShell().newJob().add(script).to(out, err).exec()
        }
        val text = (out + err).joinToString("\n")
        val sections = HashMap<String, String>()
        var current = ""
        val sb = StringBuilder()
        text.lineSequence().forEach { line ->
            if (line.startsWith("@@")) {
                if (current.isNotEmpty()) sections[current] = sb.toString().trim()
                current = line.removePrefix("@@").trim()
                sb.setLength(0)
            } else {
                sb.append(line).append('\n')
            }
        }
        if (current.isNotEmpty()) sections[current] = sb.toString().trim()
        KpmDiagnostics(
            status = sections["status"].orEmpty(),
            kernelRelease = sections["uname"].orEmpty().lineSequence().firstOrNull().orEmpty(),
            qcapd = sections["qcapd"].orEmpty().lineSequence().firstOrNull().orEmpty(),
            bootPolicy = sections["module"].orEmpty().lineSequence().firstOrNull().orEmpty(),
            policyConf = sections["policy"].orEmpty(),
            sysctlPrev = sections["sysctlprev"].orEmpty(),
            hideBl = sections["hidebl"].orEmpty().lineSequence().firstOrNull().orEmpty(),
            resetprop = sections["resetprop"].orEmpty().lineSequence().firstOrNull().orEmpty(),
            bootLog = sections["bootlog"].orEmpty(),
        )
    }


    private suspend fun runRoot(script: String, label: String): KpmCommandResult {
        val out = ArrayList<String>()
        val err = ArrayList<String>()
        val result = ksuCliRepository.getRootShell().newJob()
            .add(script)
            .to(out, err)
            .exec()
        val text = buildString {
            out.forEach { append(it).append('\n') }
            err.forEach { append(it).append('\n') }
        }.trimEnd()
        return KpmCommandResult(
            result.isSuccess,
            label,
            text.ifEmpty { if (result.isSuccess) "ok" else "err=failed" },
        )
    }

    private fun asset(name: String): String =
        application.assets.open(name).bufferedReader().use { it.readText() }
    private fun shellQuote(value: String): String =
        "'" + value.replace("'", "'\\''") + "'"
}
