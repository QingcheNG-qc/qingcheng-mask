package com.resukisu.resukisu.data.kpm

import android.app.Application
import com.resukisu.resukisu.data.shell.KsuCliRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Result of one qc-kpmctl invocation: the exact command plus its combined output. */
data class KpmCommandResult(
    val ok: Boolean,
    val command: String,
    val output: String,
)

/** Package-name -> UID lookup result used by the set_uids command. */
data class KpmUidResolution(
    /** Comma-separated UIDs ready for qc-kpmctl. */
    val csv: String,
    /** Input tokens that could not be resolved to a UID. */
    val unresolved: List<String> = emptyList(),
    /** Distinct resolved UID count, used to warn about the 8-UID KPM limit. */
    val count: Int = 0,
)

/**
 * Runtime control for KernelPatch modules (KPM) through the bundled qc-kpmctl helper.
 *
 * `libqckpmctl.so` is a static PIE executable shipped in jniLibs (arm64-v8a only);
 * the package manager extracts it into nativeLibraryDir, from where it is chmod'ed and
 * executed like any other binary. CLI surface, taken from the binary's own usage string:
 *
 *     qc-kpmctl <key> <hello|list|load|unload|ctl0|status|set_uids> [args]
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
) {
    companion object {
        const val BINARY = "libqckpmctl.so"

        /** Keep in sync with KPM_TARGET_UID_LIMIT in LegacyPatchRepository. */
        const val MAX_UIDS = 8
    }

    /** True when the extracted helper exists (arm64-only builds ship it). */
    fun binaryAvailable(): Boolean = binaryFile()?.isFile == true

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

    private fun shellQuote(value: String): String =
        "'" + value.replace("'", "'\\''") + "'"
}
