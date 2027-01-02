/*
 * qcapd - QingcheNG su daemon (userspace, GPL-2.0-or-later).
 *
 * The KernelPatch kernel redirects an authorized su exec here. Three roles:
 *   qcapd -V                  version probe for the manager's apd detection;
 *                             must never fall through to an interactive shell.
 *   qcapd -s <key> <event>    boot lifecycle. When the marker
 *                             /data/adb/qingcheng/own_lifecycle exists, or when
 *                             qcapd itself is installed at FP_APD, it runs the
 *                             module scripts itself; otherwise it delegates to
 *                             /data/adb/apd so module handling keeps working.
 *   qcapd [su options]        su request: the kernel already committed the
 *                             su credentials, so make sure we are root and exec
 *                             the requested shell/command.
 *
 * Shipped as assets and installed to /data/adb/apd (the FP-derived kpimg's
 * default su redirect target) by KpmControlRepository.installBootPolicy().
 */
#include <dirent.h>
#include <errno.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <grp.h>
#include <sys/stat.h>
#include <sys/wait.h>

#define FP_APD "/data/adb/apd"
#define SHELL_PATH "/system/bin/sh"
#define ROOT_PATH "/system/bin:/system/xbin:/vendor/bin:/sbin:/product/bin"
#define MODULES_DIR "/data/adb/modules"
#define OWN_LIFECYCLE "/data/adb/qingcheng/own_lifecycle"

static void die(const char *msg)
{
    fprintf(stderr, "qcapd: %s: %s\n", msg, strerror(errno));
    _exit(127);
}

static void ensure_root(void)
{
    setgroups(0, NULL);
    if (getuid() != 0) {
        if (setresgid(0, 0, 0)) die("setresgid");
        if (setresuid(0, 0, 0)) die("setresuid");
    }
}

static void run_script(const char *path)
{
    if (access(path, R_OK) != 0) return;
    pid_t pid = fork();
    if (pid == 0) {
        clearenv();
        setenv("PATH", ROOT_PATH, 1);
        /* Root scripts inherit the caller's umask (0077 when started from an
         * app); reset it so files they create are not left root-only 0600. */
        umask(0022);
        execl(SHELL_PATH, "sh", path, (char *)NULL);
        _exit(127);
    }
}

/* Runs <stage>.sh from every enabled module, Magisk-style. */
static void run_modules(const char *stage)
{
    DIR *d = opendir(MODULES_DIR);
    struct dirent *de;
    if (!d) return;
    while ((de = readdir(d))) {
        char dir[512];
        char script[560];
        char flag[560];
        if (de->d_name[0] == '.') continue;
        snprintf(dir, sizeof(dir), MODULES_DIR "/%s", de->d_name);
        snprintf(flag, sizeof(flag), "%s/disable", dir);
        if (access(flag, F_OK) == 0) continue;
        snprintf(flag, sizeof(flag), "%s/remove", dir);
        if (access(flag, F_OK) == 0) continue;
        snprintf(script, sizeof(script), "%s/%s.sh", dir, stage);
        run_script(script);
    }
    closedir(d);
    while (waitpid(-1, NULL, 0) > 0) { }
}

static void run_shell(int argc, char **argv)
{
    char *cmd = NULL;
    int i;
    for (i = 1; i < argc; i++) {
        if (strcmp(argv[i], "-c") == 0 && i + 1 < argc) {
            cmd = argv[i + 1];
            break;
        }
    }
    clearenv();
    setenv("PATH", ROOT_PATH, 1);
    setenv("HOME", "/data/adb", 1);
    setenv("USER", "root", 1);
    setenv("SHELL", SHELL_PATH, 1);
    /* su requests are redirected here from the calling app process and inherit
     * its umask 0077. Reset to 0022 so files created by the root shell (e.g.
     * kptools' new-boot.img) are not root:root 0600 and unreadable by the app. */
    umask(0022);
    if (cmd) {
        execl(SHELL_PATH, "sh", "-c", cmd, (char *)NULL);
    } else {
        execl(SHELL_PATH, "sh", (char *)NULL);
    }
    die("exec sh");
}

/* True when this executable already lives at FP_APD. Delegating to FP_APD in
 * that case would execv() ourselves forever and hang the boot init.rc hook. */
static int is_fp_apd_self(void)
{
    struct stat self_st, fp_st;
    if (stat("/proc/self/exe", &self_st) != 0) return 0;
    if (stat(FP_APD, &fp_st) != 0) return 0;
    return self_st.st_dev == fp_st.st_dev && self_st.st_ino == fp_st.st_ino;
}

int main(int argc, char **argv)
{
    /* Version probe: KsuCli.isLegacyKernelPatchActive() runs `apd -V`. Without
     * this branch qcapd would fall through to run_shell() and exec an
     * interactive sh, hanging the root shell job. */
    if (argc >= 2 && (strcmp(argv[1], "-V") == 0 || strcmp(argv[1], "--version") == 0)) {
        fprintf(stdout, "qcapd (apd-compatible) 1.0, KernelPatch su daemon\n");
        return 0;
    }
    if (argc >= 2 && strcmp(argv[1], "-s") == 0) {
        const char *event = argc >= 4 ? argv[3] : "";
        if (access(OWN_LIFECYCLE, F_OK) == 0 || is_fp_apd_self()) {
            ensure_root();
            if (strcmp(event, "post-fs-data") == 0) {
                run_modules("post-fs-data");
            } else if (strcmp(event, "services") == 0) {
                run_modules("service");
            } else if (strcmp(event, "boot-completed") == 0) {
                run_modules("boot-completed");
            }
            return 0;
        }
        /* Boot lifecycle: keep using FolkPatch's daemon for module handling. */
        execv(FP_APD, argv);
        return 0; /* no FP apd: nothing to do */
    }
    ensure_root();
    run_shell(argc, argv);
    return 0;
}
