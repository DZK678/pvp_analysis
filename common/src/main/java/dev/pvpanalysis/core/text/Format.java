package dev.pvpanalysis.core.text;

import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Numbers and counters as players see them in chat. */
public final class Format {
    private static final int MAX_COUNTS = 12;

    private Format() {
    }

    public static String num(double v) {
        return String.format(Locale.ROOT, v == Math.rint(v) ? "%.0f" : "%.1f", v);
    }

    public static String signed(double v) {
        return String.format(Locale.ROOT, "%+.1f", v);
    }

    public static String pct(double v) {
        return Math.round(v * 100) + "%";
    }

    /** Minutes and seconds, 29:05. */
    public static String clock(long seconds) {
        return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60);
    }

    /** Item counts, most frequent first. */
    public static String counts(Map<String, Integer> map) {
        return mostFrequent(map).map(e -> e.getKey().replace("minecraft:", "") + " ×" + e.getValue())
                .collect(Collectors.joining(", "));
    }

    /** Technique counts, most frequent first. */
    public static Msg techniques(Map<String, Integer> map) {
        return Texts.join(mostFrequent(map)
                .map(e -> Texts.TECHNIQUE_COUNT.of(Texts.technique(e.getKey()), e.getValue())).toList());
    }

    private static Stream<Map.Entry<String, Integer>> mostFrequent(Map<String, Integer> map) {
        return map.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue(Comparator.reverseOrder()))
                .limit(MAX_COUNTS);
    }
}
