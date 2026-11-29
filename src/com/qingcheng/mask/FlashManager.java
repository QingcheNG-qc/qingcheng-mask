package com.qingcheng.mask;

import java.io.File;

/**
 * Root-only direct flashing helper.
 *
 * Every call here MUST be guarded by an explicit user confirmation in the UI. We never auto-reboot
 * and never auto-switch the active slot: the user decides after the write succeeds. A full backup of
 * the target partition is created before any write, and both the source image and the written-back
 * partition are checked for a boot-family magic.
 */
final class FlashManager {

    static final class Result {
        final boolean ok;
        final String log;

        Result(boolean ok, String log) {
            this.ok = ok;
            this.log = log == null ? "" : log;
        }
    }

    private FlashManager() {
    }

    /** Write into the currently active partition (boot / init_boot / vendor_boot + its slot). */
    static Result flashCurrent(File image, String part, String slot) {
        return flash(image, part, slot == null ? "" : slot, false);
    }

    /** Write into the inactive A/B slot, leaving the running slot untouched. */
    static Result flashOtherSlot(File image, String part, String currentSlot) {
        String s = currentSlot == null ? "" : currentSlot;
        String other;
        if ("_a".equals(s)) other = "_b";
        else if ("_b".equals(s)) other = "_a";
        else return new Result(false, "当前槽位未知或设备非 A/B（" + (s.isEmpty() ? "空" : s)
                + "），无法安装到另一个槽位。");
        return flash(image, part, other, true);
    }

    private static Result flash(File image, String part, String targetSlot, boolean other) {
        if (image == null || !image.exists()) return new Result(false, "修补镜像不存在，请先完成修补。");
        String p = part == null ? "" : part.trim();
        if (!("boot".equals(p) || "init_boot".equals(p) || "vendor_boot".equals(p)))
            return new Result(false, "不支持的启动分区：" + p);
        String bindingError = PatchEngine.bindingError(image, p);
        if (bindingError != null) return new Result(false, bindingError);

        String sh = ""
                + "IMG=" + Shell.quote(image.getAbsolutePath()) + "\n"
                + "PART=" + Shell.quote(p) + "\n"
                + "SLOT=" + Shell.quote(targetSlot) + "\n"
                + "DEV=''\n"
                + "for d in /dev/block/by-name/${PART}${SLOT} \\\n"
                + "         /dev/block/by-name/${PART}-${SLOT#_} \\\n"
                + "         /dev/block/platform/*/by-name/${PART}${SLOT}; do\n"
                + "  if [ -b \"$d\" ]; then DEV=\"$d\"; break; fi\n"
                + "done\n"
                + "if [ -z \"$DEV\" ]; then echo '未找到目标块设备 '\"${PART}${SLOT}\"'；请确认分区名/槽位正确'; exit 1; fi\n"
                + "echo \"目标块设备：$DEV\"\n"
                + "DEVSIZE=$(blockdev --getsize64 \"$DEV\" 2>/dev/null)\n"
                + "IMGSIZE=$(wc -c < \"$IMG\" 2>/dev/null)\n"
                + "echo \"镜像大小：${IMGSIZE:-未知} / 分区大小：${DEVSIZE:-未知}\"\n"
                + "if [ -n \"$DEVSIZE\" ] && [ -n \"$IMGSIZE\" ] && [ \"$IMGSIZE\" -gt \"$DEVSIZE\" ]; then\n"
                + "  echo '镜像大于目标分区，写入会破坏相邻分区；已中止'; exit 1\n"
                + "fi\n"
                + "MAGIC=$(dd if=\"$IMG\" bs=8 count=1 2>/dev/null)\n"
                + "case \"$PART\" in\n"
                + "  vendor_boot) case \"$MAGIC\" in VNDRBOOT*) echo \"镜像魔数有效：$MAGIC\" ;; *) echo \"vendor_boot 需要 VNDRBOOT，实际为 $MAGIC\"; exit 1 ;; esac ;;\n"
                + "  boot|init_boot) case \"$MAGIC\" in ANDROID!*) echo \"镜像魔数有效：$MAGIC\" ;; *) echo \"$PART 需要 ANDROID!，实际为 $MAGIC\"; exit 1 ;; esac ;;\n"
                + "  *) echo \"不支持的分区 $PART\"; exit 1 ;;\n"
                + "esac\n"
                + "command -v cmp >/dev/null 2>&1 || { echo '缺少 cmp，无法逐字节确认写入，已中止'; exit 1; }\n"
                + "BKDIR=/data/adb/qingcheng/backup\n"
                + "mkdir -p \"$BKDIR\" 2>/dev/null || { echo '无法创建备份目录'; exit 1; }\n"
                + "STAMP=\"$(date +%Y%m%d_%H%M%S)_$$\"\n"
                + "BK=\"$BKDIR/${PART}${SLOT}_$STAMP.img\"\n"
                + "i=0; while [ -e \"$BK\" ] && [ $i -lt 100 ]; do i=$((i+1)); BK=\"$BKDIR/${PART}${SLOT}_${STAMP}_$i.img\"; done\n"
                + "[ -e \"$BK\" ] && { echo '备份文件名冲突，已中止写入'; exit 1; }\n"
                + "dd if=\"$DEV\" of=\"$BK\" bs=1M 2>/dev/null\n"
                + "BRC=$?\n"
                + "BKSIZE=$(wc -c < \"$BK\" 2>/dev/null)\n"
                + "if [ $BRC -ne 0 ] || [ -z \"$BKSIZE\" ] || [ \"$BKSIZE\" -eq 0 ]; then\n"
                + "  echo '原分区备份失败，已中止写入；请勿重启'; exit 1\n"
                + "fi\n"
                + "if [ -n \"$DEVSIZE\" ] && [ \"$BKSIZE\" -ne \"$DEVSIZE\" ]; then\n"
                + "  echo \"备份不完整（$BKSIZE / $DEVSIZE），已中止写入；请勿重启\"; exit 1\n"
                + "fi\n"
                + "echo \"已备份原分区：$BK\"\n"
                + "echo \"备份大小：$BKSIZE 字节\"\n"
                + "dd if=\"$IMG\" of=\"$DEV\" bs=1M 2>/dev/null\n"
                + "RC=$?\n"
                + "if [ $RC -ne 0 ]; then echo \"写入失败（dd exit $RC）；原分区备份仍在：$BK\"; exit 1; fi\n"
                + "sync\n"
                + "VERIFY=$(dd if=\"$DEV\" bs=8 count=1 2>/dev/null)\n"
                + "case \"$PART\" in\n"
                + "  vendor_boot) case \"$VERIFY\" in VNDRBOOT*) echo \"写回校验：$VERIFY\" ;; *) echo \"写回不是 VNDRBOOT（$VERIFY）；请勿重启，先用备份恢复\"; exit 1 ;; esac ;;\n"
                + "  boot|init_boot) case \"$VERIFY\" in ANDROID!*) echo \"写回校验：$VERIFY\" ;; *) echo \"写回不是 ANDROID!（$VERIFY）；请勿重启，先用备份恢复\"; exit 1 ;; esac ;;\n"
                + "esac\n"
                + "if [ -z \"$IMGSIZE\" ]; then echo '无法取得镜像大小，已中止'; exit 1; fi\n"
                + "if ! cmp -n \"$IMGSIZE\" \"$IMG\" \"$DEV\" >/dev/null 2>&1; then\n"
                + "  echo '写回内容比对失败；请勿重启，先用备份恢复'; exit 1\n"
                + "fi\n"
                + "echo '写回内容比对通过'\n"
                + "echo \"写入完成：$DEV\"\n"
                + "echo \"备份文件：$BK\"\n";

        // A full partition dd + byte compare can take several minutes on slower UFS. Give it a
        // generous dedicated budget; timeout handling below is explicitly not reported as a clean
        // abort because a detached dd child may still be writing.
        Shell.Result r = Shell.run(sh, 600000L);
        StringBuilder log = new StringBuilder();
        log.append("$ 写入 ").append(p).append(targetSlot).append('\n');
        log.append(r.out == null ? "" : r.out).append('\n');
        if (!r.ok()) {
            boolean timedOut = r.out != null && r.out.startsWith("TIMEOUT");
            if (timedOut) {
                log.append("[未完成] 刷入等待超时（exit ").append(r.code)
                        .append("）。不能确定 dd 子进程是否已停止，绝对不要立即重启。\n");
            } else {
                log.append("[失败] 刷入未完成（exit ").append(r.code).append("）。\n");
            }
            log.append("请勿重启！先确认 /data/adb/qingcheng/backup/ 中的原分区备份，"
                    + "必要时用 fastboot 或恢复模式写回，确认分区完好后再决定是否开机。\n");
        } else {
            log.append("[完成] 尚未重启，也未切换活动槽位。\n");
            if (other) {
                log.append("已写入非活动槽 ").append(targetSlot)
                        .append("。若要从此槽启动，请在电脑上执行 fastboot set_active ")
                        .append(targetSlot.substring(1)).append("；\n")
                        .append("确认能正常开机后再决定是否切换。当前仍在原槽位。\n");
            }
        }
        return new Result(r.ok(), log.toString());
    }
}
