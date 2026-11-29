package com.winlator.core;

import java.io.File;
import java.util.ArrayList;

/**
 * Gal4Android：把 Wine 相关的线程和进程放到性能核心上。
 *
 * 安卓的调度器看到每个线程只占 10%~20% 的 CPU，就把它们放到省电的小核上。但游戏每帧要依次经过
 * 游戏 → Vortek/Gladio → X 服务器 → 屏幕好几步，每一步都在低频小核上排队，帧率就上不去（实测 18~25 帧）。
 *
 * 做法：把性能核心写进容器的核心列表（cpuList），由 Wine 在游戏进程里自己设置亲和性。
 * 注意：在 :wine 进程里用 sched_setaffinity 去改别的进程（甚至本进程的线程）在华为的内核上会返回成功但不生效，
 * 只有进程自己设置的才有效，所以交给 Wine。
 */
public final class CPUAffinity {
    static {
        System.loadLibrary("winlator");
    }

    private CPUAffinity() {}

    /** Pin the calling native/Java thread (tid = 0) to non-little big cores. */
    public static native void pinCurrentThreadToBigCores();

    /** Pin the calling native/Java thread (tid = 0) to all non-little performance cores. */
    public static native void pinCurrentThreadToPerfCores();

    /** Notify worker/renderer threads to re-pin after ActivityManager resets cpusets. */
    public static native void bumpAffinityEpoch();

    /** Read the current affinity epoch for lock-free per-thread checks. */
    public static native int getAffinityEpoch();

    /** Re-pin calling thread to big cores if OS cpuset reset its affinity mask. */
    public static native void verifyCurrentThreadOnBigCores();

    private static int[] readMaxFrequencies() {
        int count = Runtime.getRuntime().availableProcessors();
        int[] maxFreq = new int[count];
        for (int cpu = 0; cpu < count; cpu++) {
            String value = FileUtils.readString(new File("/sys/devices/system/cpu/cpu"+cpu+"/cpufreq/cpuinfo_max_freq"));
            try {
                maxFreq[cpu] = value != null ? Integer.parseInt(value.trim()) : 0;
            }
            catch (NumberFormatException e) {
                maxFreq[cpu] = 0;
            }
            if (maxFreq[cpu] <= 0) return null;
        }
        return maxFreq;
    }

    private static String formatCoreList(int mask) {
        if (mask == 0) return null;
        ArrayList<String> cpus = new ArrayList<>();
        for (int cpu = 0; cpu < 32; cpu++) if ((mask & (1 << cpu)) != 0) cpus.add(String.valueOf(cpu));
        return String.join(",", cpus);
    }

    /**
     * 性能核心：去掉最高频率最低的那一簇（小核）。所有核心一样快、或读不到频率时返回 0（不绑定）。
     */
    public static int getPerformanceCoreMask() {
        int[] maxFreq = readMaxFrequencies();
        if (maxFreq == null) return 0;
        int lowest = Integer.MAX_VALUE, highest = 0;
        for (int freq : maxFreq) {
            lowest = Math.min(lowest, freq);
            highest = Math.max(highest, freq);
        }
        if (lowest == highest) return 0;
        int mask = 0;
        for (int cpu = 0; cpu < maxFreq.length && cpu < 32; cpu++) {
            if (maxFreq[cpu] > lowest) mask |= 1 << cpu;
        }
        return mask;
    }

    /**
     * 游戏进程核心掩码：在 3 档大小核（1+3+4 等）上只包含超大核与 1 颗大核，避免调度器把
     * 主线程长期留在中大核上不用超大核；2 档大小核则返回全部非小核。
     */
    public static int getGameCoreMask() {
        int[] maxFreq = readMaxFrequencies();
        if (maxFreq == null) return 0;
        int lowest = Integer.MAX_VALUE, highest = 0;
        for (int freq : maxFreq) {
            lowest = Math.min(lowest, freq);
            highest = Math.max(highest, freq);
        }
        if (lowest == highest) return 0;

        int primeMask = 0, primeCount = 0;
        int bestBigCpu = -1, bestBigFreq = 0;
        for (int cpu = 0; cpu < maxFreq.length && cpu < 32; cpu++) {
            int freq = maxFreq[cpu];
            if (freq == highest) {
                primeMask |= 1 << cpu;
                primeCount++;
            }
            else if (freq > lowest && freq >= bestBigFreq) {
                bestBigFreq = freq;
                bestBigCpu = cpu;
            }
        }
        if (bestBigCpu < 0) return primeMask; // 2-tier SoC: all non-little cores are at highest.
        if (primeCount >= 2) return primeMask;
        return primeMask | (1 << bestBigCpu);
    }

    /** 给容器用的全部性能核心列表（"4,5,6,7"），与 Container 的 cpuList 格式相同；不需要绑定时返回 null。 */
    public static String getPerformanceCoreList() {
        return formatCoreList(getPerformanceCoreMask());
    }

    /** 给单核敏感的游戏进程用的核心列表（如 1+3+4 架构上的 "6,7"）。 */
    public static String getGameCoreList() {
        return formatCoreList(getGameCoreMask());
    }
}
