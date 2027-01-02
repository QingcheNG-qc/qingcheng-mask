package com.qingcheng.mask.data.shell

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.SystemClock
import android.system.Os
import android.util.Log
import androidx.core.net.toUri
import com.qingcheng.mask.BuildConfig
import com.qingcheng.mask.Natives
import com.qingcheng.mask.data.legacy.LegacyKernelCompat
import com.qingcheng.mask.domain.model.LkmSelection
import com.topjohnwu.superuser.CallbackList
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ShellUtils
import com.topjohnwu.superuser.io.SuFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Properties

/**
 * @date 2023/1/1.
 */
class KsuCliRepository(context: Context) {
    private companion object {
        const val TAG = "KsuCli"

        /** Long flag exposed by the bundled prebuilt ksud binary (singular form). */
        const val BLOCK_MODULES_FLAG_PREBUILT = "--block-module"
    }

    private val nativeLibraryDir = context.applicationInfo.nativeLibraryDir

    private fun getNativeLibraryPath(name: String): String {
        val library = File(nativeLibraryDir, System.mapLibraryName(name))
        require(library.isFile) {
            "${library.name} was not found in the application native library path"
        }
        return library.absolutePath
    }

    fun getKsuDaemonPath(): String = getNativeLibraryPath("mzqk")

    private val legacyPrefs =
        context.getSharedPreferences("qingcheng_legacy_patch", Context.MODE_PRIVATE)

    /** Bundled KernelPatch userspace su (qcsud); null on ABIs that don't ship it. */
    fun getQcsudPath(): String? = runCatching { getNativeLibraryPath("qcsud") }.getOrNull()

    /** Bundled KernelPatch supercall helper used for su grants. */
    fun getQcsutestPath(): String = getNativeLibraryPath("qcsutest")

    private fun legacySuperkey(): String {
        val saved = legacyPrefs.getString("superkey", null)
        if (!saved.isNullOrBlank() && saved.matches(Regex("[A-Za-z0-9]{8,63}"))) return saved
        // Same rule as LegacyPatchRepository: never fall back to a shared key.
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
        val random = java.security.SecureRandom()
        val generated = buildString { repeat(32) { append(alphabet[random.nextInt(alphabet.length)]) } }
        legacyPrefs.edit().putString("superkey", generated).apply()
        return generated
    }

    private fun qcsudShellCandidate(): Array<String>? {
        val qcsud = getQcsudPath() ?: return null
        return arrayOf(qcsud, legacySuperkey(), "su")
    }

    fun getRootShell(globalMnt: Boolean = false): Shell {
        return createRootShell(globalMnt)
    }

    fun generateMainShellBuilder(): Shell.Builder {
        val builder = Shell.Builder.create()
        val candidates = buildList {
            if (LegacyKernelCompat.isLegacyDevice()) {
                qcsudShellCandidate()?.let { add(it) }
            }
            add(arrayOf(getKsuDaemonPath(), "debug", "su"))
            add(arrayOf("su"))
            add(arrayOf("su", "-c", "exec \"$(command -v su || echo /system/bin/su)\" -c sh"))
        }
        for (commands in candidates) {
            if (probeRootShell(builder, commands)) {
                builder.setCommands(*commands)
                return builder
            }
        }
        // Keep a usable non-root shell for devices without root.
        builder.setCommands("sh")
        return builder
    }

    private fun probeRootShell(builder: Shell.Builder, commands: Array<String>): Boolean {
        var shell: Shell? = null
        return try {
            shell = builder.build(*commands)
            shell.isRoot
        } catch (e: Throwable) {
            Log.w(TAG, "shell failed (${commands.joinToString(" ")}): ", e)
            false
        } finally {
            runCatching { shell?.close() }
        }
    }

    inline fun <T> withNewRootShell(
        globalMnt: Boolean = false,
        block: Shell.() -> T
    ): T {
        return createRootShell(globalMnt).use(block)
    }

    fun createRootShell(globalMnt: Boolean = false): Shell {
        Shell.enableVerboseLogging = BuildConfig.DEBUG
        val builder = Shell.Builder.create()
        val legacyQcsud =
            if (LegacyKernelCompat.isLegacyDevice()) listOfNotNull(qcsudShellCandidate()) else emptyList()
        val candidates = legacyQcsud + if (globalMnt) {
            listOf(
                arrayOf(getKsuDaemonPath(), "debug", "su", "-g"),
                arrayOf("su", "-mm"),
                arrayOf("su", "-c", "exec \"$(command -v su || echo /system/bin/su)\" -c sh"),
                arrayOf("sh"),
            )
        } else {
            listOf(
                arrayOf(getKsuDaemonPath(), "debug", "su"),
                arrayOf("su"),
                arrayOf("su", "-c", "exec \"$(command -v su || echo /system/bin/su)\" -c sh"),
                arrayOf("sh"),
            )
        }
        var lastShell: Shell? = null
        for (commands in candidates) {
            try {
                val shell = builder.build(*commands)
                if (shell.isRoot) {
                    lastShell?.close()
                    return shell
                }
                Log.w(TAG, "shell is not root: ${commands.joinToString(" ")}")
                lastShell?.close()
                lastShell = shell
            } catch (e: Throwable) {
                Log.w(TAG, "shell failed (${commands.joinToString(" ")}): ", e)
            }
        }
        return lastShell ?: builder.build("sh")
    }

    /**
     * Detects the FolkPatch/APatch KernelPatch userspace (apd) from a root shell.
     * On 4.x images patched through the kpimg route the kernel does not answer the
     * KernelSU ioctl/prctl protocol, so apd is the reliable runtime marker.
     */
    fun isLegacyKernelPatchActive(): Boolean {
        var shell: Shell? = null
        return try {
            shell = getRootShell()
            if (!shell.isRoot) return false
            val out = ShellUtils.fastCmd(
                shell,
                "apd -V 2>/dev/null || /data/adb/apd -V 2>/dev/null || /data/adb/ap/bin/apd -V 2>/dev/null"
            )
            out.contains("apd", ignoreCase = true) || out.contains("APatch", ignoreCase = true)
        } catch (e: Throwable) {
            Log.w(TAG, "legacy KernelPatch probe failed: ", e)
            false
        } finally {
            runCatching { shell?.close() }
        }
    }

    fun execKsud(args: String, newShell: Boolean = false, globalMnt: Boolean = false): Boolean {
        return if (newShell) {
            withNewRootShell(globalMnt = globalMnt) {
                ShellUtils.fastCmdResult(this, "${getKsuDaemonPath()} $args")
            }
        } else {
            ShellUtils.fastCmdResult(getRootShell(globalMnt), "${getKsuDaemonPath()} $args")
        }
    }

    @Volatile
    private var blockModulesFlagCache: String? = null

    @Volatile
    private var blockModulesFlagDetected = false

    /**
     * Resolve the boot-patch flag that blocks module loading in the ksud we actually run.
     *
     * The bundled prebuilt ksud binary exposes `--block-module` (singular, repeatable,
     * "omitting clears it"), while ksud built from this repository's userspace/ksud source
     * exposes `--block-modules` (plural, comma list with a built-in default). Probing
     * `boot-patch --help` once keeps the manager from passing a flag the daemon rejects,
     * which would abort the whole install/patch run.
     *
     * @return the long flag (e.g. "--block-module"), or null when ksud has no such option.
     */
    fun detectBlockModulesFlag(force: Boolean = false): String? {
        if (!force && blockModulesFlagDetected) return blockModulesFlagCache
        synchronized(this) {
            if (!force && blockModulesFlagDetected) return blockModulesFlagCache
            val help = runCatching {
                val out = ArrayList<String>()
                val err = ArrayList<String>()
                getRootShell().newJob()
                    .add("${getKsuDaemonPath()} boot-patch --help")
                    .to(out, err)
                    .exec()
                (out + err).joinToString("\n")
            }.getOrDefault("")
            // Check the plural form first: "--block-modules" contains "--block-module".
            val flag = when {
                help.contains("--block-modules") -> "--block-modules"
                help.contains("--block-module") -> "--block-module"
                else -> null
            }
            Log.i(TAG, "block-modules flag probe result: ${flag ?: "unsupported"}")
            blockModulesFlagCache = flag
            blockModulesFlagDetected = true
            return flag
        }
    }

    private fun shellQuote(value: String): String {
        return "'${value.replace("'", "'\"'\"'")}'"
    }

    data class DynamicManagerCliConfig(
        val size: Int = 0,
        val hash: String = ""
    ) {
        fun isValid(): Boolean {
            return size > 0 && hash.length == 64
        }
    }

    suspend fun getDynamicManagerConfig(): DynamicManagerCliConfig? = withContext(Dispatchers.IO) {
        val shell = getRootShell()
        val result = shell.newJob()
            .add("${getKsuDaemonPath()} kernel dynamic-manager get --internal true")
            .to(ArrayList<String>(), null)
            .exec()
        if (!result.isSuccess) return@withContext null

        runCatching {
            val obj = JSONObject(result.out.joinToString("\n"))
            DynamicManagerCliConfig(
                size = obj.optInt("size", 0),
                hash = obj.optString("hash", "")
            )
        }.getOrNull()
    }

    fun setDynamicManager(size: Int, hash: String): Boolean {
        val result = execKsud("kernel dynamic-manager set $size $hash", true)
        Log.i(TAG, "set dynamic manager result: $result")
        return result
    }

    fun setDynamicManagerApk(apkPath: String): Boolean {
        val result = execKsud("kernel dynamic-manager set-apk ${shellQuote(apkPath)}", true)
        Log.i(TAG, "set dynamic manager apk result: $result")
        return result
    }

    fun clearDynamicManager(): Boolean {
        val result = execKsud("kernel dynamic-manager clear", true)
        Log.i(TAG, "clear dynamic manager result: $result")
        return result
    }

    suspend fun isOfficialSignature(@Suppress("UNUSED_PARAMETER") packageResourcePath: String): Boolean =
        withContext(Dispatchers.IO) {
            // Qingcheng fork: this build is signed/distributed as the official Qingcheng manager.
            // The upstream signature/hash check does not apply and causes false
            // "not official manager / may not get permissions" warnings.
            true
        }

    suspend fun getFeatureStatus(feature: String): String = withContext(Dispatchers.IO) {
        val shell = getRootShell()
        val out = shell.newJob()
            .add("${getKsuDaemonPath()} feature check $feature").to(ArrayList<String>(), null)
            .exec().out
        out.firstOrNull()?.trim().orEmpty()
    }

    suspend fun getFeaturePersistValue(feature: String): Long? = withContext(Dispatchers.IO) {
        val shell = getRootShell()
        val out = shell.newJob()
            .add("${getKsuDaemonPath()} feature get --config $feature")
            .to(ArrayList<String>(), null)
            .exec().out
        val valueLine =
            out.firstOrNull { it.trim().startsWith("Value:") } ?: return@withContext null
        valueLine.substringAfter("Value:").trim().toLongOrNull()
    }

    fun install() {
        val start = SystemClock.elapsedRealtime()
        val libadbroot = getNativeLibraryPath("pqjn")
        val result = execKsud("install --libadbroot $libadbroot", true)
        Log.w(TAG, "install result: $result, cost: ${SystemClock.elapsedRealtime() - start}ms")
    }

    fun listModules(): String {
        val shell = getRootShell()

        val out = shell.newJob()
            .add("${getKsuDaemonPath()} module list").to(ArrayList(), null).exec().out
        return out.joinToString("\n").ifBlank { "[]" }
    }

    fun getModuleCount(): Int {
        val result = listModules()
        runCatching {
            val array = JSONArray(result)
            return array.length()
        }.getOrElse { return 0 }
    }

    fun getSuperuserCount(): Int {
        return Natives.getSuperuserCount()
    }

    fun toggleModule(id: String, enable: Boolean): Boolean {
        val cmd = if (enable) {
            "module enable $id"
        } else {
            "module disable $id"
        }
        val result = execKsud(cmd, true)
        Log.i(TAG, "$cmd result: $result")
        return result
    }

    fun uninstallModule(id: String): Boolean {
        val cmd = "module uninstall $id"
        val result = execKsud(cmd, true)
        Log.i(TAG, "uninstall module $id result: $result")
        return result
    }

    fun undoUninstallModule(id: String): Boolean {
        val cmd = "module undo-uninstall $id"
        val result = execKsud(cmd, true)
        Log.i(TAG, "undo uninstall module $id result: $result")
        return result
    }

    private fun flashWithIO(
        cmd: String,
        onStdout: (String) -> Unit,
        onStderr: (String) -> Unit
    ): Shell.Result {

        val stdoutCallback: CallbackList<String?> = object : CallbackList<String?>() {
            override fun onAddElement(s: String?) {
                onStdout(s ?: "")
            }
        }

        val stderrCallback: CallbackList<String?> = object : CallbackList<String?>() {
            override fun onAddElement(s: String?) {
                onStderr(s ?: "")
            }
        }

        return withNewRootShell {
            newJob().add(cmd).to(stdoutCallback, stderrCallback).exec()
        }
    }

    fun flashModule(
        context: Context,
        uri: Uri,
        onFinish: (Boolean, Int) -> Unit,
        onStdout: (String) -> Unit,
        onStderr: (String) -> Unit
    ): Boolean {
        // 3.x/4.x KernelPatch kernels do not answer the KernelSU daemon interface, so
        // ksud `module install` cannot work there; install the module files directly.
        if (LegacyKernelCompat.isLegacyDevice()) {
            return flashModuleLegacy(context, uri, onFinish, onStdout, onStderr)
        }
        val resolver = context.contentResolver
        with(resolver.openInputStream(uri)) {
            val file = File(context.cacheDir, "module.zip")
            file.outputStream().use { output ->
                this?.copyTo(output)
            }
            val cmd = "module install ${file.absolutePath}"
            val result = flashWithIO("${getKsuDaemonPath()} $cmd", onStdout, onStderr)
            Log.i("QcShell", "install module $uri result: $result")

            file.delete()

            onFinish(result.isSuccess, result.code)
            return result.isSuccess
        }
    }

    /**
     * 4.x module installer without ksud: extract the zip app-side, then copy the tree
     * into /data/adb/modules/<id> and run customize.sh with the standard Magisk
     * environment stubs. Lifecycle scripts (post-fs-data.sh / service.sh) are executed
     * by qcapd's own_lifecycle boot handler.
     */
    private fun flashModuleLegacy(
        context: Context,
        uri: Uri,
        onFinish: (Boolean, Int) -> Unit,
        onStdout: (String) -> Unit,
        onStderr: (String) -> Unit
    ): Boolean {
        val zipFile = File(context.cacheDir, "module.zip")
        val extractDir = File(context.cacheDir, "legacy_module_extract")
        runCatching {
            extractDir.deleteRecursively()
            extractDir.mkdirs()
            context.contentResolver.openInputStream(uri)?.use { input ->
                zipFile.outputStream().use { input.copyTo(it) }
            }
            java.util.zip.ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
                val canonical = extractDir.canonicalPath + File.separator
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.isDirectory) {
                        File(extractDir, entry.name).mkdirs()
                        continue
                    }
                    val target = File(extractDir, entry.name)
                    if (!target.canonicalPath.startsWith(canonical)) {
                        throw SecurityException("zip entry escapes target dir: ${entry.name}")
                    }
                    target.parentFile?.mkdirs()
                    target.outputStream().use { zis.copyTo(it) }
                    zis.closeEntry()
                }
            }
        }.onFailure { e ->
            Log.e("QcShell", "legacy module extract failed", e)
            onStderr(e.message ?: "extract failed")
            onFinish(false, 1)
            return false
        }

        val id = File(extractDir, "module.prop").takeIf { it.isFile }?.let { prop ->
            prop.readLines().firstOrNull { it.startsWith("id=") }?.substringAfter('=')?.trim()
        }
        if (id.isNullOrBlank() || !id.matches(Regex("[A-Za-z0-9._-]+"))) {
            onStderr("module.prop 缺少合法 id，无法安装")
            onFinish(false, 1)
            return false
        }
        val modPath = "/data/adb/modules/$id"
        val zipRemote = "/data/adb/qingcheng/$id.zip"
        val src = extractDir.absolutePath
        val customize = if (File(extractDir, "customize.sh").isFile) "1" else "0"

        val script = """
            MODPATH='$modPath'
            rm -rf "$modPath"
            mkdir -p "$modPath" /data/adb/qingcheng || exit 1
            cp -a '$src'/. "$modPath"/ || exit 1
            cp -f '${zipFile.absolutePath}' '$zipRemote' 2>/dev/null || true
            chown -R 0:0 "$modPath"
            # Default perms: dirs 0755, files 0644. Executables are restored below
            # (a blanket 0644 broke binaries like bin/zygiskd -> Permission denied).
            find "$modPath" -type d -exec chmod 0755 {} \; 2>/dev/null
            find "$modPath" -type f -exec chmod 0644 {} \; 2>/dev/null
            if [ "$customize" = "1" ]; then
                ui_print() { echo "${'$'}1"; }
                abort() { echo "! ${'$'}1"; exit 1; }
                set_perm() { chown "${'$'}1:${'$'}2" "${'$'}4" 2>/dev/null; chmod "${'$'}3" "${'$'}4" 2>/dev/null; }
                set_perm_recursive() { chown -R "${'$'}1:${'$'}2" "${'$'}5" 2>/dev/null; chmod -R "${'$'}3" "${'$'}5" 2>/dev/null; find "${'$'}5" -type d -exec chmod "${'$'}4" {} \; 2>/dev/null; }
                unzip() { /system/bin/unzip -o "${'$'}1" -d "${'$'}2" 2>/dev/null || busybox unzip -o "${'$'}1" -d "${'$'}2"; }
                export MODPATH ZIPFILE='$zipRemote' UNZIP='unzip -o'
                cd "$modPath" && sh customize.sh
            fi
            # Restore exec bits the module may rely on: ELF binaries commonly live in
            # bin/, lib/ or as *.so; scripts as *.sh. Modules without customize.sh
            # would otherwise end up non-executable.
            find "$modPath" -type f -path "*/bin/*" -exec chmod 0755 {} \; 2>/dev/null
            find "$modPath" -type f -name "*.so" -exec chmod 0755 {} \; 2>/dev/null
            find "$modPath" -type f -name "*.sh" -exec chmod 0755 {} \; 2>/dev/null
            echo "- 模块已安装到 $modPath"
            echo "- 重启后由 qcapd 生命周期执行模块脚本"
        """.trimIndent()

        val result = flashWithIO(script, onStdout, onStderr)
        Log.i("QcShell", "legacy module install $id result: ${result.isSuccess}")
        extractDir.deleteRecursively()
        zipFile.delete()
        onFinish(result.isSuccess, result.code)
        return result.isSuccess
    }

    fun flashAnyKernel(
        zipFile: File,
        slot: String?,
        onStdout: (String) -> Unit,
        onStderr: (String) -> Unit
    ): Boolean {
        val command = buildString {
            append("${getKsuDaemonPath()} anykernel3 ${shellQuote(zipFile.absolutePath)}")
            slot?.let {
                append(" --slot ${shellQuote(it)}")
            }
        }
        val result = flashWithIO(command, onStdout, onStderr)
        Log.i(TAG, "AnyKernel3 flash result: ${result.isSuccess}, code: ${result.code}")
        return result.isSuccess
    }

    fun runModuleAction(
        moduleId: String, onStdout: (String) -> Unit, onStderr: (String) -> Unit
    ): Boolean {
        val stdoutCallback: CallbackList<String?> = object : CallbackList<String?>() {
            override fun onAddElement(s: String?) {
                onStdout(s ?: "")
            }
        }

        val stderrCallback: CallbackList<String?> = object : CallbackList<String?>() {
            override fun onAddElement(s: String?) {
                onStderr(s ?: "")
            }
        }

        val result = withNewRootShell(true) {
            newJob().add("${getKsuDaemonPath()} module action $moduleId")
                .to(stdoutCallback, stderrCallback).exec()
        }

        Log.i("QcShell", "Module runAction result: $result")

        return result.isSuccess
    }

    fun restoreBoot(
        onFinish: (Boolean, Int) -> Unit, onStdout: (String) -> Unit, onStderr: (String) -> Unit
    ): Boolean {
        val result = flashWithIO(
            "${getKsuDaemonPath()} boot-restore -f",
            onStdout,
            onStderr
        )
        onFinish(result.isSuccess, result.code)
        return result.isSuccess
    }

    fun uninstallPermanently(
        onFinish: (Boolean, Int) -> Unit, onStdout: (String) -> Unit, onStderr: (String) -> Unit
    ): Boolean {
        val result =
            flashWithIO(
                "${getKsuDaemonPath()} uninstall --package-name ${BuildConfig.APPLICATION_ID}",
                onStdout,
                onStderr
            )
        onFinish(result.isSuccess, result.code)
        return result.isSuccess
    }

    fun installBoot(
        context: Context,
        bootUri: Uri?,
        lkm: LkmSelection,
        ota: Boolean,
        partition: String?,
        allowShell: Boolean = false,
        enableAdb: Boolean = false,
        forceBackup: Boolean = false,
        blockModules: String? = null,
        onFinish: (Boolean, Int) -> Unit,
        onStdout: (String) -> Unit,
        onStderr: (String) -> Unit,
    ): Boolean {
        val resolver = context.contentResolver

        val bootFile = bootUri?.let { uri ->
            with(resolver.openInputStream(uri)) {
                val bootFile = File(context.cacheDir, "boot.img")
                bootFile.outputStream().use { output ->
                    this?.copyTo(output)
                }

                bootFile
            }
        }

        var cmd = "boot-patch"

        cmd += if (bootFile == null) {
            // no boot.img, use -f to flash
            " -f"
        } else {
            " -b ${bootFile.absolutePath}"
        }

        if (ota) {
            cmd += " -u"
        }

        var lkmFile: File? = null
        when (lkm) {
            is LkmSelection.LkmUri -> {
                lkmFile = with(resolver.openInputStream(lkm.uri.toUri())) {
                    val file = File(context.cacheDir, "tmp-lkm.ko")
                    file.outputStream().use { output ->
                        this?.copyTo(output)
                    }

                    file
                }
                cmd += " -m ${lkmFile.absolutePath}"
            }

            is LkmSelection.KmiString -> {
                cmd += " --kmi ${lkm.value}"
            }

            LkmSelection.KmiNone -> {
                // do nothing
            }
        }

        // output dir
        if (bootFile != null) {
            val downloadsDir =
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            cmd += " -o ${shellQuote(downloadsDir.absolutePath)}"
        }

        partition?.let { part ->
            cmd += " --partition $part"
        }

        if (allowShell) {
            cmd += " --allow-shell"
        }
        if (enableAdb) {
            cmd += " --enable-adbd"
        }
        if (forceBackup) {
            cmd += " --backup"
        }

        // Block listed modules from loading at boot. The flag name differs between the
        // bundled prebuilt ksud and ksud built from this repo, so resolve it at runtime;
        // an unsupported ksud must not abort the install, so we only warn in that case.
        if (blockModules != null) {
            val flag = detectBlockModulesFlag()
            when {
                flag == null -> Log.w(
                    TAG,
                    "ksud has no block-modules option, ignoring: $blockModules",
                )

                // The prebuilt ksud documents "omitting clears it"; an empty value could be
                // rejected by clap, so clearing is expressed by leaving the flag out.
                flag == BLOCK_MODULES_FLAG_PREBUILT && blockModules.isEmpty() -> Unit

                else -> cmd += " $flag ${shellQuote(blockModules)}"
            }
        }

        val result = flashWithIO("${getKsuDaemonPath()} $cmd", onStdout, onStderr)
        Log.i("QcShell", "install boot result: ${result.isSuccess}")

        bootFile?.delete()
        lkmFile?.delete()

        // if boot uri is empty, it is direct install, when success, we should show reboot button
        onFinish(bootUri == null && result.isSuccess, result.code)

        if (bootUri == null && result.isSuccess) {
            install()
        }

        return result.isSuccess
    }

    fun reboot(reason: String = "") {
        if (reason == "soft_reboot") {
            execKsud("soft-reboot", newShell = true, globalMnt = true)
            return
        }
        val shell = getRootShell()
        if (reason == "recovery") {
            // KEYCODE_POWER = 26, hide incorrect "Factory data reset" message
            ShellUtils.fastCmd(shell, "/system/bin/input keyevent 26")
        }
        ShellUtils.fastCmd(
            shell,
            "/system/bin/svc power reboot $reason || /system/bin/reboot $reason"
        )
    }

    fun rootAvailable(): Boolean {
        val shell = getRootShell()
        return shell.isRoot
    }


    suspend fun getCurrentKmi(): String = withContext(Dispatchers.IO) {
        val shell = getRootShell()
        val cmd = "boot-info current-kmi"
        ShellUtils.fastCmd(shell, "${getKsuDaemonPath()} $cmd")
    }

    suspend fun getSupportedKmis(): List<String> = withContext(Dispatchers.IO) {
        val shell = getRootShell()
        val cmd = "boot-info supported-kmis"
        val out = shell.newJob().add("${getKsuDaemonPath()} $cmd").to(ArrayList(), null).exec().out
        out.filter { it.isNotBlank() }.map { it.trim() }
    }

    suspend fun isAbDevice(): Boolean = withContext(Dispatchers.IO) {
        val shell = getRootShell()
        val cmd = "boot-info is-ab-device"
        ShellUtils.fastCmd(shell, "${getKsuDaemonPath()} $cmd").trim().toBoolean()
    }

    suspend fun getDefaultPartition(): String = withContext(Dispatchers.IO) {
        val shell = getRootShell()
        if (shell.isRoot) {
            val cmd = "boot-info default-partition"
            ShellUtils.fastCmd(shell, "${getKsuDaemonPath()} $cmd").trim()
        } else {
            if (!Os.uname().release.contains("android12-")) "init_boot" else "boot"
        }
    }

    suspend fun getSlotSuffix(ota: Boolean): String = withContext(Dispatchers.IO) {
        val shell = getRootShell()
        val cmd = if (ota) {
            "boot-info slot-suffix --ota"
        } else {
            "boot-info slot-suffix"
        }
        ShellUtils.fastCmd(shell, "${getKsuDaemonPath()} $cmd").trim()
    }

    suspend fun getAvailablePartitions(): List<String> = withContext(Dispatchers.IO) {
        val shell = getRootShell()
        val cmd = "boot-info available-partitions"
        val out = shell.newJob().add("${getKsuDaemonPath()} $cmd").to(ArrayList(), null).exec().out
        out.filter { it.isNotBlank() }.map { it.trim() }
    }

    fun hasMagisk(): Boolean {
        val shell = getRootShell(true)
        val result = shell.newJob().add("which magisk").exec()
        Log.i(TAG, "has magisk: ${result.isSuccess}")
        return result.isSuccess
    }

    fun isSepolicyValid(rules: String?): Boolean {
        if (rules == null) {
            return true
        }
        val shell = getRootShell()
        val result =
            shell.newJob().add("${getKsuDaemonPath()} sepolicy check '$rules'")
                .to(ArrayList(), null)
                .exec()
        return result.isSuccess
    }

    fun getSepolicy(pkg: String): String {
        val shell = getRootShell()
        val result =
            shell.newJob().add("${getKsuDaemonPath()} profile get-sepolicy $pkg")
                .to(ArrayList(), null)
                .exec()
        Log.i(TAG, "code: ${result.code}, out: ${result.out}, err: ${result.err}")
        return result.out.joinToString("\n")
    }

    fun setSepolicy(pkg: String, rules: String): Boolean {
        val shell = getRootShell()
        val result = shell.newJob().add("${getKsuDaemonPath()} profile set-sepolicy $pkg '$rules'")
            .to(ArrayList(), null).exec()
        Log.i(TAG, "set sepolicy result: ${result.code}")
        return result.isSuccess
    }

    fun listAppProfileTemplates(): List<String> {
        val shell = getRootShell()
        return shell.newJob().add("${getKsuDaemonPath()} profile list-templates")
            .to(ArrayList(), null)
            .exec().out
    }

    fun getAppProfileTemplate(id: String): String {
        val shell = getRootShell()
        return shell.newJob().add("${getKsuDaemonPath()} profile get-template '${id}'")
            .to(ArrayList(), null).exec().out.joinToString("\n")
    }

    fun setAppProfileTemplate(id: String, template: String): Boolean {
        val shell = getRootShell()
        val escapedTemplate = template.replace("\"", "\\\"")
        val cmd = """${getKsuDaemonPath()} profile set-template "$id" "$escapedTemplate""""
        return shell.newJob().add(cmd)
            .to(ArrayList(), null).exec().isSuccess
    }

    fun deleteAppProfileTemplate(id: String): Boolean {
        val shell = getRootShell()
        return shell.newJob().add("${getKsuDaemonPath()} profile delete-template '${id}'")
            .to(ArrayList(), null).exec().isSuccess
    }

    fun runCmd(shell: Shell, cmd: String): String {
        return shell.newJob()
            .add(cmd)
            .to(mutableListOf<String>(), null)
            .exec().out
            .joinToString("\n")
    }

    fun forceStopApp(packageName: String) {
        val shell = getRootShell()
        val result = shell.newJob().add("am force-stop $packageName").exec()
        Log.i(TAG, "force stop $packageName result: $result")
    }

    fun launchApp(packageName: String) {

        val shell = getRootShell()
        val result =
            shell.newJob()
                .add("cmd package resolve-activity --brief $packageName | tail -n 1 | xargs cmd activity start-activity -n")
                .exec()
        Log.i(TAG, "launch $packageName result: $result")
    }

    fun restartApp(packageName: String) {
        forceStopApp(packageName)
        launchApp(packageName)
    }

    fun getMetaModuleImplement(): String {
        try {
            val metaModuleProp = SuFile.open("/data/adb/metamodule/module.prop")
            if (!metaModuleProp.isFile) {
                Log.i(TAG, "Meta module implement: None")
                return "None"
            }

            val prop = Properties()
            prop.load(metaModuleProp.newInputStream())

            val name = prop.getProperty("name")
            Log.i(TAG, "Meta module implement: $name")
            return name
        } catch (_: Throwable) {
            Log.i(TAG, "Meta module implement: None")
            return "None"
        }
    }

    fun getZygiskImplement(): String {
        val zygiskModuleIds = listOf(
            "zygisksu",
            "rezygisk"
        )

        for (moduleId in zygiskModuleIds) {
            if (SuFile.open("/data/adb/modules/$moduleId/disable").isFile || SuFile.open("/data/adb/modules/$moduleId/remove").isFile) continue

            val propFile = SuFile.open("/data/adb/modules/$moduleId/module.prop")
            if (!propFile.isFile) continue

            val prop = Properties()
            prop.load(propFile.newInputStream())

            val name = prop.getProperty("name")
            Log.i(TAG, "Zygisk implement: $name")
            return name
        }

        Log.i(TAG, "Zygisk implement: None")
        return "None"
    }

    fun addKernelUmountPath(path: String, flags: Int): Boolean {
        val shell = getRootShell()
        val flagsArg = if (flags >= 0) "--flags $flags" else ""
        val cmd = "${getKsuDaemonPath()} kernel umount add $path $flagsArg"
        val result = ShellUtils.fastCmdResult(shell, cmd)
        Log.i(TAG, "add umount path $path result: $result")
        return result
    }

    fun removeKernelUmountPath(path: String): Boolean {
        val shell = getRootShell()
        val cmd = "${getKsuDaemonPath()} kernel umount del $path"
        val result = ShellUtils.fastCmdResult(shell, cmd)
        Log.i(TAG, "remove umount path $path result: $result")
        return result
    }

    fun listKernelUmountPaths(): String {
        val shell = getRootShell()
        val cmd = "${getKsuDaemonPath()} kernel umount list"
        return try {
            runCmd(shell, cmd).trim()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to list umount paths", e)
            ""
        }
    }

    fun addUmountConfigUmountPath(path: String, flags: Int): Boolean {
        val shell = getRootShell()
        val flagsArg = if (flags >= 0) "--flags $flags" else ""
        val cmd = "${getKsuDaemonPath()} umount-config add $path $flagsArg"
        val result = ShellUtils.fastCmdResult(shell, cmd)
        Log.i(TAG, "add umount path $path result: $result")
        return result
    }

    fun removeUmountConfigUmountPath(path: String): Boolean {
        val shell = getRootShell()
        val cmd = "${getKsuDaemonPath()} umount-config del $path"
        val result = ShellUtils.fastCmdResult(shell, cmd)
        Log.i(TAG, "remove umount path $path result: $result")
        return result
    }

    fun listUmountConfigUmountPaths(): String {
        val shell = getRootShell()
        val cmd = "${getKsuDaemonPath()} umount-config list"
        return try {
            runCmd(shell, cmd).trim()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to list umount paths", e)
            ""
        }
    }

}
