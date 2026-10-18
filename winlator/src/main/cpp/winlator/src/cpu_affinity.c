// Gal4Android：把线程绑定到性能核心，见 java/com/winlator/core/CPUAffinity.java。
#define _GNU_SOURCE
#include <jni.h>
#include <sched.h>
#include <sys/types.h>

JNIEXPORT jboolean JNICALL
Java_com_winlator_core_CPUAffinity_setThreadAffinity(JNIEnv *env, jclass obj, jint tid, jint mask) {
    cpu_set_t set;
    CPU_ZERO(&set);
    for (int cpu = 0; cpu < 32; cpu++) {
        if (mask & (1 << cpu)) CPU_SET(cpu, &set);
    }
    return sched_setaffinity((pid_t)tid, sizeof(set), &set) == 0;
}

