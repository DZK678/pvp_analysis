package dev.pvpanalysis.core.text;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Every translatable server message. The English text here is the fallback a vanilla client shows and must equal
 * the value in {@code en_us.json}; {@code uk_ua.json} needs the same key with the same number of {@code %s}.
 * {@code TranslationCatalogTest} checks both.
 */
public final class Texts {
    private Texts() {
    }

    /** The label of a review or dossier metric, by its stable key such as damage_ratio. */
    public static Text metric(String key, String english) {
        return new Text("metric.pvp_analysis." + key, english);
    }

    private static Text t(String key, String english) {
        return new Text("pvp_analysis." + key, english);
    }

    /** Texts by their stable snake_case key, from key and English pairs. */
    private static Map<String, Text> named(String kind, String... keysAndEnglish) {
        Map<String, Text> out = new LinkedHashMap<>();
        for (int i = 0; i < keysAndEnglish.length; i += 2) {
            out.put(keysAndEnglish[i], new Text(kind + ".pvp_analysis." + keysAndEnglish[i], keysAndEnglish[i + 1]));
        }
        return Collections.unmodifiableMap(out);
    }

    /** The name of a style tag such as mace_specialist. */
    public static Msg styleTag(String key) {
        return name(STYLE_TAGS, key);
    }

    /** The name of a technique by its lowercase {@code Technique} name. */
    public static Msg technique(String key) {
        return name(TECHNIQUE_NAMES, key);
    }

    /** The name of a dossier tab: a {@code CombatKit} by its key, or overall. */
    public static Msg kit(String key) {
        return name(KIT_NAMES, key);
    }

    /** The hint of a {@code CombatKit}, by its key. */
    public static Msg kitHint(String key) {
        return name(KIT_HINTS, key);
    }

    /** "Low confidence" and so on, by the key of a {@code KitStats.Confidence}. */
    public static Msg confidence(String key) {
        return name(CONFIDENCE_NAMES, key);
    }

    /** Profiles may hold keys of another mod version: those are shown readable but untranslated. */
    private static Msg name(Map<String, Text> names, String key) {
        Text text = names.get(key);
        return text != null ? text.of() : Msg.literal(key.replace('_', ' '));
    }

    /** Messages separated by commas, each translated on its own; empty text for an empty list. */
    public static Msg join(List<Msg> parts) {
        if (parts.isEmpty()) return Msg.literal("");
        Msg out = parts.get(0);
        for (int i = 1; i < parts.size(); i++) out = JOINED.of(out, parts.get(i));
        return out;
    }

    // ---- General ----
    public static final Text NO_DATA = t("no_data", "No fights recorded yet");
    public static final Text NEED_PLAYER = t("need_player", "Name a player");
    public static final Text NO_PERMISSION = t("no_permission", "You can't view other players' data");
    public static final Text PLAYERS_ONLY = t("players_only", "Only players can open the menu");
    public static final Text TOO_OFTEN = t("too_often", "Too fast, try again in a second");
    public static final Text HISTORY_FAILED = t("history_failed", "Couldn't read the fight history");
    public static final Text PERIOD = t("period", "Period: %s");
    public static final Text OPEN_MENU = t("open_menu", "[Open menu]");
    public static final Text TICKS = t("ticks", "%s ticks");
    /** A label and its value, and a comma-separated pair; languages may reorder them. */
    public static final Text LABELLED = t("labelled", "%s %s");
    public static final Text JOINED = t("joined", "%s, %s");
    public static final Text NOTIFY_PREFIX = t("notify.prefix", "[PvP]");
    public static final Text FIGHT_STARTED = t("notify.fight_started", "Fight started");
    public static final Text FIGHT_ENDED = t("notify.fight_ended", "Fight over: Elo %s, Skill %s");
    public static final Text FIGHT_ENDED_UNCOUNTED = t("notify.fight_ended_uncounted",
            "Fight over (not counted): Elo %s, Skill %s");
    /** A fight without a result; the argument is the player it is about. */
    public static final Text VOID_ENCHANTMENT = t("notify.void_enchantment",
            "Fight not counted: %s's gear is enchanted beyond the vanilla maximum");
    public static final Text VOID_WEAPON_DAMAGE = t("notify.void_weapon_damage",
            "Fight not counted: %s's weapon has too much attack damage");
    public static final Text VOID_ATTRIBUTE = t("notify.void_attribute",
            "Fight not counted: %s's max health or attack damage isn't vanilla");
    public static final Text VOID_EFFECT = t("notify.void_effect",
            "Fight not counted: %s had an effect stronger than vanilla allows");
    public static final Text VOID_KILL_COMMAND = t("notify.void_kill_command",
            "Fight cancelled: %s was killed by a command");
    public static final Text VOID_GAME_MODE = t("notify.void_game_mode",
            "Fight cancelled: %s is in Creative or Spectator");

    // ---- /pvp stats ----
    public static final Text STATS_HEADER = t("stats.header", "Stats: %s");
    public static final Text SKILL = t("stats.skill", "Skill Score");
    public static final Text TIER = t("stats.tier", "Tier");
    public static final Text UNRANKED_LEFT = t("stats.unranked", "UNRANKED (%s more valid fights)");
    public static final Text ELO_FORM = t("stats.elo", "Elo (form)");
    public static final Text ELO_VALUE = t("stats.elo_value", "%s (peak %s)");
    public static final Text FIGHTS = t("stats.fights", "Fights");
    public static final Text FIGHTS_VALUE = t("stats.fights_value", "%s valid, %sW / %sL / %sD");
    public static final Text FIGHTS_VALUE_LOGS = t("stats.fights_value_logs",
            "%s valid, %sW / %sL / %sD, %s combat logs");
    public static final Text AVG_DAMAGE = t("stats.avg_damage", "Avg damage");
    public static final Text DAMAGE_VALUE = t("stats.damage_value", "%s dealt / %s taken");
    public static final Text AVG_METRICS = t("stats.avg_metrics", "Avg metrics");
    public static final Text AVG_METRICS_VALUE = t("stats.avg_metrics_value", "crits %s, combo %s, spent %s");
    public static final Text MECHANICS = t("stats.mechanics", "Mechanics");
    public static final Text MECHANICS_CHARGE = t("stats.mechanics_charge", "attack charge %s");
    public static final Text MECHANICS_RETOTEM = t("stats.mechanics_retotem", "re-totem %s ticks");
    public static final Text STYLE = t("stats.style", "Style");
    public static final Text COEFFICIENTS = t("stats.coefficients", "Coefficients");
    public static final Text TECHNIQUES = t("stats.techniques", "Techniques");

    // ---- /pvp top ----
    public static final Text TOP_SKILL = t("top.skill", "Top by Skill Score");
    public static final Text TOP_ELO = t("top.elo", "Top by Elo (current form)");
    public static final Text TOP_EMPTY = t("top.empty", "Empty");
    public static final Text TOP_EMPTY_VALUE = t("top.empty_value", "needs at least %s valid fights");
    public static final Text TOP_ROW_SKILL = t("top.row_skill", "%s (Elo %s)");
    public static final Text TOP_ROW_ELO = t("top.row_elo", "%s (Skill %s)");

    // ---- /pvp review ----
    public static final Text REVIEW_HEADER = t("review.header", "Review: %s");
    public static final Text TIER_PROVISIONAL = t("review.tier_provisional", "%s (about %s, %s more fights)");
    public static final Text TIER_SKILL = t("review.tier_skill", "%s, Skill %s");
    public static final Text PROGRESS = t("review.progress", "Progress");
    public static final Text PROGRESS_MAX = t("review.progress_max", "top tier, compared with the HT1 benchmark");
    public static final Text PROGRESS_NEXT = t("review.progress_next", "%s Skill to %s");
    public static final Text STRENGTHS = t("review.strengths", "Strengths");
    public static final Text WEAKNESS = t("review.weakness", "%s / need %s for %s");

    // ---- /pvp last ----
    public static final Text LAST_HEADER = t("last.header", "Last fight: %s (%s, %s s)");
    public static final Text OPPONENTS = t("last.opponents", "Opponents");
    public static final Text RESULT = t("last.result", "Result");
    public static final Text WIN = t("last.win", "win");
    public static final Text LOSS = t("last.loss", "loss");
    public static final Text LOSS_TIMEOUT = t("last.loss_timeout", "loss (lost connection, didn't come back)");
    public static final Text LOSS_QUIT = t("last.loss_quit", "loss (left mid-fight)");
    public static final Text DRAW = t("last.draw", "draw");
    public static final Text NOT_COUNTED = t("last.not_counted", "%s, fight not counted");
    public static final Text REPEAT_OPPONENT = t("last.repeat_opponent", "%s, repeat opponent, no Elo");
    public static final Text DAMAGE = t("last.damage", "Damage");
    public static final Text HITS = t("last.hits", "Hits");
    public static final Text HITS_VALUE = t("last.hits_value", "%s, crits %s, max combo %s, shields broken %s");
    public static final Text HITS_VALUE_RANGED = t("last.hits_value_ranged",
            "%s, crits %s, max combo %s, shields broken %s, bow accuracy %s");
    public static final Text ATTACK_CHARGE = t("last.attack_charge", "Attack charge");
    public static final Text ON_AVERAGE = t("last.on_average", "%s on average");
    public static final Text DEFENSE = t("last.defense", "Defense");
    public static final Text DEFENSE_VALUE = t("last.defense_value",
            "%s shield blocks (%s parries), %s jump-resets on %s hits taken");
    public static final Text DEBUFFS = t("last.debuffs", "Debuff potions");
    public static final Text DEBUFFS_VALUE = t("last.debuffs_value", "%s thrown, %s missed, %s hit the thrower");
    public static final Text TOTEMS = t("last.totems", "Totems popped");
    public static final Text TOTEMS_VALUE = t("last.totems_value", "%s (everything spent: %s)");
    public static final Text TOTEMS_VALUE_RETOTEM = t("last.totems_value_retotem",
            "%s (everything spent: %s), re-totem in %s ticks on average");
    public static final Text HEALS = t("last.heals", "Heals");
    public static final Text HEALS_VALUE = t("last.heals_value", "%s (%s wasted, %s healed an opponent)");
    public static final Text CONSUMABLES = t("last.consumables", "Consumables");
    public static final Text ARMOR_WEAR = t("last.armor_wear", "Armor wear");
    public static final Text ARMOR_WEAR_VALUE = t("last.armor_wear_value", "%s lost, %s dealt, %s XP bottles used");
    public static final Text LOST_LOOT = t("last.lost_loot", "Lost loot");
    public static final Text ELO_SKILL = t("last.elo_skill", "Elo / Skill");

    // ---- Sparring ----
    public static final Text SPAR_DISABLED = t("spar.disabled", "Sparring is turned off on this server");
    public static final Text SPAR_PLAYERS_ONLY = t("spar.players_only", "Only players can spar");
    public static final Text SPAR_OFFLINE = t("spar.offline", "%s is not online");
    public static final Text SPAR_SELF = t("spar.self", "You can't spar with yourself");
    public static final Text SPAR_IN_FIGHT = t("spar.in_fight", "You or %s are in a fight, try again when it's over");
    public static final Text SPAR_ALREADY = t("spar.already",
            "You're already sparring with %s. End it with /pvp spar off");
    public static final Text SPAR_OTHER_BUSY = t("spar.other_busy", "%s is already sparring with someone");
    public static final Text SPAR_ALREADY_ASKED = t("spar.already_asked",
            "You've already asked %s, wait for an answer");
    public static final Text SPAR_REQUESTED = t("spar.requested", "Spar request sent to %s, open for %s s");
    public static final Text SPAR_INVITE = t("spar.invite",
            "%s asks you to spar: training fights that don't change Elo or Skill");
    public static final Text SPAR_ACCEPT = t("spar.accept", "[Accept]");
    public static final Text SPAR_DECLINE = t("spar.decline", "[Decline]");
    public static final Text SPAR_NO_REQUESTS = t("spar.no_requests", "You have no spar requests");
    public static final Text SPAR_NO_REQUEST_FROM = t("spar.no_request_from", "No spar request from %s");
    public static final Text SPAR_CHOOSE = t("spar.choose", "You have several spar requests, name a player: %s");
    public static final Text SPAR_DECLINED = t("spar.declined", "%s declined your spar request");
    public static final Text SPAR_DECLINED_OWN = t("spar.declined_own", "Spar request from %s declined");
    public static final Text SPAR_REQUEST_GONE = t("spar.request_gone", "Your spar request to %s is no longer active");
    public static final Text SPAR_STARTED = t("spar.started",
            "Spar with %s started for %s min: 1v1 fights between you are analysed but not rated");
    public static final Text SPAR_OVER = t("spar.over", "Spar with %s is over: new fights between you are rated again");
    public static final Text SPAR_BROKEN = t("spar.broken", "No longer a spar, %s joined: this fight is rated");
    public static final Text SPAR_NONE = t("spar.none", "No active spar. Ask a player with /pvp spar <player>");
    public static final Text SPAR_STATUS = t("spar.status", "Spar");
    public static final Text SPAR_STATUS_ACTIVE = t("spar.status_active", "with %s, %s left");
    public static final Text SPAR_STATUS_WAITING = t("spar.status_waiting", "waiting for an answer from %s");
    public static final Text SPAR_HEADER = t("spar.header", "SPAR (not rated): vs %s, %s s");
    public static final Text SPAR_SKILL = t("spar.skill", "Skill for this fight");
    public static final Text SPAR_SKILL_VALUE = t("spar.skill_value", "%s / 1000 (%s level)");
    public static final Text SPAR_SKILL_SHORT = t("spar.skill_short",
            "%s / 1000 (%s level), but the fight was too short or one-sided to judge");

    // ---- /pvp losses, dossier, config ----
    public static final Text LOSSES_HEADER = t("losses.header", "Losses: %s, last %s");
    public static final Text LOSSES_FIGHTS = t("losses.fights", "%s, %s lost");
    public static final Text SPENT_VALUE = t("losses.spent_value", "Value spent");
    public static final Text TOTAL = t("losses.total", "Total");
    public static final Text DOSSIER = t("dossier.saved", "Dossier");
    public static final Text CONFIG_HEADER = t("config.header", "Config");
    public static final Text CONFIG_UNKNOWN = t("config.unknown", "Unknown setting: %s");
    public static final Text CONFIG_ERROR = t("config.error", "Error: %s");

    // ---- /pvp export-dataset ----
    public static final Text DATASET_DONE = t("dataset.done", "Anonymous dataset saved. Fights: %s. File: %s");
    public static final Text DATASET_EMPTY = t("dataset.empty", "There are no fights to export yet");

    // ---- /pvp reset ----
    public static final Text RESET_NOTICE = t("reset.notice", "An admin has reset your PvP statistics");
    public static final Text RESET_DONE = t("reset.done", "Statistics of %s have been reset");
    public static final Text RESET_UNKNOWN = t("reset.unknown", "No statistics found for %s");
    public static final Text RESET_FIGHT_DROPPED = t("reset.fight_dropped",
            "This fight won't be counted: an admin has reset statistics");
    public static final Text RESET_ALL_ASK = t("reset.all_ask",
            "This resets the statistics of every player. Profiles: %s. Confirm within %s s with /pvp reset all confirm");
    public static final Text RESET_ALL_CONFIRM = t("reset.all_confirm", "[Confirm reset]");
    public static final Text RESET_ALL_EXPIRED = t("reset.all_expired",
            "Nothing to confirm, or the time ran out. Start with /pvp reset all");
    public static final Text RESET_ALL_DONE = t("reset.all_done",
            "All statistics have been reset. Profiles: %s. Backup: %s");
    public static final Text RESET_ALL_FAILED = t("reset.all_failed",
            "The backup failed, so nothing was reset. See the server log");

    // ---- Review metrics (also the client screen labels) ----
    public static final Text METRIC_DAMAGE_RATIO = new Text("metric.pvp_analysis.damage_ratio", "Damage ratio");
    public static final Text METRIC_ATTACK_CHARGE = new Text("metric.pvp_analysis.attack_charge", "Attack charge");
    public static final Text METRIC_CRIT_RATE = new Text("metric.pvp_analysis.crit_rate", "Crit rate");
    public static final Text METRIC_MECHANICS = new Text("metric.pvp_analysis.mechanics", "Mechanics");
    public static final Text METRIC_DEFENSE = new Text("metric.pvp_analysis.defense", "Defense");
    public static final Text METRIC_SHIELD_PARRIES = new Text("metric.pvp_analysis.shield_parries", "Shield parries");
    public static final Text METRIC_RETOTEM = new Text("metric.pvp_analysis.retotem", "Re-totem speed");
    public static final Text METRIC_HEAL_EFFICIENCY = new Text("metric.pvp_analysis.heal_efficiency", "Heal efficiency");
    public static final Text METRIC_CONSISTENCY = new Text("metric.pvp_analysis.consistency", "Consistency");
    public static final Text METRIC_MACE = new Text("metric.pvp_analysis.mace_techniques", "Mace techniques");
    public static final Text METRIC_SPEAR = new Text("metric.pvp_analysis.spear_techniques", "Spear techniques");

    // ---- Kits ----
    /** Every {@code CombatKit} and the tab with all fights. */
    public static final Map<String, Text> KIT_NAMES = named("kit",
            "overall", "Overall",
            "crystal", "Crystal",
            "mace", "Mace",
            "spear", "Spear",
            "smp", "SMP",
            "axe_shield", "Axe & Shield",
            "sword", "Sword");
    /** Every {@code KitStats.Confidence}. */
    public static final Map<String, Text> CONFIDENCE_NAMES = named("confidence",
            "low", "Low confidence",
            "medium", "Medium confidence",
            "high", "High confidence");
    /** What makes a fight count for a kit, shown where a kit has no fights yet. */
    public static final Map<String, Text> KIT_HINTS = named("kit_hint",
            "crystal", "Counts when crystals and anchors do much of your damage or make up many of your hits",
            "mace", "Counts when the mace does much of your damage",
            "spear", "Counts when the spear is your main weapon",
            "smp", "Counts fights with several kinds of supplies (totems, gapples, pearls, potions), with or without "
                    + "a spear",
            "axe_shield", "Counts fights with an axe and a shield, without an SMP set of supplies",
            "sword", "Counts sword fights without an SMP set of supplies");
    public static final Text KIT_UNKNOWN = t("kit.unknown", "Unknown kit: %s");
    /** The kit, then the player. */
    public static final Text KIT_NO_FIGHTS = t("kit.no_fights", "No %s fights recorded for %s");

    // ---- Style tags and techniques ----
    public static final Text TECHNIQUE_COUNT = t("technique_count", "%s ×%s");
    /** Every tag {@code StyleCalculator} gives. */
    public static final Map<String, Text> STYLE_TAGS = named("style",
            "mace_specialist", "Mace specialist",
            "shield_breaker", "Shield breaker",
            "crit_heavy", "Crit heavy",
            "totem_spammer", "Totem spammer",
            "aggressive", "Aggressive",
            "crystal_fighter", "Crystal fighter",
            "ranged_fighter", "Ranged fighter",
            "combo_fighter", "Combo fighter",
            "mobile", "Mobile",
            "sustain_heavy", "Sustain heavy",
            "technical", "Technical",
            "elytra_mace", "Elytra mace",
            "spear_specialist", "Spear specialist",
            "shield_parry", "Shield parry",
            "fast_retotem", "Fast re-totem",
            "cart_pvper", "Cart PvPer",
            "cooldown_disciplined", "Cooldown disciplined",
            "jump_resetter", "Jump-resetter",
            "balanced", "Balanced");
    /** Every {@code Technique}, lowercase. */
    public static final Map<String, Text> TECHNIQUE_NAMES = named("technique",
            "breach_swap", "Breach Swap",
            "stun_slam", "Stun Slam",
            "wind_charge_mace", "Wind Charge Mace",
            "shield_punish", "Shield Punish",
            "crystal_burst", "Crystal Burst",
            "anchor_burst", "Anchor Burst",
            "combo", "Combo",
            "elytra_mace", "Elytra Mace",
            "wind_burst_chain", "Wind Burst Chain",
            "pearl_mace", "Pearl Mace",
            "mace_block", "Mace Block",
            "shield_parry", "Shield Parry",
            "jump_reset", "Jump-Reset",
            "cobweb_trap", "Cobweb Trap",
            "spear_jab", "Spear Jab",
            "spear_charge", "Spear Charge",
            "spear_lunge", "Spear Lunge",
            "spear_mace_combo", "Spear-Mace Combo",
            "cart_burst", "Cart Burst");

    // ---- Review advice ----
    public static final Text ADVICE_RANK_UP = t("advice.rank_up", "Play %s more valid fights to get a tier.");
    public static final Text ADVICE_NO_FIGHTS = t("advice.no_fights",
            "No counted fights yet. Play a few fair fights and the review will show up.");
    public static final Text ADVICE_DAMAGE_RATIO = t("advice.damage_ratio",
            "Damage ratio %s, need %s. Stop trading hits: back off after your combo and don't swing into a "
                    + "player who has the better position.");
    public static final Text ADVICE_ATTACK_CHARGE = t("advice.attack_charge",
            "Attack charge %s, need %s. Don't spam-click: let the cooldown bar fill before every hit.");
    public static final Text ADVICE_MECHANICS = t("advice.mechanics", "Mechanics %s, need %s. %s");
    public static final Text ADVICE_MECHANICS_CRITS = t("advice.mechanics_crits",
            "Land more crits: hit on the way down from a jump. Your crit rate is %s.");
    public static final Text ADVICE_MECHANICS_COMBO = t("advice.mechanics_combo",
            "Build combos of 3+ hits before they hit back. Your average is %s.");
    public static final Text ADVICE_MECHANICS_TECHNIQUES = t("advice.mechanics_techniques",
            "Add techniques: break shields with an axe and hit within a second, Stun Slam, Breach Swap, a wind charge "
                    + "into a mace hit.");
    public static final Text ADVICE_MECHANICS_SECOND_COMBO = t("advice.mechanics_second_combo",
            "Your crits already carry you. Room to grow for the top tiers: add sprint-reset combos of 3+ hits.");
    public static final Text ADVICE_MECHANICS_SECOND_CRITS = t("advice.mechanics_second_crits",
            "Your combos already carry you. Room to grow for the top tiers: add crits, above all right after you "
                    + "break a shield.");
    public static final Text ADVICE_DEFENSE = t("advice.defense",
            "Defense %s, need %s. Raise your shield just before the hit lands, and jump as you take a hit "
                    + "to cut the knockback.");
    public static final Text ADVICE_RETOTEM = t("advice.retotem",
            "Re-totem %s, need %s. Keep a totem in your hotbar and swap it to your offhand (F) right after a pop.");
    public static final Text ADVICE_DEFENSE_NO_SHIELD = t("advice.defense_no_shield",
            "Defense %s, need %s. Jump as you take a hit to cut the knockback.");
    public static final Text ADVICE_RETOTEM_FAILED = t("advice.retotem_failed",
            "Re-totem %s, need %s. Deaths right after a pop with a spare totem still in your "
                    + "inventory: %s. Keep the spare in your hotbar and swap it to your offhand (F) at once.");
    public static final Text ADVICE_DEBUFF_MISS = t("advice.debuff_miss",
            "Debuff potions that hit nobody: %s of %s. Throw from close range at your opponent's feet"
                    + " or right at them, not while they run away.");
    public static final Text ADVICE_DEBUFF_SELF = t("advice.debuff_self",
            "Debuff potions that also hit you: %s of %s. Keep about 4 blocks between you and the "
                    + "splash, and step back before you throw.");
    public static final Text ADVICE_HEAL = t("advice.heal_efficiency",
            "Useful heals %s, need %s. A gapple before a trade is fine: absorption and saturation count. "
                    + "Don't eat another one while both are still full, save instant health for when you're hurt, "
                    + "and never splash healing onto your opponent.");
    public static final Text ADVICE_CONSISTENCY = t("advice.consistency",
            "Consistency %s, need %s. Finish fights you're winning, and get out of losing ones early, "
                    + "not on your last heart.");
    public static final Text ADVICE_GENERIC = t("advice.generic", "%s %s, need %s.");
    public static final Text ADVICE_ALL_AT_TOP = t("advice.all_at_top",
            "Every measured metric is at HT1 level. Keep it up.");
    public static final Text ADVICE_ALL_AT_TARGET = t("advice.all_at_target",
            "Every measured metric is already at %s level. Now push your Skill Score: win fights and take "
                    + "as little damage as you can.");
}
