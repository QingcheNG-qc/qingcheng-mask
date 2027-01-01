/* SPDX-License-Identifier: GPL-2.0-or-later */
/*
 * qc-kpmctl - static PIE supercall client for KernelPatch KPM CTL0.
 *
 * No libc, no NDK sysroot: Android can execute this as a nativeLibraryDir
 * ELF because it is a static aarch64 PIE (ET_DYN, no PT_INTERP, no deps).
 * It is deliberately tiny so the APK can ship a known-good control path for
 * `qc-hide` status readback instead of trusting opaque shell helpers.
 */
#define QC_SUPERCALL_NR 45
#define QC_KP_VERSION_FALLBACK 0x0D09 /* 0.13.9, assets/patch/kpimg.version; probe below is authoritative */
#define QC_KP_MAGIC16 0x1158
#define QC_HELLO_MAGIC 0x11581158L

#define SUPERCALL_HELLO 0x1000
#define SUPERCALL_KERNELPATCH_VER 0x1008
#define SUPERCALL_KPM_LOAD 0x1020
#define SUPERCALL_KPM_UNLOAD 0x1021
#define SUPERCALL_KPM_CONTROL 0x1022
#define SUPERCALL_KPM_LIST 0x1031

#define QC_BUF 4096
#define QC_ARG 1024

static char outbuf[QC_BUF];
static char argbuf[QC_ARG];

static long sys6(long n, long a0, long a1, long a2, long a3, long a4, long a5)
{
    register long x8 __asm__("x8") = n;
    register long x0 __asm__("x0") = a0;
    register long x1 __asm__("x1") = a1;
    register long x2 __asm__("x2") = a2;
    register long x3 __asm__("x3") = a3;
    register long x4 __asm__("x4") = a4;
    register long x5 __asm__("x5") = a5;
    __asm__ volatile("svc #0"
                     : "+r"(x0)
                     : "r"(x8), "r"(x1), "r"(x2), "r"(x3), "r"(x4), "r"(x5)
                     : "memory");
    return x0;
}

static unsigned long ulen(const char *s)
{
    unsigned long n = 0;
    while (s[n]) n++;
    return n;
}

static int ucmp(const char *a, const char *b)
{
    while (*a && *a == *b) { a++; b++; }
    return (unsigned char)*a - (unsigned char)*b;
}

static void zero(char *p, unsigned long n)
{
    while (n--) *p++ = 0;
}

static void out(const char *s)
{
    sys6(64 /* write */, 1, (long)s, (long)ulen(s), 0, 0, 0);
}

static void outn(const char *s, unsigned long n)
{
    sys6(64, 1, (long)s, (long)n, 0, 0, 0);
}

static void outl(long v)
{
    char b[32];
    int i = 31;
    unsigned long u;
    int neg = v < 0;
    if (neg) u = (unsigned long)(-(v + 1)) + 1UL;
    else u = (unsigned long)v;
    b[i--] = 0;
    if (!u) b[i--] = '0';
    while (u) { b[i--] = (char)('0' + (u % 10)); u /= 10; }
    if (neg) b[i--] = '-';
    outn(b + i + 1, ulen(b + i + 1));
}

static void outkv(const char *k, long v)
{
    out(k); outl(v); out("\n");
}

static long detected_version = QC_KP_VERSION_FALLBACK;

static long encoded_for(long version, long cmd)
{
    return ((long)version << 32) | ((long)QC_KP_MAGIC16 << 16) | (cmd & 0xFFFF);
}

static long encoded(long cmd)
{
    return encoded_for(detected_version, cmd);
}

static long hello_for(const char *key, long version)
{
    return sys6(QC_SUPERCALL_NR, (long)key, encoded_for(version, SUPERCALL_HELLO),
                0, 0, 0, 0);
}

/*
 * KernelPatch's HELLO handler only masks cmd & 0xFFFF; it does NOT validate the
 * version field, so brute-forcing versions with HELLO is both useless and noisy
 * (14,784 kernel log lines on the legacy ABI). Identify the ABI with one HELLO,
 * then ask the kernel for its real version via SUPERCALL_KERNELPATCH_VER.
 * The fallback remains the wire header when the query is unsupported.
 */
static long detect_version(const char *key)
{
    long v = sys6(QC_SUPERCALL_NR, (long)key,
                  encoded_for(QC_KP_VERSION_FALLBACK, SUPERCALL_KERNELPATCH_VER),
                  0, 0, 0, 0);
    if (v <= 0 || v > 0x00FFFFFFL) return 0;
    return v;
}

/*
 * KernelPatch >= 0.10.5 passes (key, encoded_cmd, ...); the deprecated ABI
 * passes (cmd, ..., key). Detect once with HELLO, then stick to that ABI.
 */
static int abi_new(const char *key)
{
    long v;
    if (hello_for(key, QC_KP_VERSION_FALLBACK) != QC_HELLO_MAGIC) return 0;
    v = detect_version(key);
    if (v) detected_version = v;
    return 1;
}

static int abi_old(const char *key)
{
    return sys6(QC_SUPERCALL_NR, SUPERCALL_HELLO, 0, 0, 0, 0,
                (long)key) == QC_HELLO_MAGIC;
}

static long call_supercall(int modern, const char *key, long cmd,
                           long a2, long a3, long a4, long a5)
{
    if (modern)
        return sys6(QC_SUPERCALL_NR, (long)key, encoded(cmd), a2, a3, a4, a5);
    return sys6(QC_SUPERCALL_NR, cmd, a2, a3, a4, a5, (long)key);
}

static unsigned long join_args(char **argv, unsigned long from, unsigned long argc)
{
    unsigned long i, used = 0;
    zero(argbuf, sizeof(argbuf));
    for (i = from; i < argc; i++) {
        unsigned long j = 0, len = ulen(argv[i]);
        if (i > from) {
            if (used + 1 >= sizeof(argbuf)) break;
            argbuf[used++] = ' ';
        }
        if (len > sizeof(argbuf) - used - 1) len = sizeof(argbuf) - used - 1;
        while (j < len) argbuf[used++] = argv[i][j++];
        argbuf[used] = 0;
    }
    return used;
}

static void print_buf(void)
{
    unsigned long n = 0;
    while (n < sizeof(outbuf) && outbuf[n]) n++;
    if (!n) out("\n");
    else { outn(outbuf, n); out("\n"); }
}

long qc_main(unsigned long argc, char **argv);

__attribute__((naked)) void _start(void)
{
    __asm__ volatile(
        "mov x29, #0\n"
        "mov x30, #0\n"
        "ldr x0, [sp]\n"       /* argc */
        "add x1, sp, #8\n"     /* argv */
        "bl qc_main\n"
        "mov x8, #93\n"
        "svc #0\n"
    );
}

long qc_main(unsigned long argc, char **argv)
{
    const char *key;
    const char *cmd;
    int modern;

    if (argc < 3) { out("usage: qc-kpmctl <key> <hello|list|load|unload|ctl0|status|set_uids> [args]\n"); return 2; }
    key = argv[1];
    cmd = argv[2];

    modern = abi_new(key);
    if (!modern && !abi_old(key)) {
        out("err=no_kp\n");
        outkv("hello_new", hello_for(key, detected_version));
        outkv("hello_old", sys6(QC_SUPERCALL_NR, SUPERCALL_HELLO, 0, 0, 0, 0, (long)key));
        return 3;
    }
    outkv("abi", modern ? 1 : 2);
    outkv("kpver", detected_version);

    if (!ucmp(cmd, "hello")) {
        outkv("hello", call_supercall(modern, key, SUPERCALL_HELLO, 0, 0, 0, 0));
        return 0;
    }

    if (!ucmp(cmd, "list")) {
        long ret;
        zero(outbuf, sizeof(outbuf));
        ret = call_supercall(modern, key, SUPERCALL_KPM_LIST,
                             (long)outbuf, QC_BUF, 0, 0);
        outkv("ret", ret);
        print_buf();
        return ret < 0 ? 4 : 0;
    }

    if (!ucmp(cmd, "load")) {
        long ret;
        if (argc < 4) { out("err=no_path\n"); return 2; }
        join_args(argv, 4, argc);
        ret = call_supercall(modern, key, SUPERCALL_KPM_LOAD,
                             (long)argv[3], (long)argbuf, 0, 0);
        outkv("ret", ret);
        return ret < 0 ? 4 : 0;
    }

    if (!ucmp(cmd, "unload")) {
        long ret;
        if (argc < 4) { out("err=no_name\n"); return 2; }
        ret = call_supercall(modern, key, SUPERCALL_KPM_UNLOAD,
                             (long)argv[3], 0, 0, 0);
        outkv("ret", ret);
        return ret < 0 ? 4 : 0;
    }

    if (!ucmp(cmd, "status")) {
        zero(outbuf, sizeof(outbuf));
        {
            long ret = call_supercall(modern, key, SUPERCALL_KPM_CONTROL,
                                      (long)"qc-hide", (long)"status",
                                      (long)outbuf, QC_BUF);
            outkv("ret", ret);
            print_buf();
            return ret < 0 ? 4 : 0;
        }
    }

    if (!ucmp(cmd, "set_uids")) {
        unsigned long i, used = 0;
        const char *prefix = "set_uids ";
        zero(argbuf, sizeof(argbuf));
        while (*prefix && used + 1 < sizeof(argbuf)) argbuf[used++] = *prefix++;
        for (i = 3; i < argc && used + 1 < sizeof(argbuf); i++) {
            unsigned long j = 0, len = ulen(argv[i]);
            if (i > 3 && used + 1 < sizeof(argbuf)) argbuf[used++] = ' ';
            if (len > sizeof(argbuf) - used - 1) len = sizeof(argbuf) - used - 1;
            while (j < len && used + 1 < sizeof(argbuf)) argbuf[used++] = argv[i][j++];
        }
        argbuf[used] = 0;
        zero(outbuf, sizeof(outbuf));
        {
            long ret = call_supercall(modern, key, SUPERCALL_KPM_CONTROL,
                                      (long)"qc-hide", (long)argbuf,
                                      (long)outbuf, QC_BUF);
            outkv("ret", ret);
            print_buf();
            return ret < 0 ? 4 : 0;
        }
    }

    if (!ucmp(cmd, "ctl0")) {
        long ret;
        if (argc < 5) { out("err=ctl0_args\n"); return 2; }
        join_args(argv, 4, argc);
        zero(outbuf, sizeof(outbuf));
        ret = call_supercall(modern, key, SUPERCALL_KPM_CONTROL,
                             (long)argv[3], (long)argbuf, (long)outbuf, QC_BUF);
        outkv("ret", ret);
        print_buf();
        return ret < 0 ? 4 : 0;
    }

    out("err=unknown_cmd\n");
    return 2;
}
