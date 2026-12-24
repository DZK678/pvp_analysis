package dev.pvpanalysis;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.pvpanalysis.core.model.CombatKit;
import dev.pvpanalysis.core.rating.KitStats;
import dev.pvpanalysis.core.rating.StyleCalculator;
import dev.pvpanalysis.core.review.KitDossiers;
import dev.pvpanalysis.core.review.PlayerReviewAnalyzer;
import dev.pvpanalysis.core.technique.Technique;
import dev.pvpanalysis.core.text.Msg;
import dev.pvpanalysis.core.text.Text;
import dev.pvpanalysis.core.text.Texts;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The English fallbacks in {@link Texts} match en_us.json, and uk_ua.json translates every key. */
class TranslationCatalogTest {
    private static final Path LANG = Path.of("src/main/resources/assets/pvp_analysis/lang");
    private static final Pattern ARG = Pattern.compile("%(\\d+\\$)?s");

    private static JsonObject lang(String name) throws IOException {
        return JsonParser.parseString(Files.readString(LANG.resolve(name + ".json"))).getAsJsonObject();
    }

    private static List<Text> catalog() throws IllegalAccessException {
        List<Text> out = new ArrayList<>();
        for (Field f : Texts.class.getFields()) {
            if (Modifier.isStatic(f.getModifiers()) && f.getType() == Text.class) out.add((Text) f.get(null));
        }
        out.addAll(Texts.STYLE_TAGS.values());
        out.addAll(Texts.TECHNIQUE_NAMES.values());
        out.addAll(Texts.KIT_NAMES.values());
        out.addAll(Texts.CONFIDENCE_NAMES.values());
        out.addAll(Texts.KIT_HINTS.values());
        out.addAll(Texts.ADVICE_TIPS.values());
        return out;
    }

    private static int args(String format) {
        Matcher m = ARG.matcher(format);
        int n = 0;
        while (m.find()) n++;
        return n;
    }

    @Test
    void englishFallbacksMatchTheLanguageFile() throws Exception {
        JsonObject en = lang("en_us");
        List<Text> texts = catalog();
        assertTrue(texts.size() > 50, "catalog found");
        for (Text t : texts) {
            assertTrue(en.has(t.key()), "en_us is missing " + t.key());
            assertEquals(t.english(), en.get(t.key()).getAsString(), t.key());
        }
    }

    /** The review shows only the biggest weaknesses: the dossier screen has to say how many at most. */
    @Test
    void weaknessHeaderNamesTheLimit() throws Exception {
        String limit = String.valueOf(PlayerReviewAnalyzer.MAX_WEAKNESSES);
        for (String name : List.of("en_us", "uk_ua")) {
            String header = lang(name).get("screen.pvp_analysis.dossier.weaknesses").getAsString();
            assertTrue(header.contains(limit), name + ": " + header);
            assertEquals(1, args(header), "the target tier");
        }
    }

    @Test
    void ukrainianCoversEveryKeyWithTheSameArguments() throws Exception {
        JsonObject en = lang("en_us");
        JsonObject uk = lang("uk_ua");
        assertEquals(en.keySet(), uk.keySet());
        for (String key : en.keySet()) {
            String english = en.get(key).getAsString();
            String ukrainian = uk.get(key).getAsString();
            assertEquals(args(english), args(ukrainian), key);
            assertFalse(english.matches(".*[\\u0400-\\u04FF].*"), "English text in Cyrillic: " + key);
        }
    }

    @Test
    void everyStyleTagAndTechniqueHasAName() {
        assertEquals(Set.copyOf(StyleCalculator.allTags()), Texts.STYLE_TAGS.keySet());
        assertEquals(Arrays.stream(Technique.values()).map(t -> t.name().toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet()), Texts.TECHNIQUE_NAMES.keySet());
        assertEquals("future tag", Texts.styleTag("future_tag").english(), "a key of a newer version");
    }

    @Test
    void everyKitAndConfidenceHasAName() throws Exception {
        List<String> tabs = new ArrayList<>(List.of(KitDossiers.OVERALL));
        for (CombatKit kit : CombatKit.values()) tabs.add(kit.key);
        assertEquals(tabs, List.copyOf(Texts.KIT_NAMES.keySet()));
        assertEquals(Arrays.stream(KitStats.Confidence.values()).map(c -> c.key).toList(),
                List.copyOf(Texts.CONFIDENCE_NAMES.keySet()));
        assertEquals(List.of("Overall", "Crystal", "Mace", "Spear", "SMP", "Axe & Shield", "Sword"),
                tabs.stream().map(k -> Texts.kit(k).english()).toList());
        JsonObject uk = lang("uk_ua");
        assertEquals(List.of("Загалом", "Кристали", "Булава", "Спис", "SMP", "Сокира й щит", "Меч"),
                tabs.stream().map(k -> uk.get(Texts.kit(k).key()).getAsString()).toList());
        assertEquals("future kit", Texts.kit("future_kit").english(), "a key of a newer version");
    }

    @Test
    void everyKitHasAHint() {
        assertEquals(Arrays.stream(CombatKit.values()).map(k -> k.key).toList(),
                List.copyOf(Texts.KIT_HINTS.keySet()));
        for (CombatKit kit : CombatKit.values()) {
            assertEquals("kit_hint.pvp_analysis." + kit.key, Texts.kitHint(kit.key).key());
        }
    }

    /** Every screen text is really used by the client screen. */
    @Test
    void noUnusedScreenKeys() throws Exception {
        String screen = Files.readString(Path.of("src/main/java/dev/pvpanalysis/client/PvpDossierScreen.java"));
        for (String key : lang("en_us").keySet()) {
            if (key.startsWith("screen.")) assertTrue(screen.contains('"' + key + '"'), "unused: " + key);
        }
    }

    @Test
    void joinSeparatesWithCommasAndAcceptsAnEmptyList() {
        assertEquals("Mobile, Technical, x", Texts.join(List.of(Texts.styleTag("mobile"),
                Texts.styleTag("technical"), Msg.literal("x"))).english());
        assertEquals("Mobile", Texts.join(List.of(Texts.styleTag("mobile"))).english());
        assertEquals("", Texts.join(List.of()).english());
    }

    @Test
    void healAdviceAllowsAGoldenAppleAtFullHealth() throws Exception {
        Text tip = Texts.ADVICE_TIPS.get("heal_efficiency.beginner");
        assertTrue(lang("en_us").get(tip.key()).getAsString().contains("One gapple before a trade is fine"));
        assertTrue(lang("uk_ua").get(tip.key()).getAsString().contains("Яблуко перед розміном не шкодить"));
        assertTrue(Texts.ADVICE_LINE.of(Texts.METRIC_HEAL_EFFICIENCY.of(), tip.of()).english()
                .startsWith("Heal efficiency: One gapple before a trade is fine. "));
    }

    @Test
    void messagesFormatTheirFallback() {
        Msg msg = Texts.ADVICE_LINE.of(Texts.METRIC_MECHANICS.of(), Texts.ADVICE_TIPS.get("crits.beginner").of("20%"));
        assertEquals("Mechanics: Land more crits: jump and hit on the way down, without sprinting. "
                + "Your crit rate is 20%.", msg.english());
        assertEquals("100%", Msg.literal("100%").english(), "literals are not formatted");
        assertEquals("3 ticks", Texts.TICKS.of(3).english());
    }
}
