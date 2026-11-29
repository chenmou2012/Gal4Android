#define _GNU_SOURCE
#include "cpu_affinity.h"

#include <jni.h>
#include <pthread.h>
#include <sched.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <time.h>
#include <unistd.h>

static pthread_once_t affinityOnce = PTHREAD_ONCE_INIT;
static uint32_t helperBigCoreMask = 0;
static uint32_t allPerfCoreMask = 0;
static _Atomic uint32_t affinityEpoch = 1;
static __thread time_t lastAffinityVerifySec = 0;

static void detectBigCoreMask(void) {
    int count = (int)sysconf(_SC_NPROCESSORS_CONF);
    if (count <= 0) return;
    if (count > 32) count = 32;

    long maxFreq[32] = {0};
    long lowest = 0, highest = 0;
    for (int cpu = 0; cpu < count; cpu++) {
        char path[96];
        snprintf(path, sizeof(path), "/sys/devices/system/cpu/cpu%d/cpufreq/cpuinfo_max_freq", cpu);
        FILE* f = fopen(path, "r");
        if (!f) return;
        char buf[32];
        size_t n = fread(buf, 1, sizeof(buf) - 1, f);
        fclose(f);
        if (n == 0) return;
        buf[n] = '\0';
        long freq = strtol(buf, NULL, 10);
        if (freq <= 0) return;
        maxFreq[cpu] = freq;
        if (lowest == 0 || freq < lowest) lowest = freq;
        if (freq > highest) highest = freq;
    }

    if (lowest == highest) return;

    uint32_t perfMask = 0;
    uint32_t midMask = 0;
    int primeCount = 0;
    int midCount = 0;
    int highestMidCpu = -1;
    long highestMidFreq = 0;
    for (int cpu = 0; cpu < count; cpu++) {
        if (maxFreq[cpu] > lowest) {
            perfMask |= (1u << cpu);
            if (maxFreq[cpu] == highest) {
                primeCount++;
            } else {
                midMask |= (1u << cpu);
                midCount++;
                if (maxFreq[cpu] >= highestMidFreq) {
                    highestMidFreq = maxFreq[cpu];
                    highestMidCpu = cpu;
                }
            }
        }
    }

    // On 1+3+4 SoCs (e.g. Kirin 9000), CPUAffinity.getGameCoreMask() reserves the prime core
    // plus highestMidCpu (cpu6,7) for the game; keep Wine/Vortek/GLThread on the other big cores
    // (cpu4,5) so helper threads never contend with the game main thread on cpu6.
    if (primeCount == 1 && midCount >= 3 && highestMidCpu >= 0) {
        midMask &= ~(1u << highestMidCpu);
    }

    allPerfCoreMask = perfMask;
    helperBigCoreMask = (midCount >= 2) ? midMask : perfMask;
}

static void pinSelfToMask(uint32_t mask) {
    if (mask == 0) return;

    cpu_set_t set;
    CPU_ZERO(&set);
    for (int cpu = 0; cpu < 32; cpu++) {
        if (mask & (1u << cpu)) CPU_SET(cpu, &set);
    }
    sched_setaffinity(0, sizeof(set), &set);
}

void winlator_pinSelfToBigCores(void) {
    pthread_once(&affinityOnce, detectBigCoreMask);
    pinSelfToMask(helperBigCoreMask);
}

void winlator_pinSelfToPerfCores(void) {
    pthread_once(&affinityOnce, detectBigCoreMask);
    pinSelfToMask(allPerfCoreMask);
}

void winlator_bumpAffinityEpoch(void) {
    atomic_fetch_add_explicit(&affinityEpoch, 1u, memory_order_release);
}

static void verifyBigCoreAffinityIfDrifted(void) {
    pthread_once(&affinityOnce, detectBigCoreMask);
    if (helperBigCoreMask == 0) return;

    cpu_set_t current;
    CPU_ZERO(&current);
    if (sched_getaffinity(0, sizeof(current), &current) != 0) {
        pinSelfToMask(helperBigCoreMask);
        return;
    }

    uint32_t curMask = 0;
    for (int cpu = 0; cpu < 32; cpu++) {
        if (CPU_ISSET(cpu, &current)) curMask |= (1u << cpu);
    }
    if ((curMask & ~helperBigCoreMask) != 0 || curMask == 0) {
        pinSelfToMask(helperBigCoreMask);
    }
}

void winlator_ensureBigCores(uint32_t* localEpoch) {
    uint32_t current = atomic_load_explicit(&affinityEpoch, memory_order_acquire);
    if (*localEpoch != current) {
        winlator_pinSelfToBigCores();
        *localEpoch = current;
        struct timespec ts;
        if (clock_gettime(CLOCK_MONOTONIC_COARSE, &ts) == 0) lastAffinityVerifySec = ts.tv_sec;
        return;
    }

    // Huawei/Android cpuset transitions can asynchronously reset thread affinity to 0-7
    // without triggering onResume; verify once every 2s via fast VDSO clock_gettime.
    struct timespec ts;
    if (clock_gettime(CLOCK_MONOTONIC_COARSE, &ts) == 0 && (ts.tv_sec - lastAffinityVerifySec) >= 2) {
        lastAffinityVerifySec = ts.tv_sec;
        verifyBigCoreAffinityIfDrifted();
    }
}

JNIEXPORT void JNICALL
Java_com_winlator_core_CPUAffinity_pinCurrentThreadToBigCores(JNIEnv* env, jclass clazz) {
    (void)env;
    (void)clazz;
    winlator_pinSelfToBigCores();
}

JNIEXPORT void JNICALL
Java_com_winlator_core_CPUAffinity_pinCurrentThreadToPerfCores(JNIEnv* env, jclass clazz) {
    (void)env;
    (void)clazz;
    winlator_pinSelfToPerfCores();
}

JNIEXPORT void JNICALL
Java_com_winlator_core_CPUAffinity_bumpAffinityEpoch(JNIEnv* env, jclass clazz) {
    (void)env;
    (void)clazz;
    winlator_bumpAffinityEpoch();
}

JNIEXPORT jint JNICALL
Java_com_winlator_core_CPUAffinity_getAffinityEpoch(JNIEnv* env, jclass clazz) {
    (void)env;
    (void)clazz;
    return (jint)atomic_load_explicit(&affinityEpoch, memory_order_acquire);
}

JNIEXPORT void JNICALL
Java_com_winlator_core_CPUAffinity_verifyCurrentThreadOnBigCores(JNIEnv* env, jclass clazz) {
    (void)env;
    (void)clazz;
    verifyBigCoreAffinityIfDrifted();
}
