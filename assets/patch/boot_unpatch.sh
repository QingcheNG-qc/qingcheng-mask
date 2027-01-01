#!/system/bin/sh
#######################################################################################
# APatch Boot Image Unpatcher
#######################################################################################

ARCH=$(getprop ro.product.cpu.abi)

# Load utility functions
. ./util_functions.sh

echo "****************************"
echo " APatch Boot Image Unpatcher"
echo "****************************"

BOOTIMAGE=$1
shift 1   # remaining "$@" are optional kptools args (do not re-pass the image path)

[ -e "$BOOTIMAGE" ] || { echo "- $BOOTIMAGE does not exist!"; exit 1; }

echo "- Target image: $BOOTIMAGE"

  # Check for dependencies

command -v ./kptools >/dev/null 2>&1 || { echo "- Command kptools not found!"; exit 1; }

if [ ! -f kernel ]; then
echo "- Unpacking boot image"

set -x
./kptools unpack "$BOOTIMAGE" "$@"
patch_rc=$?
if [ $patch_rc -ne 0 ]; then
    >&2 echo "- Unpack error: $patch_rc"
    exit $patch_rc
  fi
fi

if ! ./kptools -i kernel -l | grep -q 'patched=false'; then
	echo "- kernel has been patched "
  # new-boot.img is the PATCHED output, NOT a stock backup. Never flash it as a recovery image.
  if [ -f "ori.img" ] && [ ! -L "ori.img" ]; then
    # Never trust a bare cwd file: it may be a stale backup or from the other A/B slot.
    OK=0
    if [ -f "ori.img.sha256" ] && [ -f "ori.img.slot" ] \
       && command -v sha256sum >/dev/null 2>&1; then
      sha256sum -c ori.img.sha256 >/dev/null 2>&1 \
        && [ "$(cat ori.img.slot 2>/dev/null)" = "$(getprop ro.boot.slot_suffix 2>/dev/null)" ] \
        && OK=1
    fi
    case "$(head -c 8 ori.img 2>/dev/null)" in
      ANDROID!*|VNDRBOOT*) ;;
      *) OK=0 ;;
    esac
    if [ $OK -ne 1 ]; then
      >&2 echo "- ori.img has no valid SHA/slot/magic binding; refusing to flash it"
      exit 1
    fi
    echo "- found verified original backup ori.img, use it for recovery"
    flash_image ori.img "$BOOTIMAGE" || { >&2 echo "- Flash original backup failed"; exit 1; }
    echo "- Flash successful (stock backup restored)"
    exit 0
  fi
  if [ -f "new-boot.img" ]; then
    >&2 echo "- only patched new-boot.img exists; refusing to flash it as stock"
    exit 1
  fi
    mv kernel kernel.ori
    echo "- Unpatching kernel"
    ./kptools -u --image kernel.ori --out kernel "$@"
    unpatch_rc=$?
    if [ $unpatch_rc -ne 0 ]; then
      >&2 echo "- Unpatch error: $unpatch_rc"
      exit $unpatch_rc
    fi
    echo "- Repacking boot image"
    ./kptools repack "$BOOTIMAGE"
    repack_rc=$?
    if [ $repack_rc -ne 0 ]; then
      >&2 echo "- Repack error: $repack_rc"
      exit $repack_rc
    fi
    [ -s new-boot.img ] || { >&2 echo "- Repack produced no image"; exit 1; }

else
  echo "- no need unpatch"
  exit 0
fi



if [ -f "new-boot.img" ]; then
  echo "- Flashing repacked image"
  flash_image new-boot.img "$BOOTIMAGE"
  flash_rc=$?
  if [ $flash_rc -ne 0 ]; then
    >&2 echo "- Flash error: $flash_rc"
    exit $flash_rc
  fi
fi

echo "- Flash successful"
