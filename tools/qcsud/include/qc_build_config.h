/*
 * QingcheNG qcsud build-time path configuration.
 *
 * Upstream KernelPatch user_deprecated sources expect these macros from the
 * build system; values are taken from the original libqcsud.so (48,000 B,
 * sha256 97929a64...) so the rebuilt binary keeps identical runtime paths.
 */
#ifndef QC_QCSUSD_BUILD_CONFIG_H
#define QC_QCSUSD_BUILD_CONFIG_H

#define AP_DIR "/data/adb/ap/"
#define AP_BIN_DIR "/data/adb/ap/bin/"
#define ADB_DIR "/data/adb"
#define APATCH_LOG_FLODER "/data/adb/ap/log"
#define EARLY_INIT_LOG_0 "/data/adb/ap/log/early_init_0.log"
#define EARLY_INIT_LOG_1 "/data/adb/ap/log/early_init_1.log"
#define KPATCH_DEV_PATH "/system/bin/kp"
#define KPATCH_DATA_PATH "/data/adb/kpatch"

#endif
