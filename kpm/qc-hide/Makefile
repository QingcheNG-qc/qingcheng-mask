# Build against KernelPatch headers. No kernel source tree required.
#   export TARGET_COMPILE=aarch64-none-elf-
#   export KP_DIR=/path/to/KernelPatch
#   make
#   kptools -l -M qc-hide.kpm       # parse .kpm.info metadata
#   sha256sum qc-hide.kpm           # integrity, never trust -l alone
ifndef TARGET_COMPILE
    $(error TARGET_COMPILE not set; use aarch64-none-elf-)
endif

ifndef KP_DIR
    KP_DIR = ../../../KernelPatch
endif

CC = $(TARGET_COMPILE)gcc

# Matches KernelPatch kpms/demo-syscallhook/Makefile layout.
INCLUDE_DIRS := . include patch/include linux/include linux/arch/arm64/include linux/tools/arch/arm64/include
INCLUDE_FLAGS := $(foreach dir,$(INCLUDE_DIRS),-I$(KP_DIR)/kernel/$(dir))

# No -Werror: unused udata/reserved params in the skeleton are intentional.
CFLAGS += -Wall -Wextra -O2 -fno-stack-protector -fno-asynchronous-unwind-tables

objs := qc_hide.o

all: qc-hide.kpm

qc-hide.kpm: $(objs)
	$(CC) -r -o $@ $^

%.o: %.c
	$(CC) $(CFLAGS) $(INCLUDE_FLAGS) -c -o $@ $<

verify: qc-hide.kpm
	kptools -l -M qc-hide.kpm
	sha256sum qc-hide.kpm

.PHONY: clean verify
clean:
	rm -f *.kpm *.o
