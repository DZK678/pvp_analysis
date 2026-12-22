package dev.pvpanalysis;

import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.CombatKit;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.model.Outcome;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.rating.FightProcessor;
import dev.pvpanalysis.core.review.DossierView;
import dev.pvpanalysis.core.review.KitDossiers;
import dev.pvpanalysis.core.review.PlayerReviewAnalyzer;
import dev.pvpanalysis.core.text.Msg;
import dev.pvpanalysis.core.text.Texts;
import dev.pvpanalysis.network.OpenDossierPayload;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpenDossierPayloadTest {
    private final PvpConfig c = new PvpConfig();

    static PlayerProfile profile(PvpConfig c, int fights, double level) {
        PlayerProfile p = new PlayerProfile(UUID.randomUUID(), "Alex", 1000);
        for (int i = 0; i < fights; i++) {
            FightSample s = new FightSample();
            s.damageRatio = s.mechanics = s.efficiency = s.consistency = level;
            s.style.putAll(java.util.Map.of("mace", 0.9, "crit", 0.8, "spear", 0.7));
            s.critRate = 0.5;
            s.maxCombo = 4;
            s.avgAttackCharge = 0.8;
            s.chargedHits = 10;
            s.avgRetotemTicks = 12.0;
            s.retotems = 1;
            s.defense = 0.3;
            p.samples.add(s);
        }
        p.validFights = fights;
        p.wins = fights;
        p.techniqueTotals.put("stun_slam", 3);
        p.techniqueTotals.put("pearl_mace", 1);
        p.techniqueTotals.put("shield_parry", 2);
        FightProcessor.recompute(p, c);
        return p;
    }

    private DossierView view(PlayerProfile p) {
        return DossierView.of(p, PlayerReviewAnalyzer.analyze(p, c), c);
    }

    private static DossierView roundTrip(DossierView v) {
        return roundTrip(overallOnly(v)).overall();
    }

    private static KitDossiers roundTrip(KitDossiers d) {
        FriendlyByteBuf buf = encoded(d);
        KitDossiers decoded = OpenDossierPayload.CODEC.decode(buf).dossiers();
        assertEquals(0, buf.readableBytes(), "the whole payload is read");
        return decoded;
    }

    private static FriendlyByteBuf encoded(KitDossiers d) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        OpenDossierPayload.CODEC.encode(buf, new OpenDossierPayload(d));
        return buf;
    }

    private static KitDossiers overallOnly(DossierView v) {
        return new KitDossiers(v, List.of(), KitDossiers.OVERALL);
    }

    /** Every kit with everything measured, every technique, and weaknesses in need of long tips. */
    static PlayerProfile veteran() {
        PlayerProfile p = new PlayerProfile(UUID.randomUUID(), "SixteenLetters_1", 1234.56);
        for (CombatKit kit : CombatKit.values()) {
            for (int i = 0; i < 6; i++) {
                FightSample s = KitStatsTest.add(p, kit, Outcome.LOSS, 0.31, 1);
                s.critRate = 0.123;
                s.critScore = s.comboScore = 0.2;
                s.maxCombo = 2;
                s.avgAttackCharge = 0.61;
                s.chargedHits = 10;
                s.avgRetotemTicks = 33.3;
                s.retotems = s.failedRetotems = 1;
                s.defense = 0.1;
                s.healEfficiency = 0.2;
                s.debuffsThrown = s.debuffMisses = 3;
                for (String coefficient : List.of("mace", "shield_breaking", "crit", "totem_reliance", "aggression",
                        "explosives", "ranged", "combo", "mobility", "sustain", "technique", "elytra_mace", "spear",
                        "shield_parry", "retotem_speed", "cart", "attack_discipline", "jump_reset")) {
                    s.style.put(coefficient, 0.9);
                }
                s.techniques = new TreeMap<>();
                Texts.TECHNIQUE_NAMES.keySet().forEach(k -> s.techniques.put(k, 1234));
                s.techniques.forEach((k, v) -> p.techniqueTotals.merge(k, v, Integer::sum));
            }
        }
        FightProcessor.recompute(p, new PvpConfig());
        return p;
    }

    @Test
    void rankedPlayerSurvivesTheRoundTrip() {
        DossierView v = view(profile(c, 12, 0.6));
        assertFalse(v.metrics().isEmpty());
        assertFalse(v.recommendations().isEmpty());
        assertEquals(v, roundTrip(v));
    }

    @Test
    void middleTierSurvivesTheRoundTrip() {
        DossierView v = view(profile(c, 12, 0.72));
        assertEquals("MT3", v.tier());
        assertEquals("HT3", v.nextTier());
        DossierView decoded = roundTrip(v);
        assertEquals(v, decoded);
        assertEquals("MT3", decoded.tier());
    }

    @Test
    void unmeasuredValuesStayNull() {
        DossierView v = view(new PlayerProfile(UUID.randomUUID(), "Newbie", 1000));
        assertEquals("UNRANKED", v.tier());
        assertEquals("LT6", v.provisionalTier());
        assertTrue(v.metrics().stream().noneMatch(DossierView.Metric::measured), "nothing is measured yet");
        DossierView decoded = roundTrip(v);
        assertEquals(v, decoded);
        assertNull(decoded.metrics().get(0).value());
        assertNull(decoded.metrics().get(0).score());
    }

    @Test
    void viewCarriesTierProgressAndMetrics() {
        DossierView v = view(profile(c, 12, 0.6));
        assertEquals(v.tier(), roundTrip(v).tier());
        assertNull(v.provisionalTier());
        assertTrue(v.tierProgress() >= 0 && v.tierProgress() <= 1);
        DossierView.Metric mace = metric(v, "mace_techniques");
        assertEquals("4", mace.value().english());
        assertEquals(List.of("Stun Slam ×3", "Pearl Mace ×1"), mace.details().stream().map(Msg::english).toList());
        assertEquals(Texts.technique("stun_slam"), mace.details().get(0).args().get(0), "translated on the client");
        assertFalse(v.styleTags().isEmpty());
        assertTrue(v.styleTags().stream().allMatch(t -> t.key().startsWith("style.pvp_analysis.")));
        assertEquals("2", metric(v, "shield_parries").value().english());
        assertEquals("12.0 ticks", metric(v, "retotem").value().english());
        assertEquals("metric.pvp_analysis.retotem", metric(v, "retotem").label().key());
        assertFalse(metric(v, "heal_efficiency").measured(), "no heals, so N/A");
        assertFalse(metric(v, "spear_techniques").measured());
    }

    @Test
    void critsAreAlwaysNeutral() {
        // Crits are an informational part of Mechanics, never a review metric: no bar on a scale of their own
        DossierView.Metric combo = metric(view(stylist(0.15, 0.4, 0.9)), "crit_rate");
        assertEquals("15%", combo.value().english());
        assertNull(combo.score(), "a combo fighter");
        assertNull(metric(view(stylist(0.15, 0.4, 0.5)), "crit_rate").score(), "below the target");
        assertNull(metric(view(stylist(0.3, 0.75, 0.2)), "crit_rate").score(), "a crit fighter");
        assertNull(metric(view(stylist(0.5, 0.95, 1.0)), "crit_rate").score(), "good at both");
        DossierView.Metric old = metric(view(stylist(0.3, null, null)), "crit_rate");
        assertTrue(old.measured(), "a fight from before still shows its value");
        assertNull(old.score());
    }

    /** Skill 600, so the review targets LT3 (0.63). */
    private PlayerProfile stylist(double critRate, Double critScore, Double comboScore) {
        PlayerProfile p = profile(c, 12, 0.6);
        for (FightSample s : p.samples) {
            s.critRate = critRate;
            s.critScore = critScore;
            s.comboScore = comboScore;
            s.maxCombo = 1;
        }
        return p;
    }

    @Test
    void longDataIsCutWhenWrittenAndRefusedWhenRead() {
        DossierView v = view(profile(c, 12, 0.6));
        List<Msg> many = new ArrayList<>(Collections.nCopies(100, Msg.literal("x".repeat(2000))));
        DossierView big = new DossierView(v.uuid(), v.name(), v.tier(), v.provisionalTier(), v.fightsToRank(),
                v.nextTier(), v.targetTier(), v.tierProgress(), v.pointsToNextTier(), v.skill(), v.elo(),
                v.peakElo(), v.validFights(), v.wins(), v.losses(), v.draws(), v.targetScore(), v.styleTags(),
                v.metrics(), v.strengths(), v.weaknesses(), many);
        DossierView decoded = roundTrip(big);
        assertEquals(32, decoded.recommendations().size());
        assertEquals(512, decoded.recommendations().get(0).fallback().length());

        // Rewrite the first list length (style tags) to a huge value
        DossierView noTags = new DossierView(v.uuid(), v.name(), v.tier(), v.provisionalTier(), v.fightsToRank(),
                v.nextTier(), v.targetTier(), v.tierProgress(), v.pointsToNextTier(), v.skill(), v.elo(),
                v.peakElo(), v.validFights(), v.wins(), v.losses(), v.draws(), v.targetScore(), List.of(),
                List.of(), List.of(), List.of(), List.of());
        FriendlyByteBuf forged = encoded(overallOnly(noTags));
        int listsStart = forged.writerIndex() - 6; // five lists of the view and the kits
        forged.writerIndex(listsStart);
        forged.writeVarInt(1_000_000);
        assertThrows(DecoderException.class, () -> OpenDossierPayload.CODEC.decode(forged));
    }

    @Test
    void idNamesTheFormatVersion() {
        assertEquals("pvp_analysis:open_dossier_v3", OpenDossierPayload.TYPE.id().toString());
    }

    @Test
    void everyTabSurvivesTheRoundTrip() {
        KitDossiers d = KitDossiers.of(veteran(), c, "axe_shield");
        assertEquals(CombatKit.values().length, d.kits().size());
        KitDossiers decoded = roundTrip(d);
        assertEquals(d, decoded);
        assertEquals("axe_shield", decoded.selected());
        assertEquals("kit.pvp_analysis.axe_shield", decoded.tab("axe_shield").label().key(), "translated on the client");
    }

    @Test
    void playerWithoutKitsHasNoTabs() {
        KitDossiers decoded = roundTrip(KitDossiers.of(profile(c, 12, 0.6), c, "sword"));
        assertEquals(List.of(), decoded.kits());
        assertEquals("overall", decoded.selected());
    }

    @Test
    void unknownSelectedKeyFallsBackToOverall() {
        KitDossiers d = KitDossiers.of(veteran(), c, "sword");
        FriendlyByteBuf buf = encoded(d);
        assertEquals("sword", buf.readUtf());
        FriendlyByteBuf forged = new FriendlyByteBuf(Unpooled.buffer());
        forged.writeUtf("kit_of_the_future");
        forged.writeBytes(buf);
        KitDossiers decoded = OpenDossierPayload.CODEC.decode(forged).dossiers();
        assertEquals("overall", decoded.selected());
        assertEquals(d.kits(), decoded.kits());
    }

    @Test
    void hostileKitListsAreRefused() {
        for (int size : new int[]{33, 1_000_000, -1}) {
            FriendlyByteBuf forged = encoded(overallOnly(view(profile(c, 12, 0.6))));
            forged.writerIndex(forged.writerIndex() - 1);
            forged.writeVarInt(size);
            assertThrows(DecoderException.class, () -> OpenDossierPayload.CODEC.decode(forged), size + " kits");
        }
        FriendlyByteBuf longKey = new FriendlyByteBuf(Unpooled.buffer());
        longKey.writeUtf("x".repeat(513));
        assertThrows(DecoderException.class, () -> OpenDossierPayload.CODEC.decode(longKey));
    }

    @Test
    void longKitTextsAreCutWhenWritten() {
        DossierView v = view(profile(c, 12, 0.6));
        String huge = "x".repeat(2000);
        KitDossiers.KitTab tab = new KitDossiers.KitTab("mace", Msg.literal(huge), huge, v);
        KitDossiers decoded = roundTrip(new KitDossiers(v, Collections.nCopies(100, tab), "mace"));
        assertEquals(32, decoded.kits().size());
        assertEquals(512, decoded.kits().get(0).label().fallback().length());
        assertEquals(512, decoded.kits().get(0).confidence().length());
        assertEquals(v, decoded.kits().get(0).view());
    }

    @Test
    void sevenFullViewsStayUnder64Kilobytes() {
        KitDossiers d = KitDossiers.of(veteran(), c, "overall");
        assertTrue(d.overall().metrics().stream().allMatch(DossierView.Metric::measured), "nothing is left out");
        int bytes = encoded(d).readableBytes();
        System.out.println("Full dossier payload: " + bytes + " bytes, overall alone "
                + encoded(overallOnly(d.overall())).readableBytes());
        assertTrue(bytes < 64 * 1024, bytes + " bytes");
    }

    @Test
    void nestedMessagesKeepTheirKeysAndArguments() {
        DossierView v = view(profile(c, 12, 0.6));
        Msg nested = Texts.ADVICE_MECHANICS.of(Msg.literal("40%"), Msg.literal("70%"),
                Texts.ADVICE_MECHANICS_COMBO.of("2.5"));
        Msg decoded = roundTrip(withTip(v, nested)).recommendations().get(0);
        assertEquals(nested, decoded);
        assertEquals("pvp_analysis.advice.mechanics", decoded.key());
        assertEquals(nested.english(), decoded.english());
    }

    @Test
    void textNestedTooDeepIsSentAsEnglish() {
        DossierView v = view(profile(c, 12, 0.6));
        for (int levels = 1; levels <= 10; levels++) {
            Msg deep = Texts.TICKS.of(1);
            for (int i = 1; i < levels; i++) deep = Texts.LABELLED.of(deep, i);
            Msg decoded = roundTrip(withTip(v, deep)).recommendations().get(0);
            assertEquals(deep.english(), decoded.english(), levels + " levels");
        }
    }

    private static DossierView withTip(DossierView v, Msg tip) {
        return new DossierView(v.uuid(), v.name(), v.tier(), v.provisionalTier(), v.fightsToRank(),
                v.nextTier(), v.targetTier(), v.tierProgress(), v.pointsToNextTier(), v.skill(), v.elo(),
                v.peakElo(), v.validFights(), v.wins(), v.losses(), v.draws(), v.targetScore(), v.styleTags(),
                v.metrics(), v.strengths(), v.weaknesses(), List.of(tip));
    }

    private static DossierView.Metric metric(DossierView v, String key) {
        return v.metrics().stream().filter(m -> m.key().equals(key)).findFirst().orElseThrow();
    }
}
