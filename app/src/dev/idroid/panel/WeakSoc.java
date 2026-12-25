package dev.idroid.panel;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Phones with fewer than four performance cores (e.g. Snapdragon 730/732G: 2 A76 + 6 A55).
 * On them iOS boots with Reduce Transparency, so blur materials cost less GPU time and heat.
 * Unreadable frequencies count as not weak.
 */
final class WeakSoc {
    static boolean detected() {
        long[] max = new long[Runtime.getRuntime().availableProcessors()];
        for (int i = 0; i < max.length; i++) {
            try {
                File f = new File("/sys/devices/system/cpu/cpu" + i + "/cpufreq/cpuinfo_max_freq");
                max[i] = Long.parseLong(new String(Files.readAllBytes(f.toPath()),
                        StandardCharsets.US_ASCII).trim());
            } catch (Exception e) {
                return false;
            }
        }
        return weak(max);
    }

    static boolean weak(long[] max) {
        long lowest = Long.MAX_VALUE;
        for (long m : max) lowest = Math.min(lowest, m);
        int fast = 0;
        for (long m : max) if (m > lowest) fast++;
        return fast > 0 && fast < 4;
    }
}
