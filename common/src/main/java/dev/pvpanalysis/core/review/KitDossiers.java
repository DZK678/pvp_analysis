package dev.pvpanalysis.core.review;

import dev.pvpanalysis.core.config.PvpConfig;
import dev.pvpanalysis.core.model.CombatKit;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.rating.KitStats;
import dev.pvpanalysis.core.rating.PvpTier;
import dev.pvpanalysis.core.text.Msg;
import dev.pvpanalysis.core.text.Texts;

import java.util.ArrayList;
import java.util.List;

/**
 * Everything both dossier menus show: the overall dossier and one tab per played kit. Built once when a menu opens,
 * so switching tabs needs neither the server's data nor another permission check, and the numbers cannot change
 * between two tabs.
 *
 * @param kits     kits with at least one sample, in the order of {@link CombatKit}
 * @param selected key of the tab shown first; {@link #OVERALL} when there is no such tab
 */
public record KitDossiers(DossierView overall, List<KitTab> kits, String selected) {
    /** Key of the tab with all fights; not a {@link CombatKit}. */
    public static final String OVERALL = "overall";

    /** @param confidence key of a {@link KitStats.Confidence} */
    public record KitTab(String key, Msg label, String confidence, DossierView view) {
    }

    public KitDossiers {
        kits = List.copyOf(kits);
        if (find(kits, selected) == null) selected = OVERALL;
    }

    public static KitDossiers of(PlayerProfile profile, PvpConfig c, String selected) {
        PvpTier overallTier = PlayerReviewAnalyzer.coachingTier(profile, c);
        List<KitTab> kits = new ArrayList<>();
        for (CombatKit kit : CombatKit.values()) {
            PlayerProfile p = KitStats.project(profile, kit, c);
            if (p.samples.isEmpty()) continue;
            kits.add(new KitTab(kit.key, Texts.kit(kit.key), KitStats.confidence(p.samples, c).key,
                    view(p, kit, overallTier, c)));
        }
        return new KitDossiers(view(profile, null, null, c), kits, selected);
    }

    private static DossierView view(PlayerProfile p, CombatKit kit, PvpTier overallTier, PvpConfig c) {
        return DossierView.of(p, PlayerReviewAnalyzer.analyze(p, kit, overallTier, c), c, kit);
    }

    /** The tab of a kit; null for {@link #OVERALL} and for a kit without fights. */
    public KitTab tab(String key) {
        return find(kits, key);
    }

    /** The dossier behind a tab; the overall one when there is no such kit tab. */
    public DossierView view(String key) {
        KitTab tab = tab(key);
        return tab == null ? overall : tab.view();
    }

    private static KitTab find(List<KitTab> kits, String key) {
        return kits.stream().filter(t -> t.key().equals(key)).findFirst().orElse(null);
    }
}
