#ifndef WINLATOR_CPU_AFFINITY_H
#define WINLATOR_CPU_AFFINITY_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/**
 * Pin the calling thread (tid = 0) to non-little performance cores.
 * On 3+ tier SoCs with a distinct prime core and >=2 middle big cores,
 * pins helper/renderer threads to the middle big cores so the prime core
 * remains uncontended for the single-threaded game main thread.
 */
void winlator_pinSelfToBigCores(void);

/**
 * Pin the calling thread (tid = 0) to all non-little performance cores.
 */
void winlator_pinSelfToPerfCores(void);

/**
 * Bump the global affinity epoch (call on Activity resume/focus regain after
 * Android ActivityManager resets process cpusets) so worker threads re-pin.
 */
void winlator_bumpAffinityEpoch(void);

/**
 * Lock-free fast check: re-pins the calling thread to big cores only when the
 * global affinity epoch has advanced since *localEpoch.
 */
void winlator_ensureBigCores(uint32_t* localEpoch);

#ifdef __cplusplus
}
#endif

#endif
