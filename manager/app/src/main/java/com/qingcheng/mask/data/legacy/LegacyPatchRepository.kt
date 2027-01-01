package com.qingcheng.mask.data.legacy

import android.app.Application
import android.net.Uri
import com.qingcheng.mask.data.shell.KsuCliRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

data class LegacyPatchedImage(
    val path: String,
    val partition: String,
    val sha256: String,
    val size: Long,
)

data class LegacyPatchResult(
    val ok: Boolean,
    val log: String,
    val output: LegacyPatchedImage? = null,
)

data class LegacyFlashResult(
    val ok: Boolean,
    val log: String,
)

/**
 * On-device 3.x/4.x boot image patcher.
 *
 * The modern pipeline requires GKI 5.10+ and therefore cannot patch these devices.
 * This route keeps the proven 倾城 kpimg/kptools kernel injection flow:
 *
 *   kptools unpack -> kptools -p -i kernel.ori -s <superkey> -k kpimg -o kernel -> repack
 *
 * It only patches a user-selected boot / init_boot image. It never reboots the device and
 * never chooses a flash target silently.
 */
class LegacyPatchRepository(
    private val application: Application,
    private val ksuCliRepository: KsuCliRepository,
) {
    private val preferences =
        application.getSharedPreferences("qingcheng_legacy_patch", Application.MODE_PRIVATE)

    fun kernelRelease(): String = runCatching {
        android.system.Os.uname().release
    }.getOrDefault("")

    fun supported(): Boolean = LegacyKernelCompat.isLegacyDevice()

    fun superkey(): String {
        val saved = preferences.getString(KEY_SUPERKEY, null).orEmpty()
        if (validSuperkey(saved)) return saved
        // Never ship a shared default key: the superkey authenticates the
        // KernelPatch interface, so generate one per install and keep it.
        // A device patched with an older key must be re-patched to match.
        val generated = generateSuperkey()
        preferences.edit().putString(KEY_SUPERKEY, generated).apply()
        return generated
    }

    private fun generateSuperkey(): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
        val random = java.security.SecureRandom()
        return buildString { repeat(32) { append(alphabet[random.nextInt(alphabet.length)]) } }
    }

    fun setSuperkey(value: String): Boolean {
        val trimmed = value.trim()
        if (!validSuperkey(trimmed)) return false
        preferences.edit().putString(KEY_SUPERKEY, trimmed).apply()
        return true
    }

    fun currentSlot(): String = runCatching {
        exec("getprop ro.boot.slot_suffix").output.trim()
    }.getOrDefault("")

    fun guessPartition(fileName: String): String {
        val name = fileName.lowercase()
        return when {
            name.contains("init_boot") -> "init_boot"
            name.contains("vendor_boot") -> "vendor_boot"
            else -> "boot"
        }
    }

    fun validateSource(image: File, partition: String): String? {
        if (!image.isFile || image.length() <= 0L) return "镜像文件不存在或为空"
        if (partition == "vendor_boot") {
            return "vendor_boot 使用 VNDRBOOT 魔数，kptools 内核注入不适用；请选择 boot 或 init_boot"
        }
        val magic = readMagic(image, 8)
        if (!magic.startsWith("ANDROID!")) {
            return "镜像魔数不是 ANDROID!（实际为 ${magic.trim()}），不能作为 $partition 修补"
        }
        return null
    }

    suspend fun patch(
        uri: Uri,
        displayName: String,
        partition: String,
        superkey: String,
        extraKpmUri: Uri? = null,
        extraKpmDisplayName: String? = null,
    ): LegacyPatchResult = withContext(Dispatchers.IO) {
        val log = StringBuilder()
        val trimmedKey = superkey.trim()
        if (!validSuperkey(trimmedKey)) {
            return@withContext LegacyPatchResult(false, "SuperKey 需要 8-63 位字母或数字")
        }
        if (partition != "boot" && partition != "init_boot") {
            return@withContext LegacyPatchResult(
                false,
                "4 系 kpimg/kptools 只支持 boot / init_boot，vendor_boot 不可用",
            )
        }

        val kptools = kptoolsFile()
            ?: return@withContext LegacyPatchResult(
                false,
                "缺少 kptools 原生工具，需要 arm64-v8a 设备（当前安装包可能未包含该 ABI）",
            )

        val workDir = File(application.filesDir, "legacy_patch").apply { mkdirs() }
        val source = File(workDir, "boot.img")
        val kernel = File(workDir, "kernel")
        val kernelOri = File(workDir, "kernel.ori")
        val kpimg = File(workDir, "kpimg")
        val kpm = File(workDir, "qc-hide.kpm")
        val newImage = File(workDir, "new-boot.img")

        try {
            listOf(kernel, kernelOri, kpimg, kpm, newImage, source).forEach { it.delete() }
            application.contentResolver.openInputStream(uri)?.use { input ->
                source.outputStream().use { output -> input.copyTo(output) }
            } ?: return@withContext LegacyPatchResult(false, "无法读取所选镜像")
            log.append("已读取镜像：").append(displayName)
                .append("（").append(source.length()).append(" 字节）\n")

            val sourceError = validateSource(source, partition)
            if (sourceError != null) return@withContext LegacyPatchResult(false, sourceError)

            application.assets.open("patch/kpimg").use { input ->
                kpimg.outputStream().use { output -> input.copyTo(output) }
            }
            if (kpimg.length() <= 0L) {
                return@withContext LegacyPatchResult(false, "内置 kpimg 为空，安装包不完整")
            }

            application.assets.open("patch/qc-hide.kpm").use { input ->
                kpm.outputStream().use { output -> input.copyTo(output) }
            }
            if (kpm.length() <= 0L || sha256(kpm) != KPM_SHA256) {
                kpm.delete()
                return@withContext LegacyPatchResult(
                    false,
                    log.append("内置 qc-hide KPM 缺失或被篡改（SHA-256 不匹配），安装包不完整\n")
                        .toString(),
                )
            }

            // kpimg redirects authorized su requests to /data/adb/apd. qcapd is installed
            // by the manager (KpmControlRepository.installBootPolicy) after the patched
            // boot has booted and root is available; the patch itself never touches
            // /data/adb and never requires root.
            val (uidCsv, uidCount) = resolveKpmUids()
            if (uidCsv.isEmpty()) {
                log.append("[KPM] 未检测到检测器/游戏应用，qc-hide 会嵌入但不会安装 hook；")
                    .append("安装目标应用后需重新修补\n")
            } else {
                log.append("[KPM] 目标 UID：").append(uidCsv)
                    .append("（已安装目标 ").append(uidCount).append(" 个")
                if (uidCount > KPM_MAX_UIDS) {
                    log.append("，KPM 上限 ").append(KPM_MAX_UIDS).append(" 个，其余不生效")
                }
                log.append("）\n")
            }

            // kptools must run without root. Copy it to a writable/executable tmp path and
            // chmod only the app-owned copy; never chmod /data/app or touch /data/adb.
            val kptoolsWork = File("/data/local/tmp/qingcheng_kptools").apply {
                delete()
                parentFile?.mkdirs()
            }
            kptools.copyTo(kptoolsWork, overwrite = true)
            kptoolsWork.setReadable(true, false)
            kptoolsWork.setExecutable(true, false)
            val kp = shellQuote(kptoolsWork.absolutePath)
            val w = shellQuote(workDir.absolutePath)

            log.append("[qcapd] 已就绪，待刷入修补 boot 并取得 root 后由管理器/首次启动脚本安装\n")

            log.append("$ kptools unpack boot.img\n")
            var result = exec("cd $w && $kp unpack boot.img")
            log.append(result.output).append('\n')
            if (!result.ok || !kernel.isFile || kernel.length() <= 0L) {
                return@withContext LegacyPatchResult(
                    false,
                    log.append("该镜像没有可注入的 kernel，4 系 kpimg/kptools 路线不适用\n").toString(),
                )
            }

            log.append("$ kptools -i kernel -l（检查是否已修补）\n")
            result = exec("cd $w && $kp -i kernel -l")
            log.append(result.output).append('\n')
            if (result.output.contains("patched=true", ignoreCase = true)) {
                return@withContext LegacyPatchResult(
                    false,
                    log.append("该镜像已经包含内核级修补，已停止以避免重复注入\n").toString(),
                )
            }

            log.append("$ kptools -i kernel -f (check CONFIG_KALLSYMS / CONFIG_KALLSYMS_ALL / IKCONFIG)\n")
            result = exec("cd $w && $kp -i kernel -f")
            log.append(result.output).append('\n')
            val kconfigOut = result.output
            val hasKallsyms = kconfigOut.contains("CONFIG_KALLSYMS=y")
            val kallsymsDisabled = kconfigOut.contains("# CONFIG_KALLSYMS is not set")
            val hasKallsymsAll = kconfigOut.contains("CONFIG_KALLSYMS_ALL=y")
            val kallsymsAllDisabled = kconfigOut.contains("# CONFIG_KALLSYMS_ALL is not set")
            val ikconfigMissing = kconfigOut.contains("IKCONFIG blob not found", ignoreCase = true) ||
                kconfigOut.contains("kconfig unavailable", ignoreCase = true)
            when {
                hasKallsyms -> {
                    log.append("[KALLSYMS] CONFIG_KALLSYMS=y detected\n")
                }
                kallsymsDisabled -> {
                    return@withContext LegacyPatchResult(
                        false,
                        log.append("内核明确禁用了 CONFIG_KALLSYMS，KernelPatch 注入后无法启动，已终止\n")
                            .toString(),
                    )
                }
                ikconfigMissing || !result.ok -> {
                    log.append("[KALLSYMS] IKCONFIG/kconfig not available, skip precheck and continue to kptools patch (patch will fail if kallsyms is truly missing)\n")
                }
                else -> {
                    log.append("[KALLSYMS] CONFIG_KALLSYMS=y not confirmed from kconfig output, continue to kptools patch (patch will fail if kallsyms is truly missing)\n")
                }
            }
            when {
                hasKallsymsAll -> {
                    log.append("[KALLSYMS] CONFIG_KALLSYMS_ALL=y detected (qc-hide path hooks: open/access/mountinfo/mounts/readlink 可解析)\n")
                }
                kallsymsAllDisabled -> {
                    log.append("[KALLSYMS] WARNING: CONFIG_KALLSYMS_ALL is not set. qc-hide 的 do_filp_open/do_faccessat/show_mountinfo/show_vfsmnt/do_readlinkat 等静态符号可能无法解析，path hook 可能不完整（open/access/mounts/readlink 可能失效）。建议使用 SUSFS 补充。\n")
                }
                ikconfigMissing || !result.ok -> {
                    log.append("[KALLSYMS] CONFIG_KALLSYMS_ALL unknown (IKCONFIG unavailable). 若设备上 qc-hide 状态出现 WARN:path partial，请确认内核开启 CONFIG_KALLSYMS_ALL=y。\n")
                }
                else -> {
                    log.append("[KALLSYMS] CONFIG_KALLSYMS_ALL=y not confirmed. 若 qc-hide 状态出现 WARN:path partial，请确认内核开启 CONFIG_KALLSYMS_ALL=y。\n")
                }
            }
            kernelOri.delete()
            if (!kernel.renameTo(kernelOri)) {
                return@withContext LegacyPatchResult(
                    false,
                    log.append("移动 kernel 到 kernel.ori 失败\n").toString(),
                )
            }

            // Embed qc-hide as a pre-kernel-init KPM so 4.x devices get the same
            // per-UID statx/getdents64/mountinfo view fusion as the standalone build.
            val extraUri = extraKpmUri
            val hasExtraKpm = extraUri != null
            val extraKpm = File(workDir, "extra.kpm")
            if (extraUri != null) {
                extraKpm.delete()
                application.contentResolver.openInputStream(extraUri)?.use { input ->
                    extraKpm.outputStream().use { output -> input.copyTo(output) }
                } ?: return@withContext LegacyPatchResult(false, "无法读取所选 KPM")
                if (extraKpm.length() <= 0L) {
                    return@withContext LegacyPatchResult(false, "所选 KPM 为空")
                }
                log.append("[KPM] 额外嵌入：").append(extraKpmDisplayName ?: extraKpm.name)
                    .append("（").append(extraKpm.length()).append(" 字节）\n")
            }
            val embedArgs = buildString {
                append(" -M qc-hide.kpm -T kpm -V pre-kernel-init")
                if (hasExtraKpm) append(" -M extra.kpm -T kpm -V pre-kernel-init")
                if (uidCsv.isNotEmpty()) append(" -A ").append(shellQuote(uidCsv))
            }
            log.append("$ kptools -p -i kernel.ori -s <superkey> -k kpimg")
                .append(" -M qc-hide.kpm -T kpm -V pre-kernel-init")
            if (hasExtraKpm) log.append(" -M extra.kpm -T kpm -V pre-kernel-init")
            if (uidCsv.isNotEmpty()) log.append(" -A ").append(uidCsv)
            log.append(" -o kernel\n")
            result = exec(
                "cd $w && $kp -p -i kernel.ori -s ${shellQuote(trimmedKey)} -k kpimg" +
                    embedArgs + " -o kernel"
            )
            log.append(result.output).append('\n')
            if (!result.ok || !result.output.contains("patch done")) {
                return@withContext LegacyPatchResult(
                    false,
                    log.append("内核注入失败，请查看上方 kptools 日志\n").toString(),
                )
            }

            log.append("$ kptools -i kernel -l（回读 KPM 嵌入项）\n")
            val inspect = exec("cd $w && $kp -i kernel -l")
            log.append(inspect.output).append('\n')
            if (!inspect.ok ||
                !inspect.output.contains("name=qc-hide") ||
                !inspect.output.contains("event=pre-kernel-init")
            ) {
                return@withContext LegacyPatchResult(
                    false,
                    log.append("KPM 嵌入回读失败：kernel 中未确认 qc-hide/pre-kernel-init，已终止\n")
                        .toString(),
                )
            }

            log.append("$ kptools repack boot.img\n")
            result = exec("cd $w && $kp repack boot.img")
            log.append("[exit=${result.code}]\n").append(result.output).append('\n')
            if (!result.ok || !newImage.isFile) {
                return@withContext LegacyPatchResult(
                    false,
                    log.append("重新打包失败，未生成 new-boot.img\n").toString(),
                )
            }

            val validation = validatePatched(source, newImage, partition, log)
            if (validation != null) return@withContext LegacyPatchResult(false, validation)

            val outDir = application.getExternalFilesDir(null) ?: application.filesDir
            val out = File(outDir, "qingcheng_patched_$partition.img")
            newImage.copyTo(out, overwrite = true)
            val bindingError = writeBinding(out, source, partition)
            if (bindingError != null) {
                out.delete()
                return@withContext LegacyPatchResult(
                    false,
                    log.append("无法写入修补绑定：").append(bindingError)
                        .append("\n已删除产物，避免刷入错误分区\n").toString(),
                )
            }

            val hash = sha256(out)
            log.append("\n[完成] 修补产物：").append(out.absolutePath).append('\n')
            log.append("目标分区：").append(partition).append("（请刷入同一分区）\n")
            log.append("产物大小：").append(out.length()).append(" 字节\n")
            log.append("SHA-256：").append(hash).append('\n')
            log.append("[提示] 未自动重启；请确认产物后再选择刷入\n")
            LegacyPatchResult(
                true,
                log.toString(),
                LegacyPatchedImage(out.absolutePath, partition, hash, out.length()),
            )
        } catch (t: Throwable) {
            LegacyPatchResult(false, log.append("异常：").append(t.message ?: t.javaClass.simpleName).toString())
        }
    }

    suspend fun flashCurrent(
        imagePath: String,
        partition: String,
    ): LegacyFlashResult = withContext(Dispatchers.IO) {
        flash(imagePath, partition, currentSlot())
    }

    suspend fun flashOtherSlot(
        imagePath: String,
        partition: String,
    ): LegacyFlashResult = withContext(Dispatchers.IO) {
        val slot = currentSlot()
        val other = when (slot) {
            "_a" -> "_b"
            "_b" -> "_a"
            else -> return@withContext LegacyFlashResult(
                false,
                "当前槽位未知（${slot.ifEmpty { "A-only" }}），无法刷入另一槽位",
            )
        }
        flash(imagePath, partition, other)
    }

    private fun flash(imagePath: String, partition: String, slot: String): LegacyFlashResult {
        val image = File(imagePath)
        if (!image.isFile) return LegacyFlashResult(false, "修补产物的路径不存在，请重新修补")
        if (partition != "boot" && partition != "init_boot" && partition != "vendor_boot") {
            return LegacyFlashResult(false, "不支持的分区：$partition")
        }
        val bindingError = bindingError(image, partition)
        if (bindingError != null) return LegacyFlashResult(false, bindingError)

        val script = buildString {
            append("IMG=").append(shellQuote(image.absolutePath)).append('\n')
            append("PART=").append(shellQuote(partition)).append('\n')
            append("SLOT=").append(shellQuote(slot)).append('\n')
            append("DEV=''\n")
            append("for d in /dev/block/by-name/\${PART}\${SLOT} \\\n")
            append("         /dev/block/by-name/\${PART}-\${SLOT#_} \\\n")
            append("         /dev/block/platform/*/by-name/\${PART}\${SLOT}; do\n")
            append("  if [ -b \"\$d\" ]; then DEV=\"\$d\"; break; fi\n")
            append("done\n")
            append("if [ -z \"\$DEV\" ]; then echo '未找到目标设备 '\"\\\"'，请确认分区名/槽位正确'; exit 1; fi\n")
            append("echo \"目标设备：\$DEV\"\n")
            append("DEVSIZE=\$(blockdev --getsize64 \"\$DEV\" 2>/dev/null)\n")
            append("IMGSIZE=\$(wc -c < \"\$IMG\" 2>/dev/null)\n")
            append("echo \"镜像大小：\${IMGSIZE:-未知} / 分区大小：\${DEVSIZE:-未知}\"\n")
            append("if [ -n \"\$DEVSIZE\" ] && [ -n \"\$IMGSIZE\" ] && [ \"\$IMGSIZE\" -gt \"\$DEVSIZE\" ]; then\n")
            append("  echo '镜像超过目标分区，写入会破坏分区，已终止'; exit 1\n")
            append("fi\n")
            append("MAGIC=\$(dd if=\"\$IMG\" bs=8 count=1 2>/dev/null)\n")
            append("case \"\$PART\" in\n")
            append("  vendor_boot) case \"\$MAGIC\" in VNDRBOOT*) echo \"镜像魔数有效：\$MAGIC\" ;; *) echo \"vendor_boot 需要 VNDRBOOT，实际为 \$MAGIC\"; exit 1 ;; esac ;;\n")
            append("  boot|init_boot) case \"\$MAGIC\" in ANDROID!*) echo \"镜像魔数有效：\$MAGIC\" ;; *) echo \"\$PART 需要 ANDROID!，实际为 \$MAGIC\"; exit 1 ;; esac ;;\n")
            append("  *) echo \"不支持的分区 \$PART\"; exit 1 ;;\n")
            append("esac\n")
            append("command -v cmp >/dev/null 2>&1 || { echo '缺少 cmp，无法字节确认写入，已终止'; exit 1; }\n")
            append("BKDIR=/data/adb/qingcheng/backup\n")
            append("mkdir -p \"\$BKDIR\" 2>/dev/null || { echo '无法创建备份目录'; exit 1; }\n")
            append("STAMP=\"\$(date +%Y%m%d_%H%M%S)_\$\$\"\n")
            append("BK=\"\$BKDIR/\${PART}\${SLOT}_\$STAMP.img\"\n")
            append("i=0; while [ -e \"\$BK\" ] && [ \$i -lt 100 ]; do i=\$((i+1)); BK=\"\$BKDIR/\${PART}\${SLOT}_\${STAMP}_\$i.img\"; done\n")
            append("[ -e \"\$BK\" ] && { echo '备份文件名冲突，已终止写入'; exit 1; }\n")
            append("dd if=\"\$DEV\" of=\"\$BK\" bs=1M 2>/dev/null\n")
            append("BRC=\$?\n")
            append("BKSIZE=\$(wc -c < \"\$BK\" 2>/dev/null)\n")
            append("if [ \$BRC -ne 0 ] || [ -z \"\$BKSIZE\" ] || [ \"\$BKSIZE\" -eq 0 ]; then\n")
            append("  echo '原分区备份失败，已终止写入；备份可能不可用'; exit 1\n")
            append("fi\n")
            append("if [ -n \"\$DEVSIZE\" ] && [ \"\$BKSIZE\" -ne \"\$DEVSIZE\" ]; then\n")
            append("  echo \"备份不完整（\$BKSIZE / \$DEVSIZE），已终止写入；备份可能不可用\"; exit 1\n")
            append("fi\n")
            append("echo \"已备份原分区：\$BK\"\n")
            append("dd if=\"\$IMG\" of=\"\$DEV\" bs=1M 2>/dev/null\n")
            append("RC=\$?\n")
            append("if [ \$RC -ne 0 ]; then echo \"写入失败：dd exit \$RC，原分区备份保留在 \$BK\"; exit 1; fi\n")
            append("sync\n")
            append("VERIFY=\$(dd if=\"\$DEV\" bs=8 count=1 2>/dev/null)\n")
            append("case \"\$PART\" in\n")
            append("  vendor_boot) case \"\$VERIFY\" in VNDRBOOT*) echo \"写入校验：\$VERIFY\" ;; *) echo \"写入后不是 VNDRBOOT：\$VERIFY，请恢复备份\"; exit 1 ;; esac ;;\n")
            append("  boot|init_boot) case \"\$VERIFY\" in ANDROID!*) echo \"写入校验：\$VERIFY\" ;; *) echo \"写入后不是 ANDROID!：\$VERIFY，请恢复备份\"; exit 1 ;; esac ;;\n")
            append("esac\n")
            append("if [ -z \"\$IMGSIZE\" ]; then echo '无法取得镜像大小，已终止'; exit 1; fi\n")
            append("if ! cmp -n \"\$IMGSIZE\" \"\$IMG\" \"\$DEV\" >/dev/null 2>&1; then\n")
            append("  echo '写入数据比对失败，请恢复原分区备份'; exit 1\n")
            append("fi\n")
            append("echo '写入数据比对通过'\n")
            append("echo \"写入完成：\$DEV\"\n")
            append("echo \"备份文件：\$BK\"\n")
        }

        val result = exec(script)
        val log = StringBuilder()
        log.append("$ 刷入 ").append(partition).append(slot).append('\n')
        log.append(result.output).append('\n')
        if (!result.ok) {
            log.append("[失败] 刷入未完成（exit=${result.code}）\n")
            log.append("请确认 /data/adb/qingcheng/backup/ 中的原分区备份；必要时用 fastboot 恢复\n")
        } else {
            log.append("[完成] 未自动重启，也未切换活动槽位\n")
            if (slot.isNotEmpty() && slot != currentSlot()) {
                log.append("已写入非活动槽位 ").append(slot)
                    .append("；确认可启动后，在 bootloader 执行 fastboot set_active ")
                    .append(slot.removePrefix("_")).append('\n')
            }
        }
        return LegacyFlashResult(result.ok, log.toString())
    }

    private fun validatePatched(
        source: File,
        output: File,
        partition: String,
        log: StringBuilder,
    ): String? {
        if (!output.isFile) return log.append("修补未生成输出文件\n").toString()
        if (output.length() < 1024L * 1024L) {
            return log.append("修补产物过小（").append(output.length())
                .append(" 字节），可能被截断，禁止刷入\n").toString()
        }
        if (source.length() > 0 && output.length() < source.length() / 2) {
            return log.append("修补产物不到源镜像一半，禁止刷入\n").toString()
        }
        val expected = "ANDROID!"
        val magic = readMagic(output, 8)
        if (!magic.startsWith(expected)) {
            return log.append("修补产物魔数为 ").append(magic.trim())
                .append("，与 $partition 不匹配，禁止刷入\n").toString()
        }
        val sourceHash = sha256(source)
        val outputHash = sha256(output)
        if (sourceHash.isNotEmpty() && sourceHash == outputHash) {
            return log.append("修补产物与源镜像 SHA-256 相同，注入未实际修改，禁止刷入\n").toString()
        }
        log.append("[校验] 魔数 ").append(magic.trim()).append("，大小 ")
            .append(output.length()).append(" 字节\n")
        log.append("[校验] SHA-256 ").append(outputHash).append('\n')
        return null
    }

    private fun writeBinding(image: File, source: File, partition: String): String? {
        val magic = readMagic(image, 8)
        val expected = if (partition == "vendor_boot") "VNDRBOOT" else "ANDROID!"
        if (!magic.startsWith(expected)) return "产物魔数与目标分区不一致"
        val hash = sha256(image)
        if (hash.isEmpty()) return "无法计算产物 SHA-256"
        val text = buildString {
            append("partition=").append(partition).append('\n')
            append("image_sha256=").append(hash).append('\n')
            append("source_sha256=").append(sha256(source)).append('\n')
        }
        val binding = File(image.absolutePath + BINDING_SUFFIX)
        return try {
            val temp = File(binding.absolutePath + ".tmp")
            temp.writeText(text)
            if (!temp.renameTo(binding)) {
                temp.delete()
                "无法保存绑定文件"
            } else if (!binding.isFile || binding.length() <= 0L) {
                "绑定文件写入失败"
            } else {
                null
            }
        } catch (t: Throwable) {
            binding.delete()
            t.message ?: "绑定文件写入异常"
        }
    }

    private fun bindingError(image: File, partition: String): String? {
        val binding = File(image.absolutePath + BINDING_SUFFIX)
        if (!binding.isFile || binding.length() <= 0L) {
            return "产物缺少修补绑定，无法确认目标分区，禁止刷入"
        }
        val values = runCatching {
            binding.readLines()
                .mapNotNull { line ->
                    val index = line.indexOf('=')
                    if (index <= 0) null else line.substring(0, index) to line.substring(index + 1)
                }
                .toMap()
        }.getOrElse {
            return "读取修补绑定失败：${it.message}"
        }
        val boundPartition = values["partition"].orEmpty()
        val boundHash = values["image_sha256"].orEmpty()
        if (boundPartition.isEmpty()) return "修补绑定损坏，禁止刷入"
        if (boundPartition != partition) {
            return "该产物修补时绑定分区为 $boundPartition，当前选择 $partition，禁止刷入错误分区"
        }
        if (boundHash.isEmpty()) return "修补绑定缺少 SHA-256，禁止刷入"
        if (boundHash != sha256(image)) {
            return "产物在修补后被修改（SHA-256 不一致），禁止刷入"
        }
        return null
    }

    /**
     * Resolve installed detector/game UIDs for the embedded qc-hide KPM.
     *
     * `pm list packages -U` runs as root, so Android 11+ package visibility does not hide
     * targets. Detector apps come first because the KPM only accepts 64 UIDs; games fill the
     * remaining slots. The second value is the distinct installed target count, used to warn
     * when the CSV was truncated.
     */
    private fun resolveKpmUids(): Pair<String, Int> {
        val listing = runCatching { exec("pm list packages -U").output }.getOrDefault("")
        val uidByPackage = HashMap<String, Int>()
        listing.lineSequence().forEach { line ->
            val text = line.trim()
            if (!text.startsWith("package:")) return@forEach
            val uidIndex = text.indexOf(" uid:")
            if (uidIndex <= "package:".length) return@forEach
            val pkg = text.substring("package:".length, uidIndex)
            val uid = text.substring(uidIndex + " uid:".length)
                .trim()
                .substringBefore(' ')
                .toIntOrNull()
                ?: return@forEach
            uidByPackage[pkg] = uid
        }

        val distinct = LinkedHashSet<Int>()
        val selected = ArrayList<Int>(KPM_MAX_UIDS)
        for (pkg in KPM_TARGET_PACKAGES) {
            val uid = uidByPackage[pkg] ?: continue
            if (!distinct.add(uid)) continue
            if (selected.size < KPM_MAX_UIDS) selected.add(uid)
        }
        return selected.joinToString(",") to distinct.size
    }

    private fun kptoolsFile(): File? {
        val file = File(application.applicationInfo.nativeLibraryDir, "libwjxn.so")
        return if (file.isFile) file else null
    }

    private fun exec(command: String): ExecResult {
        // Patching must run without root: at patch time there is no root shell and
        // /data/adb does not exist yet. Run kptools from the app-owned work directory.
        val process = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().readText().trimEnd()
        val code = process.waitFor()
        return ExecResult(code, text)
    }

    private fun readMagic(file: File, length: Int): String {
        val bytes = ByteArray(length)
        val read = file.inputStream().use { it.read(bytes) }
        if (read <= 0) return ""
        return String(bytes, 0, read, Charsets.ISO_8859_1)
    }

    private fun sha256(file: File): String = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrDefault("")

    private fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    private fun validSuperkey(value: String): Boolean =
        value.length in 8..63 && value.matches(Regex("[A-Za-z0-9]+"))

    private data class ExecResult(val code: Int, val output: String) {
        val ok: Boolean get() = code == 0
    }

    companion object {
        private const val KEY_SUPERKEY = "superkey"
        private const val BINDING_SUFFIX = ".qc-binding"

        /** Pinned SHA-256 of assets/patch/qc-hide.kpm (same artifact as the standalone build). */
        private const val KPM_SHA256 =
            "7bfd7f6981483ddf5809cb11af9c7557caf6316cbd16e8e2b9d8b4884de02046"

        /** Pinned SHA-256 of assets/patch/qcapd (su daemon installed to /data/adb/qingcheng/qcapd). */
        private const val QCAPD_SHA256 =
            "f6fca202c21b5c2b6d365c747d1f3a02145f4de5925f983212439162f68f5b07"

        /** qc-hide accepts at most 64 UID-scoped targets; extra entries are ignored. */
        private const val KPM_MAX_UIDS = 64

        /**
         * Detector apps first, then the built-in game targets. Keep this list in sync with
         * DetectCatalog in the standalone build so both packaging routes hide the same UIDs.
         */
        private val KPM_TARGET_PACKAGES = listOf(
            "com.anycheck.app",
            "icu.nullptr.applistdetector",
            "com.youhu.laifu",
            "me.garfieldhan.holmes",
            "com.zhenxi.hunter",
            "luna.safe.luna",
            "io.github.vvb2060.magiskdetector",
            "com.maple.detect",
            "io.github.huskydg.memorydetector",
            "io.github.vvb2060.mahoshojo",
            "com.reveny.nativecheck",
            "icu.nullptr.nativetest",
            "gr.nikolasspyr.integritycheck",
            "io.github.vvb2060.keyattestation",
            "com.henrikherzig.playintegritychecker",
            "rikka.safetynetchecker",
            "com.chunqiunativecheck",
            "org.akanework.checker",
            "com.tsng.applistdetector",
            "com.example.myapplication",
            "com.tencent.tmgp.dfm",
            "com.tencent.tmgp.pubgmhd",
            "com.tencent.ig",
            "com.tencent.tmgp.sgame",
            "com.tencent.tmgp.sgamece",
            "com.tencent.tmgp.cf",
            "com.tencent.tmgp.speedmobile",
            "com.tencent.mf.uam",
            "com.netease.l22",
            "com.netease.dwrg",
            "com.netease.yyslscn",
            "com.netease.nshm",
            "com.tencent.KiHan",
            "com.miHoYo.Yuanshen",
            "com.miHoYo.GenshinImpact",
            "com.miHoYo.hkrpg",
            "com.HoYoverse.hkrpgoversea",
            "com.miHoYo.Nap",
            "com.kurogame.mingchao",
            "com.kurogame.wutheringwaves.global",
        )
    }
}
