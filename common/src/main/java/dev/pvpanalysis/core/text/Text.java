package dev.pvpanalysis.core.text;

/** A translatable message template from {@link Texts}. */
public record Text(String key, String english) {
    public Msg of(Object... args) {
        return Msg.of(key, english, args);
    }
}
