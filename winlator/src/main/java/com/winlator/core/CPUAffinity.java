package com.winlator.core;

import java.io.File;
import java.util.ArrayList;

/**
 * Gal4Android：把 Wine 相关的线程和进程放到性能核心上。
 *
 * 安卓的调度器看到每个线程只占 10%~20% 的 CPU，就把它们放到省电的小核上。但游戏每帧要依次经过
 * 游戏 → Vortek/Gladio → X 服务器 → 屏幕好几步，每一步都在低频小核上排队，帧率就上不去（实测 18~25 帧）。
 *
 * 做法：在 :wine 进程启动游戏前，把本进程所有线程绑定到性能核心。之后新建的线程，以及由这些线程
 * 启动的 Box64/Wine 进程（wineserver、游戏本身）都会继承这个设置。
 */
public final class CPUAffinity {
    static {
        System.loadLibrary("winlator");
    }

    private CPUAffinity() {}

    private static native boolean setThreadAffinity(int tid, int mask);

    /**
     * 性能核心：去掉最高频率最低的那一簇（小核）。所有核心一样快、或读不到频率时返回 0（不绑定）。
     */
    public static int getPerformanceCoreMask() {
        int count = Runtime.getRuntime().availableProcessors();
        int[] maxFreq = new int[count];
        int lowest = Integer.MAX_VALUE, highest = 0;
        for (int cpu = 0; cpu < count; cpu++) {
            String value = FileUtils.readString(new File("/sys/devices/system/cpu/cpu"+cpu+"/cpufreq/cpuinfo_max_freq"));
            try {
                maxFreq[cpu] = value != null ? Integer.parseInt(value.trim()) : 0;
            }
            catch (NumberFormatException e) {
                maxFreq[cpu] = 0;
            }
            if (maxFreq[cpu] <= 0) return 0;
            lowest = Math.min(lowest, maxFreq[cpu]);
            highest = Math.max(highest, maxFreq[cpu]);
        }
        if (lowest == highest) return 0;
        int mask = 0;
        for (int cpu = 0; cpu < count && cpu < 32; cpu++) {
            if (maxFreq[cpu] > lowest) mask |= 1 << cpu;
        }
        return mask;
    }

    /** 把当前进程的所有线程绑定到性能核心，返回绑定的线程数。 */
    public static int pinCurrentProcessToPerformanceCores() {
        int mask = getPerformanceCoreMask();
        if (mask == 0) return 0;
        File[] tasks = new File("/proc/self/task").listFiles();
        if (tasks == null) return 0;
        int pinned = 0;
        for (File task : tasks) {
            try {
                if (setThreadAffinity(Integer.parseInt(task.getName()), mask)) pinned++;
            }
            catch (NumberFormatException e) {}
        }
        return pinned;
    }

    /** 给容器用的核心列表（"4,5,6,7"），与 Container 的 cpuList 格式相同；不需要绑定时返回 null。 */
    public static String getPerformanceCoreList() {
        int mask = getPerformanceCoreMask();
        if (mask == 0) return null;
        ArrayList<String> cpus = new ArrayList<>();
        for (int cpu = 0; cpu < 32; cpu++) if ((mask & (1 << cpu)) != 0) cpus.add(String.valueOf(cpu));
        return String.join(",", cpus);
    }
}
