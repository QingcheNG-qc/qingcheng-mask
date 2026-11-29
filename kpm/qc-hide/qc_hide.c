/* SPDX-License-Identifier: GPL-2.0-only */
/*
 * qc-hide - per-UID kernel-visible view fusion for 4.x kernels.
 *
 * Bare-metal ARM64 ELF loaded by KernelPatch. Only KernelPatch-exported APIs
 * and symbols resolved through kallsyms_lookup_name() may be used here.
 * Do NOT include a real kernel source tree header.
 *
 * Verified against KernelPatch main:
 *   kernel/include/kpmodule.h, hook.h, kpmalloc.h
 *   kernel/patch/include/syscall.h, kputils.h, ksyms.h
 *   doc/en/module.md, doc/en/syscall-hook.md
 */
#include <compiler.h>
#include <kpmodule.h>
#include <hook.h>
#include <kpmalloc.h>
#include <linux/kallsyms.h>
#include <linux/kernel.h>
#include <linux/printk.h>
#include <linux/string.h>
#include <linux/uaccess.h>
#include <asm/current.h>
#include <syscall.h>
#include <kputils.h>
#include <stddef.h>
#include <uapi/asm-generic/unistd.h>

KPM_NAME("qc-hide");
KPM_VERSION("0.1.0");
KPM_LICENSE("GPL v2");
KPM_AUTHOR("qingcheng");
KPM_DESCRIPTION("per-UID statx/getdents64/mountinfo view fusion (4.x)");

/* kpmodule.h exports kver as major<<16 | minor<<8 | patch. */
extern unsigned int kver;

#ifndef ENOENT
#define ENOENT 2
#endif
#ifndef ENOSYS
#define ENOSYS 38
#endif
#ifndef EPERM
#define EPERM 1
#endif
#ifndef EFAULT
#define EFAULT 14
#endif

/* ARM EABI compat numbers, NOT the generic arm64 numbers.
 * AArch32 __NR_getdents64 = 217; 220 is __NR_madvise (KernelPatch unistd32.h).
 * compat openat (322) is intentionally NOT hooked: this module has no
 * path-redirection layer, so pretending coverage would be false. */
#define QC_COMPAT_GETDENTS64 217
#define QC_COMPAT_STATX    397

#ifndef __NR_getdents64
#define __NR_getdents64 61
#endif
#ifndef __NR_statx
#define __NR_statx 291
#endif

/* hook_fargsN_t.local has HOOK_LOCAL_DATA_NUM(8) x u64. Capture the pathname
 * in the BEFORE hook; re-reading it in the AFTER hook is a TOCTOU bypass
 * (detectors own the buffer and can flip it after the syscall). */
#define QC_PATH_CAP 56

#define QC_MAX_UIDS 8
#define QC_IS_ERR(p) ((unsigned long)(p) >= (unsigned long)-4096UL)

static uid_t qc_uids[QC_MAX_UIDS];
static int qc_uid_count;
static int qc_uid_overflow; /* more than QC_MAX_UIDS tokens were supplied */
static int qc_enabled;

/* Hook status exposed through KPM_CTL0 "status". */
static int hook_statx_ok;
static int hook_getdents_ok;
static int hook_compat_statx_ok;
static int hook_compat_getdents_ok;
static int hook_mountinfo_ok;
static void *qc_mountinfo_addr;

/*
 * 1. AUTO-RESOLUTION
 * KernelPatch exports compat_copy_to_user / compat_strncpy_from_user but does
 * NOT export compat_copy_from_user. Resolve the real kernel copy_from_user at
 * init time via kallsyms_lookup_name() -- this is the documented "working
 * without kernel source" path. Fail closed: no hook is installed if missing.
 */
typedef unsigned long (*qc_copy_from_user_t)(void *, const void __user *, unsigned long);
static qc_copy_from_user_t qc_copy_from_user;

/* d_path(const struct path *, char *, int) -> char *, resolved at init. */
typedef char *(*qc_d_path_t)(const void *, char *, int);
static qc_d_path_t qc_d_path;

static int resolve_helpers(void)
{
    qc_copy_from_user = (qc_copy_from_user_t)kallsyms_lookup_name("copy_from_user");
    if (!qc_copy_from_user)
        qc_copy_from_user = (qc_copy_from_user_t)kallsyms_lookup_name("_copy_from_user");
    if (!qc_copy_from_user) {
        pr_err("qc-hide: copy_from_user not resolvable; refusing to install hooks\n");
        return -1;
    }
    qc_d_path = (qc_d_path_t)kallsyms_lookup_name("d_path");
    if (!qc_d_path)
        pr_warn("qc-hide: d_path not resolvable; mountinfo filtering disabled\n");
    return 0;
}

/* 2. UID GATE: only the detector UID(s), never system-wide. */
static void parse_uid_args(const char *args)
{
    const char *p;
    if (!args) return;
    p = args;
    /* Scan the WHOLE string: never silently stop at QC_MAX_UIDS. Extra
     * numeric tokens are counted as overflow so callers can warn. */
    while (*p) {
        unsigned long v = 0;
        int any = 0;
        int bad = 0;
        while (*p >= '0' && *p <= '9') {
            unsigned long digit = (unsigned long)(*p - '0');
            if (v > (~0UL - digit) / 10UL) { bad = 1; break; }
            v = v * 10UL + digit;
            p++;
            any = 1;
        }
        if (bad) {
            /* A wrapped token could alias UID 0; never install it. */
            qc_uid_overflow = 1;
        } else if (any) {
            if (v > (unsigned long)(uid_t)-1) {
                qc_uid_overflow = 1;
            } else if (qc_uid_count < QC_MAX_UIDS) {
                qc_uids[qc_uid_count++] = (uid_t)v;
            } else {
                qc_uid_overflow = 1;
            }
        }
        while (*p && *p != ',' && *p != ' ' && *p != '\t' && *p != ';') p++;
        while (*p == ',' || *p == ' ' || *p == '\t' || *p == ';') p++;
    }
}

static int targeted(void)
{
    uid_t u;
    int i;
    if (!qc_enabled || !qc_uid_count) return 0;
    u = current_uid();
    for (i = 0; i < qc_uid_count; i++)
        if (qc_uids[i] == u) return 1;
    return 0;
}

static const char *qc_hidden_paths[] = {
    "/data/adb/modules", "/data/adb/ap", "/data/adb/ksu",
    "/data/adb/magisk", "/data/adb/fp", "/data/local/tmp/qc-fuse",
    NULL
};
static const char *qc_hidden_names[] = {
    "kpimg", "modules", "kernelsu", "magisk", "apatch", "qc-fuse", NULL
};

static int path_is_sensitive(const char *p)
{
    int i;
    for (i = 0; qc_hidden_paths[i]; i++) {
        const char *h = qc_hidden_paths[i];
        size_t n = strlen(h);
        if (!strncmp(p, h, n) && (p[n] == '\0' || p[n] == '/')) return 1;
    }
    return 0;
}

static int name_is_sensitive(const char *name)
{
    int i;
    for (i = 0; qc_hidden_names[i]; i++)
        if (strstr(name, qc_hidden_names[i])) return 1;
    return 0;
}

/*
 * 3. statx after-hook. struct statx on arm64 is exactly 256 bytes; define the
 * layout locally and assert it. 4.11+ only (older 4.x returns ENOSYS).
 */
struct qc_statx_ts { int64_t tv_sec; uint32_t tv_nsec; int32_t __pad; };
struct qc_statx {
    uint32_t stx_mask;
    uint32_t stx_blksize;
    uint64_t stx_attributes;
    uint32_t stx_nlink;
    uint32_t stx_uid;
    uint32_t stx_gid;
    uint16_t stx_mode;
    uint16_t __spare0[1];
    uint64_t stx_ino;
    uint64_t stx_size;
    uint64_t stx_blocks;
    uint64_t stx_attributes_mask;
    struct qc_statx_ts stx_atime;
    struct qc_statx_ts stx_btime;
    struct qc_statx_ts stx_ctime;
    struct qc_statx_ts stx_mtime;
    uint32_t stx_rdev_major;
    uint32_t stx_rdev_minor;
    uint32_t stx_dev_major;
    uint32_t stx_dev_minor;
    uint64_t stx_mnt_id;
    uint32_t stx_dio_mem_align;
    uint32_t stx_dio_offset_align;
    uint64_t __spare3[12];
};
_Static_assert(sizeof(struct qc_statx) == 256, "arm64 struct statx must be 256 bytes");

/* Capture the pathname BEFORE the syscall runs. The AFTER hook must never
 * re-read it: the detector process owns that buffer and can swap a benign
 * path for a sensitive one between entry and exit (or vice versa). */
static void before_statx(hook_fargs5_t *args, void *udata)
{
    long n;
    (void)udata;
    args->local.data[7] = 0;
    if (!targeted()) return;
    n = compat_strncpy_from_user((char *)&args->local,
            (const char __user *)syscall_argn(args, 1), QC_PATH_CAP);
    if (n > 0) args->local.data[7] = 1;
}

static void after_statx(hook_fargs5_t *args, void *udata)
{
    (void)udata;
    void __user *ubuf;
    struct qc_statx st;

    if (!targeted()) return;
    if ((long)args->ret < 0) return;
    ubuf = (void __user *)syscall_argn(args, 4);
    if (!ubuf || !args->local.data[7]) return;
    if (!path_is_sensitive((const char *)&args->local)) return;

    if (qc_copy_from_user(&st, ubuf, sizeof(st))) return;
    /* Present the clean-slot view: zeroed statx plus ENOENT.
     * compat_copy_to_user() returns the byte count on success (0/-errno on
     * failure), so an inverted `if (ret)` check made both branches wrong. */
    memset(&st, 0, sizeof(st));
    if (compat_copy_to_user(ubuf, &st, (int)sizeof(st)) != (int)sizeof(st)) {
        args->ret = (uint64_t)-EFAULT;
        return;
    }
    args->ret = (uint64_t)-ENOENT;
}

/*
 * 4. getdents64 after-hook. Filtering must preserve d_off monotonicity and
 * d_reclen 8-byte alignment. Keep the ORIGINAL d_off of retained entries:
 * renumbering makes readdir() repeat or rewind on the next call.
 */
struct qc_dirent64 {
    uint64_t d_ino;
    int64_t d_off;
    unsigned short d_reclen;
    unsigned char d_type;
    char d_name[];
};

/* BUGFIX: d_name starts at offset 19, NOT sizeof() (24 due to alignment).
 * sizeof() truncated names at 8/16 bytes and missed sensitive substrings
 * beginning after the 9th character. */
#define QC_D_NAME_OFF offsetof(struct qc_dirent64, d_name)
_Static_assert(QC_D_NAME_OFF == 19, "arm64 linux_dirent64 d_name offset must be 19");

static void after_getdents64(hook_fargs3_t *args, void *udata)
{
    (void)udata;
    long ret = (long)args->ret;
    void __user *ubuf;
    unsigned int count;
    char *in = NULL, *out = NULL;
    long pos = 0, opos = 0;
    int dropped = 0;

    if (!targeted()) return;
    if (ret <= 0) return;
    /* syscall_argn() is 0-based: getdents64(fd, dirp, count) -> dirp=1, count=2.
     * Using 0/1 passed the fd as a userspace pointer and made filtering a no-op. */
    ubuf = (void __user *)syscall_argn(args, 1);
    count = (unsigned int)syscall_argn(args, 2);
    if (!ubuf || count == 0) return;

    in = kp_malloc((size_t)ret);
    out = kp_malloc((size_t)ret);
    if (!in || !out) goto done;
    if (qc_copy_from_user(in, ubuf, (unsigned long)ret)) goto done;

    while (pos + (long)QC_D_NAME_OFF <= ret) {
        struct qc_dirent64 *d = (struct qc_dirent64 *)(in + pos);
        unsigned short reclen = d->d_reclen;
        unsigned int namelen;
        char name[256]; /* NAME_MAX is 255; a 127-byte cap missed late substrings */
        int hide;

        if (reclen < QC_D_NAME_OFF || pos + reclen > ret) break;
        namelen = reclen - (unsigned int)QC_D_NAME_OFF;
        if (namelen >= sizeof(name)) namelen = sizeof(name) - 1;
        memcpy(name, d->d_name, namelen);
        name[namelen] = '\0';
        hide = name_is_sensitive(name);
        if (!hide) {
            memcpy(out + opos, in + pos, reclen);
            opos += reclen;
        } else {
            dropped = 1;
        }
        pos += reclen;
    }
    if (!dropped) goto done;
    if (compat_copy_to_user(ubuf, out, (int)opos) != (int)opos) {
        args->ret = (uint64_t)-EFAULT;
        goto done;
    }
    args->ret = (uint64_t)opos;
done:
    if (in) kp_free(in);
    if (out) kp_free(out);
}

/*
 * 5. mountinfo is a seq_file, NOT a getdents64 directory entry.
 * Hook show_mountinfo (2 args: seq_file *, vfsmount *) and skip only the
 * sensitive mount lines. On 4.x arm64 struct vfsmount.mnt_root is at offset 0,
 * and struct path is { vfsmount *, dentry * }, so d_path() works without a
 * full kernel header. If the symbol or d_path is absent, report and skip.
 */
/* ASSUMPTION / documented degradation: 4.x arm64 vfsmount is typically
 * mnt_root@0, mnt_sb@8, mnt_flags@16. CONFIG_GCC_PLUGIN_RANDSTRUCT shuffles
 * struct fields, so mount_is_sensitive() would read a bogus dentry and
 * mountinfo filtering would silently fail. A KPM cannot safely probe the
 * real layout, so this is NOT a guaranteed hide -- see README degradation. */
struct qc_vfsmount { void *mnt_root; void *mnt_sb; int mnt_flags; };
struct qc_path { void *mnt; void *dentry; };

static int mount_is_sensitive(void *mnt)
{
    struct qc_vfsmount *v = (struct qc_vfsmount *)mnt;
    struct qc_path p;
    char buf[256];
    char *r;

    if (!mnt || !qc_d_path || !v->mnt_root) return 0;
    p.mnt = mnt;
    p.dentry = v->mnt_root;
    r = qc_d_path(&p, buf, (int)sizeof(buf));
    if (!r || QC_IS_ERR(r)) return 0;
    return path_is_sensitive(r);
}

static void before_show_mountinfo(hook_fargs2_t *args, void *udata)
{
    (void)udata;
    if (!targeted()) return;
    if (mount_is_sensitive((void *)args->arg1)) {
        args->skip_origin = 1; /* hook_wrap honours skip_origin on chain hooks */
        args->ret = 0;
    }
}

static void install_mountinfo(void)
{
    void *addr = (void *)kallsyms_lookup_name("show_mountinfo");
    if (!addr) {
        pr_warn("qc-hide: show_mountinfo missing; mountinfo filtering skipped\n");
        return;
    }
    if (hook_wrap2(addr, before_show_mountinfo, NULL, NULL) == HOOK_NO_ERR) {
        qc_mountinfo_addr = addr; /* cache: exit must never re-resolve NULL */
        hook_mountinfo_ok = 1;
        pr_info("qc-hide: show_mountinfo chained\n");
    } else {
        pr_warn("qc-hide: show_mountinfo hook failed\n");
    }
}

/*
 * 6. AVC is intentionally NOT implemented here.
 * A blanket args->ret = 0 / skip_origin makes every SELinux check succeed for
 * the target UID, which is both detectable and capable of overriding a
 * fine-grained third-party SELinux hook. AVC/SELinux must be handled by
 * selinux_hook_1.1.6.kpm (clean-policy aware), never by this module.
 */

/* 7. Control plane: "ping", "status", "set_uids <csv>". */
static long qc_control0(const char *args, char *__user out_msg, int outlen)
{
    const char *p = args ? args : "";
    char reply[192];
    int n;

    if (!strcmp(p, "ping")) {
        snprintf(reply, sizeof(reply), "qc-hide alive uids=%d", qc_uid_count);
    } else if (!strcmp(p, "status")) {
        snprintf(reply, sizeof(reply),
                 "uids=%d statx=%d getdents=%d compat_statx=%d compat_getdents=%d "
                 "mountinfo=%d avc=off(external)%s",
                 qc_uid_count, hook_statx_ok, hook_getdents_ok,
                 hook_compat_statx_ok, hook_compat_getdents_ok,
                 hook_mountinfo_ok,
                 qc_uid_overflow ? " WARN:uids truncated to 8" : "");
    } else if (!strncmp(p, "set_uids ", 9)) {
        qc_uid_count = 0;
        qc_uid_overflow = 0;
        parse_uid_args(p + 9);
        qc_enabled = qc_uid_count > 0;
        snprintf(reply, sizeof(reply), "uids=%d%s", qc_uid_count,
                 qc_uid_overflow ? " WARN:max 8 uids, extras ignored" : "");
    } else {
        snprintf(reply, sizeof(reply), "unknown ctl");
    }
    n = (int)strlen(reply) + 1;
    if (n > outlen) n = outlen;
    if (n > 0) compat_copy_to_user(out_msg, reply, n);
    return 0;
}

static long qc_init(const char *args, const char *event, void *reserved)
{
    (void)reserved;
    unsigned int major, minor;
    hook_err_t err;

    pr_info("qc-hide: init event=%s args=%s\n",
            event ? event : "", args ? args : "");

    if (resolve_helpers()) return -1; /* fail-closed: no partial hooks */

    qc_uid_overflow = 0;
    parse_uid_args(args);
    qc_enabled = qc_uid_count > 0;
    if (qc_uid_overflow)
        pr_warn("qc-hide: more than %d UIDs supplied; only first %d installed\n",
                QC_MAX_UIDS, qc_uid_count);
    if (!qc_enabled) {
        pr_err("qc-hide: no target UID supplied; hooks not installed\n");
        return -1;
    }

    major = kver >> 16;
    minor = (kver >> 8) & 0xff;
    if (major > 4 || (major == 4 && minor >= 11)) {
        err = hook_syscalln(__NR_statx, 5, before_statx, after_statx, NULL);
        if (err == HOOK_NO_ERR) hook_statx_ok = 1;
        else pr_warn("qc-hide: statx hook failed %d\n", err);
    } else {
        pr_info("qc-hide: kernel < 4.11, statx hook skipped\n");
    }

    err = hook_syscalln(__NR_getdents64, 3, NULL, after_getdents64, NULL);
    if (err == HOOK_NO_ERR) hook_getdents_ok = 1;
    else pr_warn("qc-hide: getdents64 hook failed %d\n", err);

    /* 32-bit detectors use DIFFERENT syscall numbers. Install unconditionally:
     * a kernel without CONFIG_COMPAT simply returns an error here, which is
     * non-fatal. Current KP does export has_config_compat, but the stub header
     * does not declare it; avoid taking that dependency here. */
    err = hook_compat_syscalln(QC_COMPAT_GETDENTS64, 3, NULL, after_getdents64, NULL);
    if (err == HOOK_NO_ERR) hook_compat_getdents_ok = 1;
    else pr_warn("qc-hide: compat getdents64 hook failed %d (no CONFIG_COMPAT?)\n", err);
    if (major > 4 || (major == 4 && minor >= 11)) {
        err = hook_compat_syscalln(QC_COMPAT_STATX, 5, before_statx, after_statx, NULL);
        if (err == HOOK_NO_ERR) hook_compat_statx_ok = 1;
        else pr_warn("qc-hide: compat statx hook failed %d\n", err);
    }

    install_mountinfo();
    /* AVC intentionally omitted: handled by third-party selinux_hook only. */
    pr_info("qc-hide: ready statx=%d getdents=%d compat_statx=%d compat_getdents=%d "
            "mountinfo=%d avc=off(external)\n",
            hook_statx_ok, hook_getdents_ok, hook_compat_statx_ok,
            hook_compat_getdents_ok, hook_mountinfo_ok);
    return 0;
}

static long qc_exit(void *reserved)
{
    (void)reserved;
    /* Each hook has its OWN success flag: native failure must never suppress
     * compat unhook (dangling callback after module page is freed = oops). */
    if (hook_statx_ok) unhook_syscalln(__NR_statx, before_statx, after_statx);
    if (hook_compat_statx_ok)
        unhook_compat_syscalln(QC_COMPAT_STATX, before_statx, after_statx);
    if (hook_getdents_ok) unhook_syscalln(__NR_getdents64, NULL, after_getdents64);
    if (hook_compat_getdents_ok)
        unhook_compat_syscalln(QC_COMPAT_GETDENTS64, NULL, after_getdents64);
    if (hook_mountinfo_ok && qc_mountinfo_addr)
        hook_unwrap(qc_mountinfo_addr, before_show_mountinfo, NULL);
    qc_mountinfo_addr = NULL;
    qc_enabled = 0;
    pr_info("qc-hide: exit, all hooks unwrapped\n");
    return 0;
}

KPM_INIT(qc_init);
KPM_CTL0(qc_control0);
KPM_EXIT(qc_exit);
