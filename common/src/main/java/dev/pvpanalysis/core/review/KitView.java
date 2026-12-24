package dev.pvpanalysis.core.review;

import dev.pvpanalysis.core.model.CombatKit;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static dev.pvpanalysis.core.model.CombatKit.AXE_SHIELD;
import static dev.pvpanalysis.core.model.CombatKit.CRYSTAL;
import static dev.pvpanalysis.core.model.CombatKit.MACE;
import static dev.pvpanalysis.core.model.CombatKit.SMP;
import static dev.pvpanalysis.core.model.CombatKit.SPEAR;
import static dev.pvpanalysis.core.model.CombatKit.SWORD;

/**
 * Which metric rows and style tags a tab shows: the only place that knows. A null kit is Overall, which shows all.
 * The review of a tab judges only the rows of that tab, so a Sword review never mentions totems.
 */
final class KitView {
    /** Rows not listed here are on every tab. */
    private static final Map<String, Set<CombatKit>> ROWS = Map.of(
            // Not for the mace: a smash bonus ignores the charge, and Stun Slam and Breach Swap reset it on purpose
            "attack_charge", Set.of(SPEAR, SMP, AXE_SHIELD, SWORD),
            "crit_rate", Set.of(SMP, AXE_SHIELD, SWORD),
            "defense", Set.of(MACE, SPEAR, SMP, AXE_SHIELD, SWORD),
            "shield_parries", Set.of(MACE, SMP, AXE_SHIELD),
            "retotem", Set.of(CRYSTAL, MACE, SPEAR, SMP),
            "heal_efficiency", Set.of(CRYSTAL, MACE, SPEAR, SMP),
            "mace_techniques", Set.of(MACE),
            "spear_techniques", Set.of(SPEAR));
    /** Rows these kits show only with a value, never as N/A. */
    private static final Map<String, Set<CombatKit>> ROWS_IF_MEASURED = Map.of(
            "heal_efficiency", Set.of(AXE_SHIELD, SWORD),
            "spear_techniques", Set.of(SMP));

    private static final List<String> EVERY_KIT_TAGS = List.of("aggressive", "mobile", "technical",
            "ranged_fighter", "sustain_heavy", "balanced");
    private static final Map<CombatKit, Set<String>> TAGS = Map.of(
            CRYSTAL, tags("crystal_fighter", "cart_pvper", "totem_spammer", "fast_retotem"),
            MACE, tags("mace_specialist", "elytra_mace", "shield_breaker", "shield_parry", "jump_resetter",
                    "totem_spammer", "fast_retotem"),
            SPEAR, tags("spear_specialist", "combo_fighter", "cooldown_disciplined", "jump_resetter",
                    "totem_spammer", "fast_retotem"),
            SMP, tags("spear_specialist", "shield_breaker", "shield_parry", "crit_heavy", "combo_fighter",
                    "cooldown_disciplined", "jump_resetter", "totem_spammer", "fast_retotem"),
            AXE_SHIELD, tags("shield_breaker", "shield_parry", "crit_heavy", "combo_fighter",
                    "cooldown_disciplined", "jump_resetter"),
            SWORD, tags("crit_heavy", "combo_fighter", "cooldown_disciplined", "jump_resetter"));
    private static final String BALANCED = "balanced";

    private KitView() {
    }

    private static Set<String> tags(String... own) {
        return Stream.concat(EVERY_KIT_TAGS.stream(), Stream.of(own)).collect(Collectors.toUnmodifiableSet());
    }

    static boolean shows(CombatKit kit, String row, boolean measured) {
        if (kit == null) return true;
        Set<CombatKit> always = ROWS.get(row);
        if (always == null || always.contains(kit)) return true;
        return measured && ROWS_IF_MEASURED.getOrDefault(row, Set.of()).contains(kit);
    }

    /** The tags of a profile that belong on this tab; the profile keeps them all. */
    static List<String> tags(CombatKit kit, List<String> tags) {
        if (kit == null) return tags;
        List<String> own = tags.stream().filter(TAGS.get(kit)::contains).toList();
        return own.isEmpty() ? List.of(BALANCED) : own;
    }
}
