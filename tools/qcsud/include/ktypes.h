#ifndef _KP_KTYPES_H_
#define _KP_KTYPES_H_
#include <stdint.h>
#include <stdbool.h>
#include <sys/types.h>
#include <linux/types.h>

#ifndef __user
#define __user
#endif
#ifndef __must_check
#define __must_check
#endif
#ifndef __cold
#define __cold
#endif
#ifndef asmlinkage
#define asmlinkage
#endif

typedef uint8_t u8;
typedef uint16_t u16;
typedef uint32_t u32;
typedef uint64_t u64;
typedef int8_t s8;
typedef int16_t s16;
typedef int32_t s32;
typedef int64_t s64;
#endif
