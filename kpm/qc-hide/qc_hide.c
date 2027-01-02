/* SPDX-License-Identifier: GPL-2.0-only */
/*
 * qc-hide 0.5.0 - per-UID kernel-visible view fusion for 4.x-6.x kernels.
 *
 * Bare-metal ARM64 ELF loaded by KernelPatch. Only KernelPatch-exported APIs
 * and symbols resolved through kallsyms_lookup_name() may be used here.
 * Do NOT include a real kernel source tree header.
 *
 * 0.5.0 scope (see QingcheNG-v1.0.48-全面加强方案与报告.md):
 *   - maps/smaps/numa_maps: render-then-trim on show_map/show_smap/show_numa_map
 *   - /proc/net/unix: render-then-trim on unix_seq_show
 *   - process face: get_task_cmdline / proc_task_name / proc_pid_status,
 *     /proc/<pid>/exe and /proc/<pid>/map_files readlink filtering
 *   - filename_lookup after-hook (chdir/inotify/truncate/chmod/... path lookup)
 *   - mount consistency: text marker scan + dentry_path_raw fallback +
 *     stock-ancestor protection + isolated UID forced filtering, atomic install
 *   - /proc/kallsyms, /proc/modules, /proc/cmdline, /proc/config.gz filtering
 *   - xattr: security.selinux / security.capability / trusted.* + vfs_listxattr
 *   - AVC audit tsid spoof (slow_avc_audit), uts_spoof (set_uname)
 *   - no debug surface: no vf_debug, no debug commands, no pr_info on load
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
#include <linux/sched.h>
#include <asm/current.h>
#include <syscall.h>
#include <kputils.h>
#include <stddef.h>
#include <uapi/asm-generic/unistd.h>

KPM_NAME("qc-hide");
KPM_VERSION("0.5.1");
KPM_LICENSE("GPL v2");
KPM_AUTHOR("qingcheng");
KPM_DESCRIPTION("per-UID path/stat/open/access/mounts/maps/unix/pid/readlink/xattr view fusion (4.x-6.x)");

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
#ifndef ENOMEM
#define ENOMEM 12
#endif
#ifndef EIO
#define EIO 5
#endif
#ifndef EINVAL
#define EINVAL 22
#endif

/* ARM EABI compat numbers, NOT the generic arm64 numbers.
 * AArch32 __NR_getdents64 = 217; 220 is __NR_madvise (KernelPatch unistd32.h).
 * compat openat (322) is intentionally NOT hooked. */
#define QC_COMPAT_GETDENTS64 217
#define QC_COMPAT_STATX    397

#ifndef __NR_getdents64
#define __NR_getdents64 61
#endif
#ifndef __NR_statx
#define __NR_statx 291
#endif

/* Owner-tagged slots: fargs->local is shared by the whole hook chain, so each
 * hook pair passes state through private udata slots indexed by `current`. */
#define QC_PATH_CAP 56
#define QC_SLOT_NR 32
#define QC_SLOT_MASK (QC_SLOT_NR - 1)

#define QC_MAX_UIDS 64
#define QC_MAX_WL_UIDS 32
#define QC_IS_ERR(p) ((unsigned long)(p) >= (unsigned long)-4096UL)

struct vf_path_slot {
    const void *owner; /* `current`; a task cannot run two statx calls at once */
    int valid;
    char path[QC_PATH_CAP];
};

static struct vf_path_slot vf_statx_slots[QC_SLOT_NR];

/* Render-then-trim handoff: start offset of the seq_file item being rendered. */
struct vf_trim_slot {
    const void *owner;
    unsigned long start;
    int valid;
};

static struct vf_trim_slot vf_trim_slots[QC_SLOT_NR];

/* First four fields of struct seq_file are stable across 4.x-6.x:
 * buf, size, from, count (see include/linux/seq_file.h). */
struct vf_seq_head {
    char *buf;
    unsigned long size;
    unsigned long from;
    unsigned long count;
};

static uid_t vf_uids[QC_MAX_UIDS];
static int vf_uid_count;
static int vf_uid_overflow; /* more than QC_MAX_UIDS tokens were supplied */
static uid_t vf_wl_uids[QC_MAX_WL_UIDS];
static int vf_wl_count;
static int vf_hide_all; /* 1 = hide all UID>=10000 except whitelist */
static int vf_enabled;

/* Hook status exposed through KPM_CTL0 "status". */
static int hook_statx_ok;
static int hook_getdents_ok;
static int hook_compat_statx_ok;
static int hook_compat_getdents_ok;
static int hook_mountinfo_ok;
static void *vf_mountinfo_addr;
static int hook_mounts_ok;
static void *vf_mounts_addr;
static int hook_vfsstat_ok;
static void *vf_vfsstat_addr;
static int hook_getattr_ok;
static int hook_open_ok;
static int hook_faccessat_ok;
static int hook_statfs_ok;
static int hook_readlink_ok;
static int hook_xattr_ok;
static int hook_listxattr_ok;
static int hook_seqpath_ok;
static int hook_filename_ok;
static int hook_maps_ok;
static int hook_unix_ok;
static int hook_pid_ok;
static int hook_kallsyms_ok;
static int hook_modules_ok;
static int hook_config_ok;
static int hook_cmdline_ok;
static void *vf_getattr_addr;
static void *vf_open_addr;
static void *vf_faccessat_addr;
static void *vf_statfs_addr;
static void *vf_readlink_addr;
static unsigned long vf_xattr_addr;
static void *vf_listxattr_addr;
static void *vf_seqpath_addr;
static void *vf_filename_addr;
static void *vf_show_map_addr;
static void *vf_show_smap_addr;
static void *vf_show_numa_addr;
static void *vf_unix_show_addr;
static void *vf_cmdline_fn_addr;
static void *vf_task_name_addr;
static void *vf_status_fn_addr;
static void *vf_kallsyms_show_addr;
static void *vf_modules_show_addr;
static void *vf_config_read_addr;
static void *vf_cmdline_show_addr;

/* AVC audit tsid spoof. */
static int hook_avc_ok;
static int vf_avc_enabled;
static void *vf_avc_addr;
static unsigned int vf_avc_su_sid;
static unsigned int vf_avc_ksu_sid;
static unsigned int vf_avc_kp_sid;
static unsigned int vf_avc_magisk_sid;
static unsigned int vf_avc_priv_sid;

/* uts_spoof state. */
static int vf_uts_resolved;
static int vf_uname_on;
static void *vf_uts_ns;
static void *vf_uts_sem;
static int vf_uts_name_off = 4;
static char vf_uts_orig_release[65];
static char vf_uts_orig_version[65];

/* pid -> task lookup helpers for /proc/<pid>/exe readlink filtering. */
typedef void *(*vf_find_pid_ns_t)(int nr, void *ns);
typedef void *(*vf_pid_task_t)(void *pid, int type);
static vf_find_pid_ns_t vf_find_pid_ns;
static vf_pid_task_t vf_pid_task;
static void *vf_init_pid_ns;

/* Allocation/copy failures must be visible: they otherwise leave sensitive
 * directory entries untouched while hook bits stay green. */
static int vf_filter_error;

static long vf_exit(void *reserved); /* rollback from vf_init needs this */

/*
 * 1. AUTO-RESOLUTION
 * KernelPatch exports compat_copy_to_user / compat_strncpy_from_user but does
 * NOT export compat_copy_from_user. Resolve the real kernel copy_from_user at
 * init time via kallsyms_lookup_name(). Fail closed: no hook is installed.
 */
typedef unsigned long (*vf_copy_from_user_t)(void *, const void __user *, unsigned long);
static vf_copy_from_user_t vf_copy_from_user;

typedef char *(*vf_d_path_t)(const void *, char *, int);
static vf_d_path_t vf_d_path;

typedef char *(*vf_dentry_path_raw_t)(void *dentry, char *buf, int buflen);
static vf_dentry_path_raw_t vf_dentry_path_raw;

typedef int (*vf_secctx_to_secid_t)(const char *secdata, unsigned int seclen, unsigned int *secid);
static vf_secctx_to_secid_t vf_secctx_to_secid;

typedef void (*vf_down_write_t)(void *sem);
typedef void (*vf_up_write_t)(void *sem);
static vf_down_write_t vf_down_write;
static vf_up_write_t vf_up_write;

static int resolve_helpers(void)
{
    {
        /* 4.19 arm64 exports __arch_copy_from_user instead of copy_from_user. */
        static const char *cfu_names[] = {
            "copy_from_user", "_copy_from_user",
            "__arch_copy_from_user", "raw_copy_from_user"
        };
        unsigned int i;
        for (i = 0; i < sizeof(cfu_names) / sizeof(cfu_names[0]) && !vf_copy_from_user; i++)
            vf_copy_from_user = (vf_copy_from_user_t)kallsyms_lookup_name(cfu_names[i]);
    }
    if (!vf_copy_from_user) {
        pr_err("qc-hide: copy_from_user unresolved\n");
        return -1;
    }
    vf_d_path = (vf_d_path_t)kallsyms_lookup_name("d_path");
    vf_dentry_path_raw = (vf_dentry_path_raw_t)kallsyms_lookup_name("dentry_path_raw");
    vf_secctx_to_secid = (vf_secctx_to_secid_t)kallsyms_lookup_name("security_secctx_to_secid");
    vf_down_write = (vf_down_write_t)kallsyms_lookup_name("down_write");
    vf_up_write = (vf_up_write_t)kallsyms_lookup_name("up_write");
    return 0;
}

/* 2. UID GATE: only the target UID(s), never system-wide. */
/** Parse CSV UIDs into `out`; @return -1 on any malformed token (caller must not publish). */
static int parse_uid_args_to(const char *args, uid_t *out, int max, int *cnt, int *ovf)
{
    const char *p;
    *cnt = 0;
    *ovf = 0;
    if (!args) return 0;
    p = args;
    while (*p) {
        unsigned long v = 0;
        int any = 0;
        int bad = 0;
        while (*p == ',' || *p == ' ' || *p == '\t' || *p == ';') p++;
        if (!*p) break;
        if (*p < '0' || *p > '9') {
            /* Reject the whole update instead of silently clearing the UID gate. */
            while (*p && *p != ',' && *p != ' ' && *p != '\t' && *p != ';') p++;
            return -1;
        }
        while (*p >= '0' && *p <= '9') {
            unsigned long digit = (unsigned long)(*p - '0');
            if (v > (~0UL - digit) / 10UL) { bad = 1; break; }
            v = v * 10UL + digit;
            p++;
            any = 1;
        }
        if (*p && *p != ',' && *p != ' ' && *p != '\t' && *p != ';') {
            /* "1000abc" must never be accepted as UID 1000: reject the whole update. */
            while (*p && *p != ',' && *p != ' ' && *p != '\t' && *p != ';') p++;
            return -1;
        }
        if (bad || v > (unsigned long)(uid_t)-1) {
            *ovf = 1; /* a wrapped token could alias UID 0; never install it */
        } else if (any) {
            if (*cnt < max) out[(*cnt)++] = (uid_t)v;
            else *ovf = 1;
        }
        while (*p && *p != ',' && *p != ' ' && *p != '\t' && *p != ';') p++;
    }
    return 0;
}

static int parse_uid_args(const char *args)
{
    return parse_uid_args_to(args, vf_uids, QC_MAX_UIDS, &vf_uid_count, &vf_uid_overflow);
}

static int vf_wl_contains(uid_t u)
{
    int i;
    for (i = 0; i < vf_wl_count; i++)
        if (vf_wl_uids[i] == u) return 1;
    return 0;
}

/* Isolated processes (AID_ISOLATED_START..AID_ISOLATED_END) are filtered
 * unconditionally: they have no user data and are the typical probe sandbox. */
static int vf_uid_isolated(uid_t u)
{
    return (u >= 90000 && u <= 98999) || (u >= 99000 && u <= 99999);
}

static int targeted(void)
{
    uid_t u;
    int i;
    u = current_uid();
    if (vf_uid_isolated(u)) return 1;
    if (!vf_enabled) return 0;
    if (vf_hide_all) {
        if (u < 10000) return 0;
        if (vf_wl_contains(u)) return 0;
        return 1;
    }
    if (!vf_uid_count) return 0;
    for (i = 0; i < vf_uid_count; i++)
        if (vf_uids[i] == u) return 1;
    return 0;
}

static const char *vf_hidden_paths[] = {
    "/data/adb", /* covers modules/lspd/zygisksu/ksu/ap/magisk/fp/kpm/qingcheng */
    "/data/local/tmp/qc-fuse",
    "/data/local/tmp/ksud",
    "/data/local/tmp/ksu",
    "/data/local/tmp/susfs",
    "/data/local/tmp/qc-",
    "/data/local/tmp/apd",
    "/data/local/tmp/magisk",
    "/data/local/tmp/su",
    "/dev/qc-",
    "/sys/module/kernelsu",
    "/sys/module/kpatch",
    "/sys/kernel/kpatch",
    "/system/bin/kp",
    "/system/bin/kpatch",
    "/system/bin/su",
    "/system/xbin/su",
    "/sbin/su",
    "/su/bin/su",
    "/debug_ramdisk/su",
    "/vendor/bin/su",
    "/apex/com.android.runtime/bin/su",
    NULL
};
static const char *vf_hidden_names[] = {
    "kpimg", "kernelsu", "magisk", "apatch", "qc-fuse", "ksud", "susfs",
    "kpatch", "zygisk", "shamiko", "lsposed", "susfsd", "kpm", "qcapd",
    "qcsud", "qc-hide", "qingcheng", NULL
};

/* Text markers scanned in rendered proc output (mounts, unix, maps, cmdline).
 * Keep them long enough to avoid false positives on ordinary app paths. */
static const char *vf_text_markers[] = {
    "/data/adb", "kernelsu", "magisk", "zygisk", "lsposed", "shamiko",
    "susfs", "kpatch", "ksud", "qcapd", "qcsud", "qingcheng", "qc-hide",
    "kpimg", "/dev/qc-", "/data/local/tmp/qc-", "/debug_ramdisk", "apatch",
    "/system/bin/kp", "kpm", NULL
};

/* Symbol/module markers for /proc/kallsyms and /proc/modules. */
static const char *vf_sym_markers[] = {
    "qc_", "vf_", "kpatch", "kpm", "kernelsu", "susfs", "qingcheng", NULL
};
static const char *vf_mod_markers[] = {
    "kpatch", "kernelsu", "susfs", "kpm", "qc_", "qingcheng", "apatch", NULL
};

/* KernelPatch su / root daemon comm names hidden from the process face. */
static const char *vf_daemon_comms[] = {
    "ksud", "magiskd", "susfsd", "qcapd", "qcsud", "kpatch", "apd", "kp", "su", NULL
};

/* Stock mount roots that must never be hidden by the subtree fallback. */
static const char *vf_stock_roots[] = {
    "/", "/system", "/system_ext", "/vendor", "/product", "/odm", "/data",
    "/mnt", "/storage", "/dev", "/proc", "/sys", "/apex", "/metadata",
    "/cache", "/system_dlkm", "/vendor_dlkm", "/odm_dlkm", NULL
};

/* Normalize a kernel path for matching: drop trailing " (deleted)", collapse
 * duplicate slashes, strip trailing slash (except "/"). Returns length. */
static size_t vf_norm_path(const char *in, char *out, size_t cap)
{
    size_t o = 0;
    const char *p = in;
    if (!in || !cap) return 0;
    if ((unsigned long)in < 0xffff000000000000UL) return 0;
    while (*p && o + 1 < cap) {
        char c = *p++;
        if (c == '/' && o > 0 && out[o - 1] == '/') continue;
        out[o++] = c;
    }
    out[o] = 0;
    /* strip " (deleted)" suffix */
    if (o > 10) {
        char *tail = out + o - 10;
        if (!strcmp(tail, " (deleted)")) { out[o - 10] = 0; o -= 10; }
    }
    while (o > 1 && out[o - 1] == '/') out[--o] = 0;
    return o;
}

static int path_is_sensitive(const char *p)
{
    int i;
    char norm[256];
    const char *q;
    if (!p || !*p) return 0;
    if (!vf_norm_path(p, norm, sizeof(norm))) return 0;
    q = norm;
    for (i = 0; vf_hidden_paths[i]; i++) {
        const char *h = vf_hidden_paths[i];
        size_t n = strlen(h);
        if (!strncmp(q, h, n) && (q[n] == 0 || q[n] == '/' || h[n - 1] == '-')) return 1;
    }
    return 0;
}

static int name_is_sensitive(const char *name)
{
    int i;
    for (i = 0; vf_hidden_names[i]; i++)
        if (strstr(name, vf_hidden_names[i])) return 1;
    return 0;
}

/* Case-insensitive substring search bounded by len. */
static int vf_contains_ci(const char *hay, unsigned long len, const char *needle)
{
    unsigned long n = 0, i, j;
    if (!hay || !needle) return 0;
    while (needle[n]) n++;
    if (!n || len < n) return 0;
    for (i = 0; i + n <= len; i++) {
        for (j = 0; j < n; j++) {
            char a = hay[i + j], b = needle[j];
            if (a >= 'A' && a <= 'Z') a = (char)(a - 'A' + 'a');
            if (b >= 'A' && b <= 'Z') b = (char)(b - 'A' + 'a');
            if (a != b) break;
        }
        if (j == n) return 1;
    }
    return 0;
}

static int vf_text_has_marker(const char *buf, unsigned long len, const char **markers)
{
    int i;
    for (i = 0; markers[i]; i++)
        if (vf_contains_ci(buf, len, markers[i])) return 1;
    return 0;
}

static int vf_stock_ancestor(const char *path)
{
    int i;
    if (!path || !*path) return 0;
    for (i = 0; vf_stock_roots[i]; i++)
        if (!strcmp(path, vf_stock_roots[i])) return 1;
    return 0;
}

static int vf_comm_is_daemon(const struct task_struct *t)
{
    int i;
    const char *c;
    if (!t) return 0;
    c = get_task_comm((struct task_struct *)t);
    if (!c || !*c) return 0;
    for (i = 0; vf_daemon_comms[i]; i++)
        if (!strcmp(c, vf_daemon_comms[i])) return 1;
    return 0;
}

/* Render-then-trim helpers: before hook records m->count, after hook scans the
 * newly rendered bytes and rolls m->count back to the start on a marker hit. */
static struct vf_trim_slot *vf_trim_acquire(void)
{
    unsigned int i, base = (unsigned int)(((unsigned long)current >> 4) & QC_SLOT_MASK);
    for (i = 0; i < QC_SLOT_NR; i++) {
        struct vf_trim_slot *s = &vf_trim_slots[(base + i) & QC_SLOT_MASK];
        if (s->valid && s->owner != current) continue;
        s->owner = current;
        s->valid = 1;
        return s;
    }
    return NULL;
}

static struct vf_trim_slot *vf_trim_take(void)
{
    unsigned int i, base = (unsigned int)(((unsigned long)current >> 4) & QC_SLOT_MASK);
    for (i = 0; i < QC_SLOT_NR; i++) {
        struct vf_trim_slot *s = &vf_trim_slots[(base + i) & QC_SLOT_MASK];
        if (s->valid && s->owner == current) return s;
    }
    return NULL;
}

static void vf_trim_before(void *m)
{
    struct vf_seq_head *q;
    struct vf_trim_slot *s;
    if (!m) return;
    q = (struct vf_seq_head *)m;
    s = vf_trim_acquire();
    if (!s) return;
    s->start = ((volatile struct vf_seq_head *)m)->count;
    (void)q;
}

/* @return 1 if the newly rendered item was trimmed. */
static int vf_trim_after(void *m, const char **markers)
{
    struct vf_trim_slot *s;
    struct vf_seq_head *q;
    unsigned long start, count, size;
    if (!m) return 0;
    s = vf_trim_take();
    if (!s) return 0;
    start = s->start;
    s->valid = 0;
    s->owner = 0;
    if (!targeted()) return 0;
    q = (struct vf_seq_head *)m;
    count = ((volatile struct vf_seq_head *)m)->count;
    size = ((volatile struct vf_seq_head *)m)->size;
    if (count <= start || count > size) return 0; /* overflowed: let seq retry */
    if (!vf_text_has_marker(q->buf + start, count - start, markers)) return 0;
    ((volatile struct vf_seq_head *)m)->count = start;
    return 1;
}

/*
 * 3. statx after-hook. struct statx on arm64 is exactly 256 bytes.
 */
struct vf_statx_ts { int64_t tv_sec; uint32_t tv_nsec; int32_t __pad; };
struct vf_statx {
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
    struct vf_statx_ts stx_atime;
    struct vf_statx_ts stx_btime;
    struct vf_statx_ts stx_ctime;
    struct vf_statx_ts stx_mtime;
    uint32_t stx_rdev_major;
    uint32_t stx_rdev_minor;
    uint32_t stx_dev_major;
    uint32_t stx_dev_minor;
    uint64_t stx_mnt_id;
    uint32_t stx_dio_mem_align;
    uint32_t stx_dio_offset_align;
    uint64_t __spare3[12];
};
_Static_assert(sizeof(struct vf_statx) == 256, "arm64 struct statx must be 256 bytes");

/* Capture the pathname BEFORE the syscall runs. The AFTER hook must never
 * re-read it: the detector process owns that buffer and can swap a benign
 * path for a sensitive one between entry and exit (or vice versa). */
static void before_statx(hook_fargs5_t *args, void *udata)
{
    struct vf_path_slot *slots = (struct vf_path_slot *)udata;
    unsigned int i, base;
    if (!slots || !targeted()) return;
    base = (unsigned int)(((unsigned long)current >> 4) & QC_SLOT_MASK);
    for (i = 0; i < QC_SLOT_NR; i++) {
        struct vf_path_slot *s = &slots[(base + i) & QC_SLOT_MASK];
        long n;
        if (s->valid && s->owner != current) continue;
        s->owner = current;
        s->path[0] = 0;
        n = compat_strncpy_from_user(s->path,
                (const char __user *)syscall_argn(args, 1), QC_PATH_CAP);
        s->path[QC_PATH_CAP - 1] = 0;
        s->valid = n > 0;
        if (!s->valid) s->owner = 0;
        return;
    }
}

static void after_statx(hook_fargs5_t *args, void *udata)
{
    struct vf_path_slot *slots = (struct vf_path_slot *)udata;
    char path[QC_PATH_CAP];
    unsigned int i, base;
    int found = 0;
    void __user *ubuf;
    struct vf_statx st;

    if (!slots || !targeted()) return;
    if ((long)args->ret < 0) return;
    ubuf = (void __user *)syscall_argn(args, 4);
    if (!ubuf) return;
    base = (unsigned int)(((unsigned long)current >> 4) & QC_SLOT_MASK);
    for (i = 0; i < QC_SLOT_NR; i++) {
        struct vf_path_slot *s = &slots[(base + i) & QC_SLOT_MASK];
        if (!s->valid || s->owner != current) continue;
        memcpy(path, s->path, QC_PATH_CAP);
        s->valid = 0;
        s->owner = 0;
        found = 1;
        break;
    }
    if (!found) return;
    if (!path_is_sensitive(path)) return;

    if (vf_copy_from_user(&st, ubuf, sizeof(st))) return;
    memset(&st, 0, sizeof(st));
    if (compat_copy_to_user(ubuf, &st, (int)sizeof(st)) != (int)sizeof(st)) {
        args->ret = (uint64_t)-EFAULT;
        return;
    }
    args->ret = (uint64_t)-ENOENT;
}

/*
 * 4. getdents64 after-hook. Filtering must preserve d_off monotonicity and
 * d_reclen 8-byte alignment. Keep the ORIGINAL d_off of retained entries.
 */
struct vf_dirent64 {
    uint64_t d_ino;
    int64_t d_off;
    unsigned short d_reclen;
    unsigned char d_type;
    char d_name[];
};
#define QC_D_NAME_OFF offsetof(struct vf_dirent64, d_name)
_Static_assert(QC_D_NAME_OFF == 19, "arm64 linux_dirent64 d_name offset must be 19");

static void after_getdents64(hook_fargs3_t *args, void *udata)
{
    (void)udata;
    long ret = (long)args->ret;
    void __user *ubuf;
    unsigned int count;
    long pos = 0, opos = 0;
    int dropped = 0;
    struct vf_dirent64 hdr;
    char tmp[256];

    if (!targeted()) return;
    if (ret <= 0) return;
    ubuf = (void __user *)syscall_argn(args, 1);
    count = (unsigned int)syscall_argn(args, 2);
    if (!ubuf || count == 0) return;
    if ((unsigned long)ret > (unsigned long)count) ret = (long)count;
    if (ret > 0x7FFFFFFFL) ret = 0x7FFFFFFFL;
    if (ret < (long)QC_D_NAME_OFF) return;

    while (pos + (long)QC_D_NAME_OFF <= ret) {
        unsigned short reclen;
        unsigned int namelen;

        if (vf_copy_from_user(&hdr, (const char __user *)ubuf + pos, QC_D_NAME_OFF)) {
            vf_filter_error++;
            args->ret = (uint64_t)-EFAULT;
            return;
        }
        reclen = hdr.d_reclen;
        if (reclen < QC_D_NAME_OFF || pos + (long)reclen > ret) break;
        namelen = reclen - (unsigned int)QC_D_NAME_OFF;
        if (namelen >= sizeof(tmp)) namelen = sizeof(tmp) - 1;
        if (vf_copy_from_user(tmp, (const char __user *)ubuf + pos + QC_D_NAME_OFF, namelen)) {
            vf_filter_error++;
            args->ret = (uint64_t)-EFAULT;
            return;
        }
        tmp[namelen] = '\0';
        if (name_is_sensitive(tmp)) {
            dropped = 1;
        } else {
            unsigned int moved = 0;
            while (opos != pos && moved < reclen) {
                unsigned int chunk = reclen - moved;
                if (chunk > sizeof(tmp)) chunk = sizeof(tmp);
                if (vf_copy_from_user(tmp, (const char __user *)ubuf + pos + moved, chunk) ||
                    compat_copy_to_user((char __user *)ubuf + opos + moved, tmp, (int)chunk) != (int)chunk) {
                    vf_filter_error++;
                    args->ret = (uint64_t)-EFAULT;
                    return;
                }
                moved += chunk;
            }
            opos += reclen;
        }
        pos += reclen;
    }
    if (!dropped) return;
    if (opos == 0) {
        unsigned short rl;
        unsigned int off;

        if (vf_copy_from_user(&hdr, ubuf, QC_D_NAME_OFF)) {
            vf_filter_error++;
            args->ret = (uint64_t)-EFAULT;
            return;
        }
        rl = hdr.d_reclen;
        if (rl < QC_D_NAME_OFF || rl > ret) {
            vf_filter_error++;
            args->ret = (uint64_t)-EIO;
            return;
        }
        hdr.d_ino = 0;
        hdr.d_type = 0; /* DT_UNKNOWN */
        if (compat_copy_to_user(ubuf, &hdr, (int)QC_D_NAME_OFF) != (int)QC_D_NAME_OFF) {
            vf_filter_error++;
            args->ret = (uint64_t)-EFAULT;
            return;
        }
        memset(tmp, 0, sizeof(tmp));
        tmp[0] = '.';
        tmp[1] = '\0';
        for (off = 0; off < (unsigned int)rl - QC_D_NAME_OFF; ) {
            unsigned int chunk = (unsigned int)rl - QC_D_NAME_OFF - off;
            if (chunk > sizeof(tmp)) chunk = sizeof(tmp);
            if (compat_copy_to_user((char __user *)ubuf + QC_D_NAME_OFF + off, tmp, (int)chunk) != (int)chunk) {
                vf_filter_error++;
                args->ret = (uint64_t)-EFAULT;
                return;
            }
            memset(tmp, 0, chunk);
            off += chunk;
        }
        opos = rl;
    }
    args->ret = (uint64_t)opos;
}

/*
 * 5. Mount view fusion: show_mountinfo / show_vfsmnt / show_vfsstat.
 * Render the whole record, then trim it when (a) the rendered text contains a
 * sensitive marker (covers overlayfs lowerdir=...) or (b) the mount root
 * dentry path is sensitive and not a stock ancestor. All three hooks are
 * installed atomically: a partial set would create cross-file differentials.
 *
 * ASSUMPTION / documented degradation: 4.x-6.x arm64 vfsmount is typically
 * mnt_root@0, mnt_sb@8, mnt_flags@16. CONFIG_GCC_PLUGIN_RANDSTRUCT shuffles
 * struct fields, so the fallback would read a bogus dentry; the text marker
 * scan still works and mountinfo filtering does not silently rely on it alone.
 */
struct vf_vfsmount { void *mnt_root; void *mnt_sb; int mnt_flags; };
struct vf_path { void *mnt; void *dentry; };

static int mount_is_sensitive(void *mnt)
{
    struct vf_vfsmount *v = (struct vf_vfsmount *)mnt;
    struct vf_path p;
    char buf[256];
    char norm[256];
    char *r;

    if (!mnt || !vf_d_path || !v->mnt_root) return 0;
    p.mnt = mnt;
    p.dentry = v->mnt_root;
    r = vf_d_path(&p, buf, (int)sizeof(buf));
    if (!r || QC_IS_ERR(r)) return 0;
    if (!vf_norm_path(r, norm, sizeof(norm))) return 0;
    if (vf_stock_ancestor(norm)) return 0;
    return path_is_sensitive(norm);
}

/* The mount hooks need the pre-render offset for the dentry fallback too, so
 * they use a dedicated before/after pair that keeps the slot until both checks
 * have run. */
static void before_mount_show2(hook_fargs2_t *args, void *udata)
{
    (void)udata;
    if (!targeted()) return;
    vf_trim_before((void *)args->arg0);
}

static void after_mount_show2(hook_fargs2_t *args, void *udata)
{
    (void)udata;
    void *m = (void *)args->arg0;
    struct vf_trim_slot *s;
    struct vf_seq_head *q;
    unsigned long start, count, size;
    int trim = 0;

    if (!m || !targeted()) return;
    s = vf_trim_take();
    if (!s) return;
    start = s->start;
    s->valid = 0;
    s->owner = 0;
    q = (struct vf_seq_head *)m;
    count = ((volatile struct vf_seq_head *)m)->count;
    size = ((volatile struct vf_seq_head *)m)->size;
    if (count <= start || count > size) return; /* overflowed: let seq retry */
    if (vf_text_has_marker(q->buf + start, count - start, vf_text_markers)) trim = 1;
    else if (mount_is_sensitive((void *)args->arg1)) trim = 1;
    if (trim) ((volatile struct vf_seq_head *)m)->count = start;
}

static int install_mount_hooks(void)
{
    void *mi = (void *)kallsyms_lookup_name("show_mountinfo");
    void *mn = (void *)kallsyms_lookup_name("show_vfsmnt");
    void *vs = (void *)kallsyms_lookup_name("show_vfsstat");
    int ok_mi = 0, ok_mn = 0, ok_vs = 0;

    if (mi && hook_wrap2(mi, before_mount_show2, after_mount_show2, NULL) == HOOK_NO_ERR) {
        vf_mountinfo_addr = mi;
        ok_mi = 1;
    }
    if (mn && hook_wrap2(mn, before_mount_show2, after_mount_show2, NULL) == HOOK_NO_ERR) {
        vf_mounts_addr = mn;
        ok_mn = 1;
    }
    if (vs && hook_wrap2(vs, before_mount_show2, after_mount_show2, NULL) == HOOK_NO_ERR) {
        vf_vfsstat_addr = vs;
        ok_vs = 1;
    }
    if (ok_mi && ok_mn && ok_vs) {
        hook_mountinfo_ok = 1;
        hook_mounts_ok = 1;
        hook_vfsstat_ok = 1;
        return 0;
    }
    /* Atomic: a partial mount filter would show different views per file. */
    if (ok_mi) hook_unwrap(mi, before_mount_show2, after_mount_show2);
    if (ok_mn) hook_unwrap(mn, before_mount_show2, after_mount_show2);
    if (ok_vs) hook_unwrap(vs, before_mount_show2, after_mount_show2);
    vf_mountinfo_addr = vf_mounts_addr = vf_vfsstat_addr = NULL;
    return 1;
}

/*
 * 5b. Path-level view fusion (P0: fstatat / open / access / statfs / lookup).
 */
struct vf_filename {
    const char *name;
};

#define QC_LONG_PATH 256

/* Match anywhere: /proc/self/root/data/adb and dirfd-relative probes must not
 * slip past a prefix-only test. Boundary-aware to avoid /data/adbfoo false positives. */
static int kpath_is_sensitive_any(const char *p)
{
    int i;
    char norm[256];
    if (!p || !*p) return 0;
    if (!vf_norm_path(p, norm, sizeof(norm))) return 0;
    p = norm;
    for (i = 0; vf_hidden_paths[i]; i++) {
        const char *h = vf_hidden_paths[i];
        const char *q = p;
        size_t n = strlen(h);
        if (!n) continue;
        while ((q = strstr(q, h)) != NULL) {
            char prev = (q == p) ? '/' : q[-1];
            char next = q[n];
            int prefix_ok = (q == p) || prev == '/' || prev == 0;
            int suffix_ok = (next == 0 || next == '/' || h[n - 1] == '-');
            if (prefix_ok && suffix_ok) return 1;
            q++;
        }
    }
    return 0;
}

static int path_arg_is_sensitive(void *arg)
{
    char buf[QC_LONG_PATH];
    char *r;

    if (!arg || !vf_d_path) return 0;
    r = vf_d_path((const void *)arg, buf, (int)sizeof(buf));
    if (!r || QC_IS_ERR(r)) return 0;
    return kpath_is_sensitive_any(r);
}

static int vf_vfs_getattr_nargs(void)
{
    unsigned int major = kver >> 16;
    unsigned int minor = (kver >> 8) & 0xff;
    return (major > 5 || (major == 5 && minor >= 12)) ? 5 : 4;
}

static void before_vfs_getattr(hook_fargs5_t *args, void *udata)
{
    void *path;

    (void)udata;
    if (!targeted()) return;
    path = (vf_vfs_getattr_nargs() == 5) ? (void *)args->arg1 : (void *)args->arg0;
    if (path_arg_is_sensitive(path)) {
        args->ret = (uint64_t)-ENOENT;
        args->skip_origin = 1;
    }
}

static void before_do_filp_open(hook_fargs3_t *args, void *udata)
{
    struct vf_filename *fn;
    const char *name;
    char path[QC_LONG_PATH];

    (void)udata;
    if (!targeted() || !args->arg1) return;
    fn = (struct vf_filename *)args->arg1;
    name = fn->name;
    if (!name || (unsigned long)name < 0xffff000000000000UL) return;
    strncpy(path, name, sizeof(path) - 1);
    path[sizeof(path) - 1] = 0;
    if (!kpath_is_sensitive_any(path)) return;
    args->ret = (uint64_t)-ENOENT;
    args->skip_origin = 1;
}

static int vf_faccessat_nargs(void)
{
    unsigned int major = kver >> 16;
    unsigned int minor = (kver >> 8) & 0xff;
    if (major > 6 || (major == 6 && minor >= 3)) return 5;
    if (major > 5 || (major == 5 && minor >= 8)) return 4;
    return 3;
}

static void before_do_faccessat(hook_fargs5_t *args, void *udata)
{
    char path[QC_LONG_PATH];
    long n;
    const char __user *upath;

    (void)udata;
    if (!targeted()) return;
    upath = (const char __user *)(vf_faccessat_nargs() == 5 ? args->arg2 : args->arg1);
    if (!upath) return;
    n = compat_strncpy_from_user(path, upath, sizeof(path));
    if (n <= 0) return;
    path[sizeof(path) - 1] = 0;
    if (!kpath_is_sensitive_any(path)) return;
    args->ret = (uint64_t)-ENOENT;
    args->skip_origin = 1;
}

static void before_vfs_statfs(hook_fargs2_t *args, void *udata)
{
    char buf[QC_LONG_PATH];
    char *r;

    (void)udata;
    if (!targeted() || !vf_d_path || !args->arg0) return;
    r = vf_d_path((const void *)args->arg0, buf, (int)sizeof(buf));
    if (!r || QC_IS_ERR(r)) return;
    if (!kpath_is_sensitive_any(r)) return;
    args->ret = (uint64_t)-ENOENT;
    args->skip_origin = 1;
}

/* do_readlinkat(dfd, pathname, buf, bufsiz):
 *  - sensitive pathname -> ENOENT (existing)
 *  - /proc/<pid>/map_files/<range> -> ENOENT for target UID (target path leak)
 *  - /proc/<pid>/exe of a blacklisted daemon -> ENOENT */
static int vf_parse_pid_token(const char *p, int *pid_out)
{
    int v = 0, any = 0;
    while (*p >= '0' && *p <= '9') {
        v = v * 10 + (*p - '0');
        if (v > 100000000) return 0;
        p++;
        any = 1;
    }
    if (!any) return 0;
    if (*p != '/' && *p != 0) return 0;
    *pid_out = v;
    return 1;
}

static int vf_proc_readlink_should_hide(const char *path)
{
    const char *p;
    int pid = 0;
    char norm[QC_LONG_PATH];
    if (!vf_norm_path(path, norm, sizeof(norm))) return 0;
    if (strncmp(norm, "/proc/", 6)) return 0;
    p = norm + 6;
    if (!strncmp(p, "self/", 5) || !strncmp(p, "thread-self/", 12)) return 0;
    if (!vf_parse_pid_token(p, &pid)) return 0;
    while (*p && *p != '/') p++;
    if (!*p) return 0;
    p++;
    if (!strncmp(p, "map_files/", 10) || !strcmp(p, "map_files")) return 1;
    if (!strncmp(p, "exe", 3) && (p[3] == 0 || p[3] == '/')) {
        if (!vf_find_pid_ns || !vf_pid_task || !vf_init_pid_ns || pid <= 0) return 0;
        {
            void *pidp = vf_find_pid_ns(pid, vf_init_pid_ns);
            void *task = pidp ? vf_pid_task(pidp, 0 /* PIDTYPE_PID */) : NULL;
            if (task && vf_comm_is_daemon((const struct task_struct *)task)) return 1;
        }
    }
    return 0;
}

static void before_do_readlinkat(hook_fargs4_t *args, void *udata)
{
    char path[QC_LONG_PATH];
    const char __user *upath;
    long n;

    (void)udata;
    if (!targeted()) return;
    upath = (const char __user *)args->arg1;
    if (!upath || (unsigned long)upath < 0x1000UL) return;
    n = compat_strncpy_from_user(path, upath, sizeof(path));
    if (n <= 0) return;
    path[sizeof(path) - 1] = 0;
    if (kpath_is_sensitive_any(path) || vf_proc_readlink_should_hide(path)) {
        args->ret = (uint64_t)-ENOENT;
        args->skip_origin = 1;
    }
}

/* filename_lookup(dfd, struct filename *name, flags, struct path *path, root)
 * 4.19: returns int; after-hook checks the RESOLVED path, so .., dirfd, symlinks
 * and /proc/self/root magic links are judged on the final object. */
static void after_filename_lookup(hook_fargs5_t *args, void *udata)
{
    (void)udata;
    if (!targeted()) return;
    if ((long)args->ret) return;
    if (!args->arg3) return;
    if (path_arg_is_sensitive((void *)args->arg3))
        args->ret = (uint64_t)-ENOENT;
}

static int vf_vfs_getxattr_nargs(void)
{
    unsigned int major = kver >> 16;
    unsigned int minor = (kver >> 8) & 0xff;
    return (major > 5 || (major == 5 && minor >= 12)) ? 5 : 4;
}

static int vf_xattr_name_sensitive(const char *name)
{
    if (!strcmp(name, "security.selinux")) return 1;
    if (!strcmp(name, "security.capability")) return 1;
    if (!strncmp(name, "trusted.", 8)) return 1;
    return 0;
}

static void before_vfs_getxattr(hook_fargs5_t *args, void *udata)
{
    void *dentry;
    const char *name;
    char path[QC_LONG_PATH];
    char *r;
    (void)udata;
    if (!targeted() || !vf_dentry_path_raw) return;
    if (vf_vfs_getxattr_nargs() == 5) {
        dentry = (void *)args->arg1;
        name = (const char *)args->arg2;
    } else {
        dentry = (void *)args->arg0;
        name = (const char *)args->arg1;
    }
    if (!dentry || !name) return;
    if ((unsigned long)name < 0xffff000000000000UL) return;
    if (!vf_xattr_name_sensitive(name)) return;
    path[0] = 0;
    r = vf_dentry_path_raw(dentry, path, (int)sizeof(path));
    if (!r) return;
    if (kpath_is_sensitive_any(path)) {
        args->ret = (uint64_t)-ENOENT;
        args->skip_origin = 1;
    }
}

/* vfs_listxattr(dentry, list, size) -> hide the whole xattr list on sensitive paths. */
static void before_vfs_listxattr(hook_fargs3_t *args, void *udata)
{
    char path[QC_LONG_PATH];
    char *r;
    (void)udata;
    if (!targeted() || !vf_dentry_path_raw || !args->arg0) return;
    path[0] = 0;
    r = vf_dentry_path_raw((void *)args->arg0, path, (int)sizeof(path));
    if (!r) return;
    if (kpath_is_sensitive_any(path)) {
        args->ret = (uint64_t)-ENOENT;
        args->skip_origin = 1;
    }
}

static void before_seq_path(hook_fargs3_t *args, void *udata)
{
    (void)udata;
    if (!targeted()) return;
    if (path_arg_is_sensitive((void *)args->arg1)) {
        args->ret = 0;
        args->skip_origin = 1;
    }
}

static int install_path_hooks(void)
{
    int incomplete = 0;
    void *addr;

    addr = (void *)kallsyms_lookup_name("vfs_getattr");
    if (addr) {
        hook_err_t err = (vf_vfs_getattr_nargs() == 5) ?
                hook_wrap5(addr, before_vfs_getattr, NULL, NULL) :
                hook_wrap4(addr, (void (*)(hook_fargs4_t *, void *))before_vfs_getattr, NULL, NULL);
        if (err == HOOK_NO_ERR) {
            vf_getattr_addr = addr;
            hook_getattr_ok = 1;
        } else incomplete = 1;
    } else incomplete = 1;

    addr = (void *)kallsyms_lookup_name("do_filp_open");
    if (addr && hook_wrap3(addr, before_do_filp_open, NULL, NULL) == HOOK_NO_ERR) {
        vf_open_addr = addr;
        hook_open_ok = 1;
    } else incomplete = 1;

    addr = (void *)kallsyms_lookup_name("do_faccessat");
    if (addr) {
        hook_err_t err;
        int n = vf_faccessat_nargs();
        if (n == 5)
            err = hook_wrap5(addr, before_do_faccessat, NULL, NULL);
        else if (n == 4)
            err = hook_wrap4(addr, (void (*)(hook_fargs4_t *, void *))before_do_faccessat, NULL, NULL);
        else
            err = hook_wrap3(addr, (void (*)(hook_fargs3_t *, void *))before_do_faccessat, NULL, NULL);
        if (err == HOOK_NO_ERR) {
            vf_faccessat_addr = addr;
            hook_faccessat_ok = 1;
        } else incomplete = 1;
    } else incomplete = 1;

    addr = (void *)kallsyms_lookup_name("vfs_statfs");
    if (addr && hook_wrap2(addr, before_vfs_statfs, NULL, NULL) == HOOK_NO_ERR) {
        vf_statfs_addr = addr;
        hook_statfs_ok = 1;
    } else incomplete = 1;

    addr = (void *)kallsyms_lookup_name("do_readlinkat");
    if (addr && hook_wrap4(addr, before_do_readlinkat, NULL, NULL) == HOOK_NO_ERR) {
        vf_readlink_addr = addr;
        hook_readlink_ok = 1;
    } else incomplete = 1;

    /* xattr: 4/5-arg vfs_getxattr */
    {
        unsigned long xa = kallsyms_lookup_name("vfs_getxattr");
        if (!vf_dentry_path_raw)
            vf_dentry_path_raw = (vf_dentry_path_raw_t)kallsyms_lookup_name("dentry_path_raw");
        if (xa && vf_dentry_path_raw) {
            hook_err_t err = (vf_vfs_getxattr_nargs() == 5)
                ? hook_wrap5((void *)xa, before_vfs_getxattr, NULL, NULL)
                : hook_wrap4((void *)xa, (void (*)(hook_fargs4_t *, void *))before_vfs_getxattr, NULL, NULL);
            if (err == HOOK_NO_ERR) {
                vf_xattr_addr = xa;
                hook_xattr_ok = 1;
            } else incomplete = 1;
        } else incomplete = 1;
    }

    addr = (void *)kallsyms_lookup_name("vfs_listxattr");
    if (addr && hook_wrap3(addr, before_vfs_listxattr, NULL, NULL) == HOOK_NO_ERR) {
        vf_listxattr_addr = addr;
        hook_listxattr_ok = 1;
    } else incomplete = 1;

    if (vf_d_path) {
        addr = (void *)kallsyms_lookup_name("seq_path");
        if (addr && hook_wrap3(addr, before_seq_path, NULL, NULL) == HOOK_NO_ERR) {
            vf_seqpath_addr = addr;
            hook_seqpath_ok = 1;
        } else incomplete = 1;
    } else incomplete = 1;

    addr = (void *)kallsyms_lookup_name("filename_lookup");
    if (addr && hook_wrap5(addr, NULL, after_filename_lookup, NULL) == HOOK_NO_ERR) {
        vf_filename_addr = addr;
        hook_filename_ok = 1;
    } else incomplete = 1;

    return incomplete;
}

/*
 * 6. Seq-file item filters: maps / smaps / numa_maps, /proc/net/unix,
 *    /proc/kallsyms, /proc/modules, /proc/cmdline, /proc/config.gz.
 */
static int vf_trim_pop(void *m, unsigned long *start_out)
{
    struct vf_trim_slot *s;
    unsigned long count, size;
    if (!m) return 0;
    s = vf_trim_take();
    if (!s) return 0;
    *start_out = s->start;
    s->valid = 0;
    s->owner = 0;
    count = ((volatile struct vf_seq_head *)m)->count;
    size = ((volatile struct vf_seq_head *)m)->size;
    if (count <= *start_out || count > size) return 0; /* overflow: seq retries */
    return 1;
}

static void vf_trim_rollback(void *m, unsigned long start)
{
    ((volatile struct vf_seq_head *)m)->count = start;
}

static void before_item_show(hook_fargs2_t *args, void *udata)
{
    (void)udata;
    if (!targeted()) return;
    vf_trim_before((void *)args->arg0);
}

static void after_item_show_text(hook_fargs2_t *args, void *udata)
{
    (void)udata;
    if (!targeted()) return;
    vf_trim_after((void *)args->arg0, vf_text_markers);
}

static void after_item_show_sym(hook_fargs2_t *args, void *udata)
{
    (void)udata;
    if (!targeted()) return;
    vf_trim_after((void *)args->arg0, vf_sym_markers);
}

static void after_item_show_mod(hook_fargs2_t *args, void *udata)
{
    (void)udata;
    if (!targeted()) return;
    vf_trim_after((void *)args->arg0, vf_mod_markers);
}

static int install_maps_hooks(void)
{
    void *map = (void *)kallsyms_lookup_name("show_map");
    void *smap = (void *)kallsyms_lookup_name("show_smap");
    void *numa = (void *)kallsyms_lookup_name("show_numa_map");
    int ok_map = 0, ok_smap = 0;

    if (map && hook_wrap2(map, before_item_show, after_item_show_text, NULL) == HOOK_NO_ERR) {
        vf_show_map_addr = map;
        ok_map = 1;
    }
    if (smap && hook_wrap2(smap, before_item_show, after_item_show_text, NULL) == HOOK_NO_ERR) {
        vf_show_smap_addr = smap;
        ok_smap = 1;
    }
    if (!ok_map || !ok_smap) {
        if (ok_map) hook_unwrap(map, before_item_show, after_item_show_text);
        if (ok_smap) hook_unwrap(smap, before_item_show, after_item_show_text);
        vf_show_map_addr = vf_show_smap_addr = NULL;
        return 1;
    }
    hook_maps_ok = 1;
    if (numa && hook_wrap2(numa, before_item_show, after_item_show_text, NULL) == HOOK_NO_ERR)
        vf_show_numa_addr = numa;
    return 0;
}

static int install_unix_hook(void)
{
    void *addr = (void *)kallsyms_lookup_name("unix_seq_show");
    if (addr && hook_wrap2(addr, before_item_show, after_item_show_text, NULL) == HOOK_NO_ERR) {
        vf_unix_show_addr = addr;
        hook_unix_ok = 1;
        return 0;
    }
    return 1;
}

static int install_kallsyms_hook(void)
{
    void *addr = (void *)kallsyms_lookup_name("s_show");
    if (addr && hook_wrap2(addr, before_item_show, after_item_show_sym, NULL) == HOOK_NO_ERR) {
        vf_kallsyms_show_addr = addr;
        hook_kallsyms_ok = 1;
        return 0;
    }
    return 1;
}

static int install_modules_hook(void)
{
    void *addr = (void *)kallsyms_lookup_name("m_show");
    if (addr && hook_wrap2(addr, before_item_show, after_item_show_mod, NULL) == HOOK_NO_ERR) {
        vf_modules_show_addr = addr;
        hook_modules_ok = 1;
        return 0;
    }
    return 1;
}

/* /proc/config.gz: for the target UID report ENOENT instead of decompressing
 * and rewriting the gzip stream. Ordinary apps do not need this file. */
static void before_config_read(hook_fargs4_t *args, void *udata)
{
    (void)udata;
    if (!targeted()) return;
    args->ret = (uint64_t)-ENOENT;
    args->skip_origin = 1;
}

static int install_config_hook(void)
{
    void *addr = (void *)kallsyms_lookup_name("ikconfig_read_current");
    if (addr && hook_wrap4(addr, before_config_read, NULL, NULL) == HOOK_NO_ERR) {
        vf_config_read_addr = addr;
        hook_config_ok = 1;
        return 0;
    }
    return 1;
}

static int vf_cmdline_token_sensitive(const char *tok, unsigned long len)
{
    static const char *prefixes[] = {
        "androidboot.verifiedbootstate=",
        "androidboot.flash.locked=",
        "androidboot.vbmeta.device_state=",
        "androidboot.vbmeta.invalidate_on_error=",
        NULL
    };
    int i;
    for (i = 0; prefixes[i]; i++) {
        size_t n = strlen(prefixes[i]);
        if (len >= n && !strncmp(tok, prefixes[i], n)) return 1;
    }
    return vf_text_has_marker(tok, len, vf_text_markers);
}

/* cmdline_proc_show prints saved_command_line in one line: compact sensitive
 * tokens out of the rendered seq buffer in place. */
static void after_cmdline_show(hook_fargs2_t *args, void *udata)
{
    void *m = (void *)args->arg0;
    struct vf_seq_head *q;
    unsigned long count, size, i, w = 0;
    int first = 1;
    char *buf;
    (void)udata;
    if (!targeted() || !m) return;
    q = (struct vf_seq_head *)m;
    count = ((volatile struct vf_seq_head *)m)->count;
    size = ((volatile struct vf_seq_head *)m)->size;
    if (count == 0 || count > size) return;
    buf = q->buf;
    if (!buf) return;
    for (i = 0; i < count;) {
        unsigned long s = i, len, k;
        int drop = 0;
        while (i < count && buf[i] != ' ' && buf[i] != '\n' && buf[i] != '\t') i++;
        len = i - s;
        if (len && vf_cmdline_token_sensitive(buf + s, len)) drop = 1;
        if (len && !drop) {
            if (!first) buf[w++] = ' ';
            for (k = 0; k < len && w < count; k++) buf[w++] = buf[s + k];
            first = 0;
        }
        while (i < count && (buf[i] == ' ' || buf[i] == '\t' || buf[i] == '\n')) i++;
    }
    if (w < count) buf[w++] = '\n';
    ((volatile struct vf_seq_head *)m)->count = w;
}

static int install_cmdline_hook(void)
{
    void *addr = (void *)kallsyms_lookup_name("cmdline_proc_show");
    if (addr && hook_wrap2(addr, NULL, after_cmdline_show, NULL) == HOOK_NO_ERR) {
        vf_cmdline_show_addr = addr;
        hook_cmdline_ok = 1;
        return 0;
    }
    return 1;
}

/*
 * 7. Process face: hide root daemons (ksud / qcapd / qcsud / magiskd / susfsd /
 *    kpatch / apd / kp / su) from cmdline, comm/status Name and exe readlink.
 */
static void before_get_task_cmdline(hook_fargs4_t *args, void *udata)
{
    (void)udata;
    if (!targeted()) return;
    if (vf_comm_is_daemon((const struct task_struct *)args->arg0)) {
        args->ret = 0;
        args->skip_origin = 1;
    }
}

static void before_proc_task_name(hook_fargs3_t *args, void *udata)
{
    (void)udata;
    if (!targeted()) return;
    vf_trim_before((void *)args->arg0);
}

static void after_proc_task_name(hook_fargs3_t *args, void *udata)
{
    void *m = (void *)args->arg0;
    unsigned long start;
    (void)udata;
    if (!vf_trim_pop(m, &start)) return;
    if (targeted() && vf_comm_is_daemon((const struct task_struct *)args->arg1))
        vf_trim_rollback(m, start);
}

static void before_proc_pid_status(hook_fargs4_t *args, void *udata)
{
    (void)udata;
    if (!targeted()) return;
    if (vf_comm_is_daemon((const struct task_struct *)args->arg3)) {
        args->ret = 0;
        args->skip_origin = 1;
    }
}

static int install_pid_hooks(void)
{
    void *cmd = (void *)kallsyms_lookup_name("get_task_cmdline");
    void *name = (void *)kallsyms_lookup_name("proc_task_name");
    void *status = (void *)kallsyms_lookup_name("proc_pid_status");
    int ok_cmd = 0, ok_name = 0, ok_status = 0;

    if (cmd && hook_wrap4(cmd, before_get_task_cmdline, NULL, NULL) == HOOK_NO_ERR) {
        vf_cmdline_fn_addr = cmd;
        ok_cmd = 1;
    }
    if (name && hook_wrap3(name, before_proc_task_name, after_proc_task_name, NULL) == HOOK_NO_ERR) {
        vf_task_name_addr = name;
        ok_name = 1;
    }
    if (status && hook_wrap4(status, before_proc_pid_status, NULL, NULL) == HOOK_NO_ERR) {
        vf_status_fn_addr = status;
        ok_status = 1;
    }
    if (ok_cmd && ok_name && ok_status) {
        hook_pid_ok = 1;
        return 0;
    }
    if (ok_cmd) hook_unwrap(cmd, before_get_task_cmdline, NULL);
    if (ok_name) hook_unwrap(name, before_proc_task_name, after_proc_task_name);
    if (ok_status) hook_unwrap(status, before_proc_pid_status, NULL);
    vf_cmdline_fn_addr = vf_task_name_addr = vf_status_fn_addr = NULL;
    return 1;
}

static void resolve_pid_helpers(void)
{
    vf_find_pid_ns = (vf_find_pid_ns_t)kallsyms_lookup_name("find_pid_ns");
    vf_pid_task = (vf_pid_task_t)kallsyms_lookup_name("pid_task");
    vf_init_pid_ns = (void *)kallsyms_lookup_name("init_pid_ns");
}

/*
 * 8. AVC audit spoof: replace tsid su/ksu/kp/magisk -> priv_app in the audit
 *    record only. The SELinux decision itself is untouched.
 *    4.19 signature: slow_avc_audit(state, ssid, tsid, tclass, requested,
 *                                   audited, denied, result, a)  -> tsid = arg2
 *    >= 6.4: tsid is the second argument (arg1).
 */
static int vf_secid(const char *ctx, unsigned int *out)
{
    unsigned int id = 0;
    if (!vf_secctx_to_secid) return 0;
    if (vf_secctx_to_secid(ctx, (unsigned int)strlen(ctx), &id) != 0 || !id) return 0;
    *out = id;
    return 1;
}

static void before_slow_avc_audit(hook_fargs9_t *args, void *udata)
{
    unsigned int major, minor, tsid;
    (void)udata;
    if (!vf_avc_enabled || !vf_avc_priv_sid) return;
    major = kver >> 16;
    minor = (kver >> 8) & 0xff;
    tsid = (major > 6 || (major == 6 && minor >= 4)) ? (unsigned int)args->arg1 : (unsigned int)args->arg2;
    if (!tsid) return;
    if (tsid == vf_avc_su_sid || tsid == vf_avc_ksu_sid ||
        tsid == vf_avc_kp_sid || tsid == vf_avc_magisk_sid) {
        if (major > 6 || (major == 6 && minor >= 4)) args->arg1 = vf_avc_priv_sid;
        else args->arg2 = vf_avc_priv_sid;
    }
}

static int install_avc_hook(void)
{
    static const char *priv_ctxs[] = {
        "u:r:priv_app:s0:c512,c768", "u:r:priv_app:s0",
        "u:r:untrusted_app:s0:c512,c768", "u:r:untrusted_app:s0", NULL
    };
    void *addr;
    int i, any = 0;

    if (!vf_secctx_to_secid) return 1;
    if (!vf_secid("u:r:su:s0", &vf_avc_su_sid)) vf_avc_su_sid = 0;
    if (!vf_secid("u:r:ksu:s0", &vf_avc_ksu_sid)) vf_avc_ksu_sid = 0;
    if (!vf_secid("u:r:kp:s0", &vf_avc_kp_sid)) vf_avc_kp_sid = 0;
    if (!vf_secid("u:r:magisk:s0", &vf_avc_magisk_sid)) vf_avc_magisk_sid = 0;
    for (i = 0; priv_ctxs[i]; i++)
        if (vf_secid(priv_ctxs[i], &vf_avc_priv_sid)) break;
    if (!vf_avc_priv_sid) return 1;
    any = vf_avc_su_sid || vf_avc_ksu_sid || vf_avc_kp_sid || vf_avc_magisk_sid;
    if (!any) return 1;
    addr = (void *)kallsyms_lookup_name("slow_avc_audit");
    if (!addr) return 1;
    if (hook_wrap9(addr, before_slow_avc_audit, NULL, NULL) == HOOK_NO_ERR) {
        vf_avc_addr = addr;
        hook_avc_ok = 1;
        vf_avc_enabled = 1;
        return 0;
    }
    return 1;
}

/*
 * 9. uts_spoof: rewrite init_uts_ns.name.release/version under uts_sem.
 *    The name offset is located at init by scanning for "Linux\0", so the
 *    kref size / RANDSTRUCT layout does not have to be assumed.
 */
struct vf_new_utsname {
    char sysname[65];
    char nodename[65];
    char release[65];
    char version[65];
    char machine[65];
    char domainname[65];
};

static void vf_str_copy(char *dst, const char *src, int cap)
{
    int i = 0;
    if (!dst || !src || cap <= 0) return;
    while (i < cap - 1 && src[i]) { dst[i] = src[i]; i++; }
    dst[i] = 0;
}

static void resolve_uts(void)
{
    char *base;
    int off;
    vf_uts_ns = (void *)kallsyms_lookup_name("init_uts_ns");
    vf_uts_sem = (void *)kallsyms_lookup_name("uts_sem");
    if (!vf_uts_ns || !vf_uts_sem || !vf_down_write || !vf_up_write) return;
    base = (char *)vf_uts_ns;
    for (off = 0; off < 128; off++) {
        if (base[off] == 'L' && base[off + 1] == 'i' && base[off + 2] == 'n' &&
            base[off + 3] == 'u' && base[off + 4] == 'x' && base[off + 5] == 0) {
            vf_uts_name_off = off;
            break;
        }
    }
    vf_str_copy(vf_uts_orig_release, base + vf_uts_name_off + 130, 65);
    vf_str_copy(vf_uts_orig_version, base + vf_uts_name_off + 195, 65);
    vf_uts_resolved = 1;
}

static void vf_apply_uname(const char *release, const char *version)
{
    char *base = (char *)vf_uts_ns;
    if (!vf_uts_resolved || !base) return;
    if (vf_down_write && vf_uts_sem) vf_down_write(vf_uts_sem);
    if (release && release[0]) vf_str_copy(base + vf_uts_name_off + 130, release, 65);
    if (version && version[0]) vf_str_copy(base + vf_uts_name_off + 195, version, 65);
    if (vf_up_write && vf_uts_sem) vf_up_write(vf_uts_sem);
}

/*
 * 10. Control plane: ping / status / set_uids / set_all / set_wl /
 *     set_avc / set_uname. No debug commands.
 */
static long vf_control0(const char *args, char *__user out_msg, int outlen)
{
    const char *p = args ? args : "";
    char reply[1024];
    int n;

    if (!strcmp(p, "ping")) {
        reply[0] = 0;
    } else if (!strcmp(p, "status")) {
        int path_ok = hook_getattr_ok && hook_open_ok && hook_faccessat_ok && hook_statfs_ok &&
            hook_mounts_ok && hook_vfsstat_ok && hook_readlink_ok && hook_xattr_ok &&
            hook_listxattr_ok && hook_seqpath_ok && hook_filename_ok && hook_maps_ok &&
            hook_unix_ok && hook_pid_ok;
        int consist = hook_mountinfo_ok && hook_mounts_ok && hook_vfsstat_ok;
        const char *avc = hook_avc_ok ? (vf_avc_enabled ? "on(hook)" : "off(disabled)") : "off(unavailable)";
        char wl_list[256]; int wo = 0;
        char miss[160]; int mo = 0;
        wl_list[0] = 0; miss[0] = 0;
        for (int wi = 0; wi < vf_wl_count && wo < (int)sizeof(wl_list) - 12; wi++)
            wo += snprintf(wl_list + wo, sizeof(wl_list) - wo, wi ? ",%u" : "%u", (unsigned)vf_wl_uids[wi]);
        wl_list[wo] = 0;
        if (!hook_getattr_ok) mo += snprintf(miss + mo, sizeof(miss) - mo, " getattr");
        if (!hook_open_ok) mo += snprintf(miss + mo, sizeof(miss) - mo, " open");
        if (!hook_faccessat_ok) mo += snprintf(miss + mo, sizeof(miss) - mo, " access");
        if (!hook_statfs_ok) mo += snprintf(miss + mo, sizeof(miss) - mo, " statfs");
        if (!hook_mounts_ok) mo += snprintf(miss + mo, sizeof(miss) - mo, " mounts");
        if (!hook_vfsstat_ok) mo += snprintf(miss + mo, sizeof(miss) - mo, " vfsstat");
        if (!hook_readlink_ok) mo += snprintf(miss + mo, sizeof(miss) - mo, " readlink");
        if (!hook_xattr_ok) mo += snprintf(miss + mo, sizeof(miss) - mo, " xattr");
        if (!hook_listxattr_ok) mo += snprintf(miss + mo, sizeof(miss) - mo, " listxattr");
        if (!hook_seqpath_ok) mo += snprintf(miss + mo, sizeof(miss) - mo, " seqpath");
        if (!hook_filename_ok) mo += snprintf(miss + mo, sizeof(miss) - mo, " filename");
        if (!hook_maps_ok) mo += snprintf(miss + mo, sizeof(miss) - mo, " maps");
        if (!hook_unix_ok) mo += snprintf(miss + mo, sizeof(miss) - mo, " unix");
        if (!hook_pid_ok) mo += snprintf(miss + mo, sizeof(miss) - mo, " pid");
        snprintf(reply, sizeof(reply),
                 "enabled=%d mode=%s uids=%d wl=%d wl_uids=%s overflow=%d filter_err=%d "
                 "statx=%d getdents=%d compat_statx=%d compat_getdents=%d "
                 "mountinfo=%d mounts=%d vfsstat=%d mountconsist=%d "
                 "getattr=%d open=%d access=%d statfs=%d readlink=%d xattr=%d listxattr=%d seqpath=%d "
                 "filename=%d maps=%d unix=%d pid=%d kallsyms=%d modules=%d config=%d cmdline=%d "
                 "avc=%s uname=%s path=%s%s%s%s",
                 vf_enabled, vf_hide_all ? "all>=10000" : "list", vf_uid_count, vf_wl_count, wl_list,
                 vf_uid_overflow, vf_filter_error,
                 hook_statx_ok, hook_getdents_ok, hook_compat_statx_ok, hook_compat_getdents_ok,
                 hook_mountinfo_ok, hook_mounts_ok, hook_vfsstat_ok, consist,
                 hook_getattr_ok, hook_open_ok, hook_faccessat_ok, hook_statfs_ok, hook_readlink_ok,
                 hook_xattr_ok, hook_listxattr_ok, hook_seqpath_ok, hook_filename_ok, hook_maps_ok,
                 hook_unix_ok, hook_pid_ok, hook_kallsyms_ok, hook_modules_ok, hook_config_ok,
                 hook_cmdline_ok, avc, vf_uname_on ? "on" : "off",
                 path_ok ? "ok" : "partial",
                 !path_ok ? " WARN:path partial" : "", !path_ok ? miss : "",
                 vf_filter_error ? " WARN:filter fail" : "");
    } else if (!strcmp(p, "set_avc on")) {
        if (!hook_avc_ok) {
            snprintf(reply, sizeof(reply), "err:avc unavailable");
        } else {
            vf_avc_enabled = 1;
            snprintf(reply, sizeof(reply), "avc=on(hook)");
        }
    } else if (!strcmp(p, "set_avc off")) {
        if (!hook_avc_ok) {
            snprintf(reply, sizeof(reply), "err:avc unavailable");
        } else {
            vf_avc_enabled = 0;
            snprintf(reply, sizeof(reply), "avc=off(disabled)");
        }
    } else if (!strcmp(p, "set_uname off")) {
        if (!vf_uts_resolved) {
            snprintf(reply, sizeof(reply), "err:uname unavailable");
        } else {
            vf_apply_uname(vf_uts_orig_release, vf_uts_orig_version);
            vf_uname_on = 0;
            snprintf(reply, sizeof(reply), "uname=off");
        }
    } else if (!strncmp(p, "set_uname ", 10)) {
        const char *v = p + 10;
        char rel[65], ver[65];
        const char *bar;
        size_t rl, vl;
        if (!vf_uts_resolved) {
            snprintf(reply, sizeof(reply), "err:uname unavailable");
        } else {
            bar = strchr(v, '|');
            if (!bar) {
                snprintf(reply, sizeof(reply), "err:set_uname <release>|<version>");
            } else {
                rl = (size_t)(bar - v);
                vl = strlen(bar + 1);
                if (rl >= sizeof(rel) || vl >= sizeof(ver) || rl == 0) {
                    snprintf(reply, sizeof(reply), "err:uname string too long");
                } else {
                    memcpy(rel, v, rl); rel[rl] = 0;
                    memcpy(ver, bar + 1, vl); ver[vl] = 0;
                    vf_apply_uname(rel, ver);
                    vf_uname_on = 1;
                    snprintf(reply, sizeof(reply), "uname=on");
                }
            }
        }
    } else if (!strcmp(p, "set_all")) {
        uid_t caller = current_uid();
        vf_hide_all = 1;
        vf_enabled = 1;
        if (!vf_wl_contains(caller) && vf_wl_count < QC_MAX_WL_UIDS)
            vf_wl_uids[vf_wl_count++] = caller;
        snprintf(reply, sizeof(reply), "mode=all>=10000 wl=%d", vf_wl_count);
    } else if (!strncmp(p, "set_wl ", 7)) {
        uid_t next_wl[QC_MAX_WL_UIDS];
        int next_count = 0, next_ovf = 0;
        if (parse_uid_args_to(p + 7, next_wl, QC_MAX_WL_UIDS, &next_count, &next_ovf)) {
            snprintf(reply, sizeof(reply), "err:invalid wl uid list (unchanged)");
        } else {
            memcpy(vf_wl_uids, next_wl, sizeof(vf_wl_uids));
            vf_wl_count = next_count;
            snprintf(reply, sizeof(reply), "wl=%d%s", vf_wl_count, next_ovf ? " WARN:max 32 wl, extras ignored" : "");
        }
    } else if (!strncmp(p, "set_uids ", 9)) {
        uid_t next_uids[QC_MAX_UIDS];
        int next_count = 0, next_ovf = 0;
        if (parse_uid_args_to(p + 9, next_uids, QC_MAX_UIDS, &next_count, &next_ovf)) {
            snprintf(reply, sizeof(reply), "err:invalid uid list (unchanged)");
        } else {
            memcpy(vf_uids, next_uids, sizeof(vf_uids));
            vf_uid_count = next_count;
            vf_uid_overflow = next_ovf;
            vf_hide_all = 0;
            vf_enabled = vf_uid_count > 0;
            snprintf(reply, sizeof(reply), "uids=%d%s", vf_uid_count,
                     vf_uid_overflow ? " WARN:max 64 uids, extras ignored" : "");
        }
    } else {
        snprintf(reply, sizeof(reply), "unknown ctl");
    }
    n = (int)strlen(reply) + 1;
    if (n > outlen) n = outlen;
    if (n > 0 && compat_copy_to_user(out_msg, reply, n) != n) return -EFAULT;
    return 0;
}

static long vf_init(const char *args, const char *event, void *reserved)
{
    (void)reserved;
    (void)event;
    unsigned int major, minor;
    hook_err_t err;

    if (resolve_helpers()) return -1; /* fail-closed: no partial hooks */

    vf_uid_overflow = 0;
    if (parse_uid_args(args)) {
        pr_err("qc-hide: malformed UID list\n");
        return -1;
    }
    vf_enabled = vf_uid_count > 0;

    /* Fail closed: a half-installed syscall hook set is not a valid hide. */
    {
        int failed = 0;
        major = kver >> 16;
        minor = (kver >> 8) & 0xff;
        if (major > 4 || (major == 4 && minor >= 11)) {
            err = hook_syscalln(__NR_statx, 5, before_statx, after_statx, vf_statx_slots);
            if (err == HOOK_NO_ERR) hook_statx_ok = 1; else failed = 1;
        }
        err = hook_syscalln(__NR_getdents64, 3, NULL, after_getdents64, NULL);
        if (err == HOOK_NO_ERR) hook_getdents_ok = 1; else failed = 1;
        err = hook_compat_syscalln(QC_COMPAT_GETDENTS64, 3, NULL, after_getdents64, NULL);
        if (err == HOOK_NO_ERR) hook_compat_getdents_ok = 1; else failed = 1;
        if (major > 4 || (major == 4 && minor >= 11)) {
            err = hook_compat_syscalln(QC_COMPAT_STATX, 5, before_statx, after_statx,
                                       vf_statx_slots);
            if (err == HOOK_NO_ERR) hook_compat_statx_ok = 1; else failed = 1;
        }
        if (failed) {
            vf_exit(NULL);
            return -1;
        }
    }

    /* Optional layers: each reports its own bit in status; a failure here
     * never rolls back the core syscall hooks. */
    install_mount_hooks();
    install_path_hooks();
    install_maps_hooks();
    install_unix_hook();
    install_pid_hooks();
    install_kallsyms_hook();
    install_modules_hook();
    install_cmdline_hook();
    install_config_hook();
    install_avc_hook();
    resolve_uts();
    resolve_pid_helpers();
    return 0;
}

static long vf_exit(void *reserved)
{
    (void)reserved;
    if (vf_uname_on && vf_uts_resolved) {
        vf_apply_uname(vf_uts_orig_release, vf_uts_orig_version);
        vf_uname_on = 0;
    }
    if (hook_statx_ok) unhook_syscalln(__NR_statx, before_statx, after_statx);
    if (hook_compat_statx_ok)
        unhook_compat_syscalln(QC_COMPAT_STATX, before_statx, after_statx);
    if (hook_getdents_ok) unhook_syscalln(__NR_getdents64, NULL, after_getdents64);
    if (hook_compat_getdents_ok)
        unhook_compat_syscalln(QC_COMPAT_GETDENTS64, NULL, after_getdents64);
    if (hook_mountinfo_ok && vf_mountinfo_addr)
        hook_unwrap(vf_mountinfo_addr, before_mount_show2, after_mount_show2);
    if (hook_getattr_ok && vf_getattr_addr)
        hook_unwrap(vf_getattr_addr, before_vfs_getattr, NULL);
    if (hook_open_ok && vf_open_addr)
        hook_unwrap(vf_open_addr, before_do_filp_open, NULL);
    if (hook_faccessat_ok && vf_faccessat_addr)
        hook_unwrap(vf_faccessat_addr, before_do_faccessat, NULL);
    if (hook_statfs_ok && vf_statfs_addr)
        hook_unwrap(vf_statfs_addr, before_vfs_statfs, NULL);
    if (hook_mounts_ok && vf_mounts_addr)
        hook_unwrap(vf_mounts_addr, before_mount_show2, after_mount_show2);
    if (hook_vfsstat_ok && vf_vfsstat_addr)
        hook_unwrap(vf_vfsstat_addr, before_mount_show2, after_mount_show2);
    if (hook_readlink_ok && vf_readlink_addr)
        hook_unwrap(vf_readlink_addr, before_do_readlinkat, NULL);
    if (hook_xattr_ok && vf_xattr_addr)
        hook_unwrap((void *)vf_xattr_addr, before_vfs_getxattr, NULL);
    if (hook_listxattr_ok && vf_listxattr_addr)
        hook_unwrap(vf_listxattr_addr, before_vfs_listxattr, NULL);
    if (hook_seqpath_ok && vf_seqpath_addr)
        hook_unwrap(vf_seqpath_addr, before_seq_path, NULL);
    if (hook_filename_ok && vf_filename_addr)
        hook_unwrap(vf_filename_addr, NULL, after_filename_lookup);
    if (hook_maps_ok) {
        if (vf_show_map_addr) hook_unwrap(vf_show_map_addr, before_item_show, after_item_show_text);
        if (vf_show_smap_addr) hook_unwrap(vf_show_smap_addr, before_item_show, after_item_show_text);
        if (vf_show_numa_addr) hook_unwrap(vf_show_numa_addr, before_item_show, after_item_show_text);
    }
    if (hook_unix_ok && vf_unix_show_addr)
        hook_unwrap(vf_unix_show_addr, before_item_show, after_item_show_text);
    if (hook_pid_ok) {
        if (vf_cmdline_fn_addr) hook_unwrap(vf_cmdline_fn_addr, before_get_task_cmdline, NULL);
        if (vf_task_name_addr) hook_unwrap(vf_task_name_addr, before_proc_task_name, after_proc_task_name);
        if (vf_status_fn_addr) hook_unwrap(vf_status_fn_addr, before_proc_pid_status, NULL);
    }
    if (hook_kallsyms_ok && vf_kallsyms_show_addr)
        hook_unwrap(vf_kallsyms_show_addr, before_item_show, after_item_show_sym);
    if (hook_modules_ok && vf_modules_show_addr)
        hook_unwrap(vf_modules_show_addr, before_item_show, after_item_show_mod);
    if (hook_config_ok && vf_config_read_addr)
        hook_unwrap(vf_config_read_addr, before_config_read, NULL);
    if (hook_cmdline_ok && vf_cmdline_show_addr)
        hook_unwrap(vf_cmdline_show_addr, NULL, after_cmdline_show);
    if (hook_avc_ok && vf_avc_addr)
        hook_unwrap(vf_avc_addr, before_slow_avc_audit, NULL);

    vf_mountinfo_addr = vf_mounts_addr = vf_vfsstat_addr = NULL;
    vf_getattr_addr = vf_open_addr = vf_faccessat_addr = vf_statfs_addr = NULL;
    vf_readlink_addr = vf_listxattr_addr = vf_seqpath_addr = vf_filename_addr = NULL;
    vf_show_map_addr = vf_show_smap_addr = vf_show_numa_addr = vf_unix_show_addr = NULL;
    vf_cmdline_fn_addr = vf_task_name_addr = vf_status_fn_addr = NULL;
    vf_kallsyms_show_addr = vf_modules_show_addr = vf_config_read_addr = vf_cmdline_show_addr = NULL;
    vf_avc_addr = NULL;
    vf_xattr_addr = 0;
    vf_hide_all = 0;
    vf_wl_count = 0;
    vf_uid_count = 0;
    hook_statx_ok = hook_getdents_ok = hook_compat_statx_ok = 0;
    hook_compat_getdents_ok = hook_mountinfo_ok = hook_mounts_ok = hook_vfsstat_ok = 0;
    hook_getattr_ok = hook_open_ok = hook_faccessat_ok = hook_statfs_ok = 0;
    hook_readlink_ok = hook_xattr_ok = hook_listxattr_ok = hook_seqpath_ok = 0;
    hook_filename_ok = hook_maps_ok = hook_unix_ok = hook_pid_ok = 0;
    hook_kallsyms_ok = hook_modules_ok = hook_config_ok = hook_cmdline_ok = 0;
    hook_avc_ok = 0;
    vf_avc_enabled = 0;
    memset(vf_statx_slots, 0, sizeof(vf_statx_slots));
    memset(vf_trim_slots, 0, sizeof(vf_trim_slots));
    vf_enabled = 0;
    return 0;
}

KPM_INIT(vf_init);
KPM_CTL0(vf_control0);
KPM_EXIT(vf_exit);
