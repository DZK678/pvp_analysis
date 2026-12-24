package dev.pvpanalysis;

import dev.pvpanalysis.core.review.PlayerReview;
import dev.pvpanalysis.core.text.Msg;
import dev.pvpanalysis.core.text.Texts;

import java.util.List;

/** Which coaching tips a review gives, by their keys, so tests do not depend on the wording. */
final class Tips {
    private static final String PREFIX = "advice.pvp_analysis.";

    private Tips() {
    }

    /** The keys without the prefix, such as crits.beginner, in the order of the weaknesses. */
    static List<String> of(PlayerReview r) {
        return r.advice.stream().filter(m -> m.key().equals(Texts.ADVICE_LINE.key()))
                .map(m -> ((Msg) m.args().get(1)).key().substring(PREFIX.length())).toList();
    }

    /** Whether there is a tip of this variant, at any level and on any tab. */
    static boolean has(PlayerReview r, String variant) {
        return of(r).stream().anyMatch(k -> k.equals(variant) || k.startsWith(variant + "."));
    }
}
