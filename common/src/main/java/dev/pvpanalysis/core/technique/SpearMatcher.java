package dev.pvpanalysis.core.technique;

import java.util.List;

/**
 * Recognises spears by item id, so a backport mod on 1.21.1 works without a dependency. Patterns are globs where
 * {@code *} stands for any run of characters: {@code minecraft:*_spear}, {@code *:spear}.
 */
public final class SpearMatcher {
    private SpearMatcher() {
    }

    public static boolean matches(String itemId, List<String> patterns) {
        if (patterns == null) return false;
        for (String p : patterns) {
            if (p != null && glob(p, 0, itemId, 0)) return true;
        }
        return false;
    }

    /** Valid pattern: namespace and path made of id characters and {@code *}. */
    public static boolean isValidPattern(String p) {
        return p != null && p.matches("[a-z0-9_.*-]+:[a-z0-9_./*-]+");
    }

    private static boolean glob(String p, int pi, String s, int si) {
        while (pi < p.length()) {
            char c = p.charAt(pi);
            if (c == '*') {
                while (pi < p.length() && p.charAt(pi) == '*') pi++;
                if (pi == p.length()) return true;
                for (int i = si; i <= s.length(); i++) {
                    if (glob(p, pi, s, i)) return true;
                }
                return false;
            }
            if (si >= s.length() || s.charAt(si) != c) return false;
            pi++;
            si++;
        }
        return si == s.length();
    }
}
