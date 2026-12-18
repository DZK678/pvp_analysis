package dev.pvpanalysis.core.text;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Player-facing text that each client can show in its own language: a translation key, the English format used as
 * the fallback (vanilla clients and servers have no mod translations), and arguments that are either plain strings or
 * other messages. A literal has an empty key and is shown as is.
 */
public record Msg(String key, String fallback, List<Object> args) {
    public Msg {
        args = List.copyOf(args);
        for (Object a : args) {
            if (!(a instanceof String) && !(a instanceof Msg)) throw new IllegalArgumentException("Bad argument: " + a);
        }
    }

    /** Numbers and other values become strings; messages stay messages. */
    public static Msg of(String key, String fallback, Object... args) {
        List<Object> list = new ArrayList<>(args.length);
        for (Object a : args) list.add(a instanceof Msg ? a : String.valueOf(a));
        return new Msg(key, fallback, list);
    }

    public static Msg literal(String text) {
        return new Msg("", text, List.of());
    }

    public boolean isLiteral() {
        return key.isEmpty();
    }

    /** The English text, as a vanilla client shows it. */
    public String english() {
        if (isLiteral()) return fallback;
        Object[] values = args.stream().map(a -> a instanceof Msg m ? m.english() : a).toArray();
        return String.format(Locale.ROOT, fallback, values);
    }

    @Override
    public String toString() {
        return english();
    }
}
