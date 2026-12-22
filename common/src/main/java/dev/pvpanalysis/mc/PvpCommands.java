package dev.pvpanalysis.mc;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import dev.pvpanalysis.Constants;
import dev.pvpanalysis.core.PvpAnalysis;
import dev.pvpanalysis.core.cost.LossReport;
import dev.pvpanalysis.core.export.Environment;
import dev.pvpanalysis.core.model.CombatKit;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.rating.PvpTier;
import dev.pvpanalysis.core.rating.SkillCalculator;
import dev.pvpanalysis.core.reset.StatsReset;
import dev.pvpanalysis.core.review.FightBreakdown;
import dev.pvpanalysis.core.review.KitDossiers;
import dev.pvpanalysis.core.review.PlayerReview;
import dev.pvpanalysis.core.review.PlayerReviewAnalyzer;
import dev.pvpanalysis.core.spar.SparManager;
import dev.pvpanalysis.core.text.Format;
import dev.pvpanalysis.core.text.Msg;
import dev.pvpanalysis.core.text.Texts;
import dev.pvpanalysis.mc.menu.DossierMenus;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static dev.pvpanalysis.core.text.Format.counts;
import static dev.pvpanalysis.core.text.Format.num;
import static dev.pvpanalysis.core.text.Format.pct;
import static dev.pvpanalysis.core.text.Format.signed;
import static dev.pvpanalysis.core.text.Format.techniques;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** The /pvp command tree, shared by both loaders. Replies go only to the caller. */
public final class PvpCommands {
    private static final int OP_LEVEL = 2;
    private static final long HISTORY_COOLDOWN_MILLIS = 1000;
    private static final Pattern PERIOD = Pattern.compile("(\\d{1,3})([hd])");
    /** Suggested and named in the error; any other {@code <N>h} / {@code <N>d} works too. */
    static final List<String> LOSS_PERIODS = List.of("24h", "7d", "30d");
    /** Whole days only. */
    static final List<String> DOSSIER_PERIODS = List.of("7d", "30d");
    /** Values of the kit argument; overall means the same as leaving it out. */
    static final List<String> KITS = List.copyOf(Texts.KIT_NAMES.keySet());
    private static final Cooldown<ServerPlayer> HISTORY_QUERIES = new Cooldown<>(HISTORY_COOLDOWN_MILLIS);

    private record Period(String label, long millis) {
        int days() {
            return (int) Math.max(1, millis / 86_400_000L);
        }
    }

    private PvpCommands() {
    }

    /** @param environment goes into the metadata of exported datasets */
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher, Environment environment) {
        dispatcher.register(literal("pvp")
                .requires(s -> core() != null && (s.hasPermission(OP_LEVEL) || mayUse(s)))
                .then(literal("stats")
                        .executes(c -> withPlayer(c, null, PvpCommands::stats))
                        .then(playerArg().executes(c -> withPlayer(c, word(c, "player"), PvpCommands::stats))))
                .then(literal("review")
                        .executes(c -> withPlayer(c, null, PvpCommands::review))
                        .then(playerArg().executes(c -> withPlayer(c, word(c, "player"), PvpCommands::review))))
                .then(literal("menu")
                        .executes(c -> withPlayer(c, null, (s, p) -> menu(s, p, KitDossiers.OVERALL)))
                        // The kit only comes after a name: "mace" and "crystal" are valid player names
                        .then(playerArg()
                                .executes(c -> withPlayer(c, word(c, "player"),
                                        (s, p) -> menu(s, p, KitDossiers.OVERALL)))
                                .then(kitArg().executes(c -> withPlayer(c, word(c, "player"),
                                        (s, p) -> menu(s, p, word(c, "kit")))))))
                .then(literal("top")
                        .executes(c -> top(c, false))
                        .then(literal("skill").executes(c -> top(c, false)))
                        .then(literal("elo").executes(c -> top(c, true))))
                .then(literal("last")
                        .executes(c -> withPlayer(c, null, PvpCommands::last))
                        .then(playerArg().executes(c -> withPlayer(c, word(c, "player"), PvpCommands::last))))
                .then(literal("losses")
                        .executes(c -> losses(c, null, "7d"))
                        .then(playerArg()
                                .executes(c -> PERIOD.matcher(word(c, "player")).matches()
                                        ? losses(c, null, word(c, "player")) : losses(c, word(c, "player"), "7d"))
                                .then(periodArg(LOSS_PERIODS).executes(c -> losses(c, word(c, "player"), word(c, "period"))))))
                .then(literal("spar")
                        .executes(c -> spar(c, PvpCommands::sparStatus))
                        .then(literal("accept")
                                .executes(c -> spar(c, p -> core().spars.accept(p.getUUID(), null)))
                                .then(requesterArg().executes(c -> spar(c,
                                        p -> core().spars.accept(p.getUUID(), word(c, "player"))))))
                        .then(literal("decline")
                                .executes(c -> spar(c, p -> core().spars.decline(p.getUUID(), null)))
                                .then(requesterArg().executes(c -> spar(c,
                                        p -> core().spars.decline(p.getUUID(), word(c, "player"))))))
                        .then(literal("off").executes(c -> spar(c, p -> core().spars.off(p.getUUID()))))
                        .then(argument("player", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                        c.getSource().getOnlinePlayerNames(), b))
                                .executes(c -> spar(c, p -> sparRequest(p, word(c, "player"))))))
                .then(literal("dossier").requires(s -> s.hasPermission(OP_LEVEL))
                        .then(playerArg()
                                .executes(c -> dossier(c, "30d", KitDossiers.OVERALL))
                                .then(periodArg(DOSSIER_PERIODS)
                                        .executes(c -> dossier(c, word(c, "period"), KitDossiers.OVERALL))
                                        .then(kitArg().executes(c ->
                                                dossier(c, word(c, "period"), word(c, "kit")))))))
                .then(literal("export-dataset").requires(s -> s.hasPermission(OP_LEVEL))
                        .executes(c -> exportDataset(c.getSource(), environment)))
                .then(literal("config").requires(s -> s.hasPermission(OP_LEVEL))
                        .executes(PvpCommands::listConfig)
                        .then(argument("key", StringArgumentType.string())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(core().config.keys().stream()
                                        .map(StringArgumentType::escapeIfRequired), b))
                                .executes(PvpCommands::showConfig)
                                .then(argument("value", StringArgumentType.greedyString())
                                        .executes(PvpCommands::setConfig))))
                .then(literal("reset").requires(s -> s.hasPermission(OP_LEVEL))
                        .then(literal("all")
                                .executes(PvpCommands::askResetAll)
                                .then(literal("confirm").executes(PvpCommands::resetAll)))
                        .then(argument("player", StringArgumentType.word())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(
                                        core().storage.profiles().stream().map(p -> p.name), b))
                                .executes(PvpCommands::resetPlayer))));
    }

    private static PvpAnalysis core() {
        return CombatHooks.core();
    }

    private static boolean mayUse(CommandSourceStack s) {
        return s.hasPermission(core().config.get().commandPermissionLevel);
    }

    private static boolean mayViewOthers(CommandSourceStack s) {
        return s.hasPermission(core().config.get().viewOthersPermissionLevel);
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> playerArg() {
        return argument("player", StringArgumentType.word()).suggests((c, b) ->
                SharedSuggestionProvider.suggest(knownNames(c.getSource()), b));
    }

    /** Names the source may look up: everyone's, or only its own. */
    private static List<String> knownNames(CommandSourceStack s) {
        if (core() == null) return List.of();
        if (mayViewOthers(s)) return core().storage.profiles().stream().map(p -> p.name).toList();
        return s.getPlayer() == null ? List.of() : List.of(s.getPlayer().getScoreboardName());
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> kitArg() {
        return argument("kit", StringArgumentType.word())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(KITS, b));
    }

    /** Why this player has nothing to show for a kit argument; null when there is something. */
    static Msg kitError(PlayerProfile p, String key) {
        if (key.equals(KitDossiers.OVERALL)) return null;
        CombatKit kit = CombatKit.byKey(key);
        if (kit == null) return Texts.KIT_UNKNOWN.of(key);
        return p.samples.stream().anyMatch(s -> s.kit == kit) ? null : Texts.KIT_NO_FIGHTS.of(Texts.kit(key), p.name);
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> periodArg(List<String> suggestions) {
        return argument("period", StringArgumentType.word())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(suggestions, b));
    }

    private static String word(CommandContext<CommandSourceStack> c, String name) {
        return StringArgumentType.getString(c, name);
    }

    private interface PlayerAction {
        int run(CommandSourceStack source, PlayerProfile profile);
    }

    /** Resolves the target (the caller when name is null) and checks permissions. */
    private static int withPlayer(CommandContext<CommandSourceStack> c, String name, PlayerAction action) {
        CommandSourceStack s = c.getSource();
        ServerPlayer self = s.getPlayer();
        if (name == null && self == null) return fail(s, Texts.NEED_PLAYER.of());
        // By name or UUID; one's own profile also under an old name or the UUID, so a rename locks nobody out
        PlayerProfile target = name == null ? null : core().storage.find(name);
        boolean own = name == null || self != null && (name.equalsIgnoreCase(self.getScoreboardName())
                || target != null && target.uuid.equals(self.getUUID()));
        if (!own && !mayViewOthers(s)) return fail(s, Texts.NO_PERMISSION.of());
        PlayerProfile p = own ? core().storage.profile(self.getUUID()) : target;
        return p == null ? fail(s, Texts.NO_DATA.of()) : action.run(s, p);
    }

    // ---- stats / top / review / menu ----

    private static int stats(CommandSourceStack s, PlayerProfile p) {
        header(s, Texts.STATS_HEADER.of(p.name));
        line(s, Texts.SKILL.of(), lit(num(p.skill) + " / 1000"));
        line(s, Texts.TIER.of(), tierText(p), core().tier(p));
        line(s, Texts.ELO_FORM.of(), Texts.ELO_VALUE.of(num(p.elo), num(p.peakElo)));
        line(s, Texts.FIGHTS.of(), p.combatLogs > 0
                ? Texts.FIGHTS_VALUE_LOGS.of(p.validFights, p.wins, p.losses, p.draws, p.combatLogs)
                : Texts.FIGHTS_VALUE.of(p.validFights, p.wins, p.losses, p.draws));
        List<FightSample> recent = SkillCalculator.window(p.samples, core().config.get());
        if (!recent.isEmpty()) {
            line(s, Texts.AVG_DAMAGE.of(), Texts.DAMAGE_VALUE.of(num(avg(recent, f -> f.damageDealt)),
                    num(avg(recent, f -> f.damageTaken))));
            line(s, Texts.AVG_METRICS.of(), Texts.AVG_METRICS_VALUE.of(pct(avg(recent, f -> f.critRate)),
                    num(avg(recent, f -> f.maxCombo)), num(avg(recent, f -> f.consumedValue))));
            List<Msg> mechanics = new ArrayList<>();
            if (p.avgAttackCharge != null) mechanics.add(Texts.MECHANICS_CHARGE.of(pct(p.avgAttackCharge)));
            if (p.avgRetotemTicks != null) mechanics.add(Texts.MECHANICS_RETOTEM.of(num(p.avgRetotemTicks)));
            if (!mechanics.isEmpty()) line(s, Texts.MECHANICS.of(), Texts.join(mechanics));
            if (!p.style.tags().isEmpty()) {
                line(s, Texts.STYLE.of(), Texts.join(p.style.tags().stream().map(Texts::styleTag).toList()));
            }
            line(s, Texts.COEFFICIENTS.of(), lit(p.style.coefficients().entrySet().stream()
                    .filter(e -> e.getValue() >= 0.1)
                    .sorted(Map.Entry.<String, Double>comparingByValue().reversed()).limit(6)
                    .map(e -> e.getKey() + " " + String.format(Locale.ROOT, "%.2f", e.getValue()))
                    .collect(Collectors.joining(", "))));
        }
        if (!p.techniqueTotals.isEmpty()) line(s, Texts.TECHNIQUES.of(), techniques(p.techniqueTotals));
        menuButton(s, p);
        return 1;
    }

    /** @param kit the tab shown first */
    private static int menu(CommandSourceStack s, PlayerProfile p, String kit) {
        ServerPlayer viewer = s.getPlayer();
        if (viewer == null) return fail(s, Texts.PLAYERS_ONLY.of());
        Msg error = kitError(p, kit);
        if (error != null) return fail(s, error);
        DossierMenus.open(viewer, p, kit);
        return 1;
    }

    /** A clickable line that opens the dossier menu; only for players, the console cannot open menus. */
    private static void menuButton(CommandSourceStack s, PlayerProfile p) {
        ServerPlayer viewer = s.getPlayer();
        if (viewer == null) return;
        String command = menuCommand(viewer.getUUID(), p);
        s.sendSuccess(() -> Chat.button(Texts.OPEN_MENU.of(), command, ChatFormatting.GREEN), false);
    }

    /**
     * The command behind the menu button. One's own dossier needs no argument (and so no {@code viewOthers}); another
     * player's goes by UUID, because the stored name is stale after a rename.
     */
    static String menuCommand(UUID viewer, PlayerProfile p) {
        return p.uuid.equals(viewer) ? "/pvp menu" : "/pvp menu " + p.uuid;
    }

    private static int top(CommandContext<CommandSourceStack> c, boolean byElo) {
        CommandSourceStack s = c.getSource();
        List<PlayerProfile> top = core().top(byElo);
        header(s, (byElo ? Texts.TOP_ELO : Texts.TOP_SKILL).of());
        if (top.isEmpty()) line(s, Texts.TOP_EMPTY.of(), Texts.TOP_EMPTY_VALUE.of(core().config.get().minFightsForTop));
        for (int i = 0; i < top.size(); i++) {
            PlayerProfile p = top.get(i);
            PvpTier tier = core().tier(p);
            Msg value = byElo
                    ? Texts.TOP_ROW_ELO.of(num(p.elo), num(p.skill))
                    : Texts.TOP_ROW_SKILL.of(num(p.skill), num(p.elo));
            int rank = i + 1;
            s.sendSuccess(() -> Chat.topRow(rank, p.name, tier, value), false);
        }
        return top.size();
    }

    private static Msg tierText(PlayerProfile p) {
        PvpTier tier = core().tier(p);
        if (tier != PvpTier.UNRANKED) return lit(tier.name());
        return Texts.UNRANKED_LEFT.of(core().config.get().minFightsForTier - p.validFights);
    }

    private static int review(CommandSourceStack s, PlayerProfile p) {
        PlayerReview r = core().review(p);
        header(s, Texts.REVIEW_HEADER.of(p.name));
        Msg tier = r.provisionalTier == null ? lit(r.currentTier.name())
                : Texts.TIER_PROVISIONAL.of(r.currentTier.name(), r.provisionalTier.name(), r.fightsToRank);
        line(s, Texts.TIER.of(), Texts.TIER_SKILL.of(tier, num(r.skill)), r.currentTier);
        line(s, Texts.PROGRESS.of(), r.nextTier == null ? Texts.PROGRESS_MAX.of()
                : Texts.PROGRESS_NEXT.of(num(r.pointsToNextTier), r.nextTier.name()));
        if (!r.strengths.isEmpty()) {
            line(s, Texts.STRENGTHS.of(), Texts.join(r.strengths.stream().map(PlayerReviewAnalyzer::labelled).toList()));
        }
        for (PlayerReview.MetricResult m : r.weaknesses) {
            s.sendSuccess(() -> Component.literal("✗ ").withStyle(ChatFormatting.RED)
                    .append(Chat.of(Texts.metric(m.metric, m.label).of()).withStyle(ChatFormatting.RED))
                    .append(Component.literal(": ").withStyle(ChatFormatting.RED))
                    .append(Chat.of(Texts.WEAKNESS.of(m.valueText, m.targetText, r.targetTier.name()))
                            .withStyle(ChatFormatting.WHITE)), false);
        }
        for (Msg tip : r.advice) {
            s.sendSuccess(() -> Chat.tip(tip), false);
        }
        menuButton(s, p);
        return 1;
    }

    // ---- spar ----

    private static RequiredArgumentBuilder<CommandSourceStack, String> requesterArg() {
        return argument("player", StringArgumentType.word()).suggests((c, b) -> {
            ServerPlayer self = c.getSource().getPlayer();
            return SharedSuggestionProvider.suggest(core() == null || self == null ? List.of()
                    : core().spars.incoming(self.getUUID()).stream().map(SparManager.Invite::fromName).toList(), b);
        });
    }

    /** @param action returns an error, or null when the players have already been told */
    private static int spar(CommandContext<CommandSourceStack> c, Function<ServerPlayer, Msg> action) {
        ServerPlayer self = c.getSource().getPlayer();
        if (self == null) return fail(c.getSource(), Texts.SPAR_PLAYERS_ONLY.of());
        Msg error = action.apply(self);
        return error == null ? 1 : fail(c.getSource(), error);
    }

    private static Msg sparRequest(ServerPlayer self, String name) {
        ServerPlayer other = self.server.getPlayerList().getPlayerByName(name);
        if (other == null) return Texts.SPAR_OFFLINE.of(name);
        return core().spars.request(self.getUUID(), self.getScoreboardName(), other.getUUID(),
                other.getScoreboardName());
    }

    private static Msg sparStatus(ServerPlayer self) {
        SparManager spars = core().spars;
        if (!core().config.get().sparEnabled) return Texts.SPAR_DISABLED.of();
        UUID id = self.getUUID();
        SparManager.Spar active = spars.current(id);
        if (active != null) {
            self.sendSystemMessage(Chat.line(Texts.SPAR_STATUS.of(), Texts.SPAR_STATUS_ACTIVE.of(
                    active.partnerName(id), Format.clock(spars.secondsLeft(active)))));
            return null;
        }
        List<SparManager.Invite> incoming = spars.incoming(id);
        List<SparManager.Invite> outgoing = spars.outgoing(id);
        for (SparManager.Invite i : incoming) self.sendSystemMessage(Chat.sparInvite(i.fromName()));
        for (SparManager.Invite i : outgoing) {
            self.sendSystemMessage(Chat.line(Texts.SPAR_STATUS.of(), Texts.SPAR_STATUS_WAITING.of(i.toName())));
        }
        if (incoming.isEmpty() && outgoing.isEmpty()) self.sendSystemMessage(Chat.of(Texts.SPAR_NONE.of()));
        return null;
    }

    // ---- history based ----

    private static int last(CommandSourceStack s, PlayerProfile profile) {
        return history(s, () -> core().storage.lastFight(profile.uuid), f -> {
            if (f == null) {
                fail(s, Texts.NO_DATA.of());
                return;
            }
            FightRecord.Participant p = f.participant(profile.uuid);
            header(s, Texts.LAST_HEADER.of(p.name, f.type, num(f.durationSeconds)));
            line(s, Texts.OPPONENTS.of(), lit(FightBreakdown.opponents(f, p)));
            Msg result = FightBreakdown.result(p);
            if (!f.valid) result = Texts.NOT_COUNTED.of(result);
            else if (p.repeatOpponent) result = Texts.REPEAT_OPPONENT.of(result);
            line(s, Texts.RESULT.of(), result);
            for (FightBreakdown.Line l : FightBreakdown.metrics(p)) line(s, l.label(), l.value());
            line(s, Texts.ELO_SKILL.of(), lit(signed(p.eloAfter - p.eloBefore) + " / " + signed(p.skillAfter - p.skillBefore)));
        });
    }

    private static int losses(CommandContext<CommandSourceStack> c, String name, String periodText) {
        Period period = parsePeriod(periodText);
        if (period == null) return fail(c.getSource(), Texts.PERIOD.of(String.join(", ", LOSS_PERIODS)));
        return withPlayer(c, name, (s, profile) -> {
            long since = System.currentTimeMillis() - period.millis;
            return history(s, () -> core().storage.fightsSince(profile.uuid, since), fights -> {
                LossReport r = LossReport.of(profile.uuid, fights, since);
                header(s, Texts.LOSSES_HEADER.of(profile.name, period.label));
                line(s, Texts.FIGHTS.of(), Texts.LOSSES_FIGHTS.of(r.fights, r.defeats));
                line(s, Texts.CONSUMABLES.of(), lit(r.consumables.isEmpty() ? "—" : counts(r.consumables)));
                line(s, Texts.ARMOR_WEAR.of(), lit(String.valueOf(r.armorWear)));
                line(s, Texts.SPENT_VALUE.of(), lit(num(r.consumedValue)));
                line(s, Texts.LOST_LOOT.of(), lit((r.lostItems.isEmpty() ? "—" : counts(r.lostItems))
                        + " = " + num(r.lostLootValue)));
                line(s, Texts.TOTAL.of(), lit(num(r.totalValue)));
            });
        });
    }

    private static int dossier(CommandContext<CommandSourceStack> c, String periodText, String kit) {
        // A dossier covers whole days (dossiers/<uuid>_<N>d.json), so hours are refused rather than rounded up
        Period period = periodText.endsWith("d") ? parsePeriod(periodText) : null;
        if (period == null) return fail(c.getSource(), Texts.PERIOD.of(String.join(", ", DOSSIER_PERIODS)));
        return withPlayer(c, word(c, "player"), (s, profile) -> {
            Msg error = kitError(profile, kit);
            if (error != null) return fail(s, error);
            return history(s, () -> core().exportDossier(profile, period.days(), CombatKit.byKey(kit)),
                    file -> line(s, Texts.DOSSIER.of(), lit(file.toString())));
        });
    }

    private static int exportDataset(CommandSourceStack s, Environment environment) {
        return history(s, () -> core().exportDataset(environment), done -> {
            if (done == null) {
                fail(s, Texts.DATASET_EMPTY.of());
                return;
            }
            Constants.LOG.info("{} exported {} fights to {}", s.getTextName(), done.fights(), done.file());
            s.sendSuccess(() -> Chat.of(Texts.DATASET_DONE.of(done.fights(), done.file().toString())), false);
        });
    }

    private interface Reply<T> {
        void accept(T value);
    }

    /** Runs the reply on the server thread once the background read is done. */
    private static <T> int history(CommandSourceStack s, Supplier<CompletableFuture<T>> query, Reply<T> reply) {
        ServerPlayer player = s.getPlayer();
        if (player != null && !s.hasPermission(OP_LEVEL)
                && !HISTORY_QUERIES.tryUse(player, System.currentTimeMillis())) {
            return fail(s, Texts.TOO_OFTEN.of());
        }
        query.get().whenCompleteAsync((value, error) -> {
            if (error != null) {
                Constants.LOG.error("Reading PvP history failed", error);
                fail(s, Texts.HISTORY_FAILED.of());
            } else {
                reply.accept(value);
            }
        }, s.getServer());
        return 1;
    }

    private static Period parsePeriod(String text) {
        Matcher m = PERIOD.matcher(text);
        if (!m.matches()) return null;
        long amount = Long.parseLong(m.group(1));
        return amount == 0 ? null : new Period(text, amount * (m.group(2).equals("d") ? 86_400_000L : 3_600_000L));
    }

    // ---- config ----

    private static int listConfig(CommandContext<CommandSourceStack> c) {
        header(c.getSource(), Texts.CONFIG_HEADER.of());
        for (String key : core().config.keys()) {
            if (!key.startsWith("itemValues.")) line(c.getSource(), lit(key), lit(core().config.display(key)));
        }
        return 1;
    }

    private static int showConfig(CommandContext<CommandSourceStack> c) {
        String key = word(c, "key");
        String value = core().config.display(key);
        if (value == null) return fail(c.getSource(), Texts.CONFIG_UNKNOWN.of(key));
        line(c.getSource(), lit(key), lit(value));
        return 1;
    }

    private static int setConfig(CommandContext<CommandSourceStack> c) {
        CommandSourceStack s = c.getSource();
        String key = word(c, "key");
        String error = core().setConfig(key, word(c, "value"));
        if (error != null) return fail(s, Texts.CONFIG_ERROR.of(error));
        Constants.LOG.info("{} changed config {} to {}", s.getTextName(), key, core().config.display(key));
        line(s, lit(key), lit(core().config.display(key)));
        if (key.endsWith("PermissionLevel")) {
            // Clients cache the command tree
            s.getServer().getPlayerList().getPlayers().forEach(p -> s.getServer().getCommands().sendCommands(p));
        }
        return 1;
    }

    // ---- reset ----

    private static int resetPlayer(CommandContext<CommandSourceStack> c) {
        CommandSourceStack s = c.getSource();
        String target = word(c, "player");
        // Whoever is online under this name now, not a former owner of it
        ServerPlayer online = s.getServer().getPlayerList().getPlayerByName(target);
        PlayerProfile known = online == null ? core().storage.find(target) : null;
        if (online == null && known == null) return fail(s, Texts.RESET_UNKNOWN.of(target));
        UUID id = online != null ? online.getUUID() : known.uuid;
        String name = online != null ? online.getScoreboardName() : known.name;
        core().resets.resetPlayer(id, name);
        Constants.LOG.info("{} reset the PvP statistics of {} ({})", s.getTextName(), name, id);
        s.sendSuccess(() -> Chat.of(Texts.RESET_DONE.of(name)), false);
        return 1;
    }

    private static int askResetAll(CommandContext<CommandSourceStack> c) {
        CommandSourceStack s = c.getSource();
        int profiles = core().resets.requestAll(s.getTextName());
        s.sendSuccess(() -> Chat.of(Texts.RESET_ALL_ASK.of(profiles, StatsReset.CONFIRM_SECONDS)), false);
        if (s.getPlayer() != null) {
            s.sendSuccess(() -> Chat.button(Texts.RESET_ALL_CONFIRM.of(), "/pvp reset all confirm",
                    ChatFormatting.RED), false);
        }
        return 1;
    }

    private static int resetAll(CommandContext<CommandSourceStack> c) {
        CommandSourceStack s = c.getSource();
        StatsReset.Summary done;
        try {
            done = core().resets.confirmAll(s.getTextName());
        } catch (IOException e) {
            Constants.LOG.error("PvP statistics could not be backed up, nothing was reset", e);
            return fail(s, Texts.RESET_ALL_FAILED.of());
        }
        if (done == null) return fail(s, Texts.RESET_ALL_EXPIRED.of());
        Constants.LOG.info("{} reset all PvP statistics, backup in {}", s.getTextName(), done.backup());
        s.sendSuccess(() -> Chat.of(Texts.RESET_ALL_DONE.of(done.profiles(), done.backup().toString())), false);
        return 1;
    }

    // ---- formatting ----

    private static void header(CommandSourceStack s, Msg text) {
        s.sendSuccess(() -> Chat.header(text), false);
    }

    private static void line(CommandSourceStack s, Msg label, Msg value) {
        s.sendSuccess(() -> Chat.line(label, value), false);
    }

    /** A line with its value in the colour of the tier. */
    private static void line(CommandSourceStack s, Msg label, Msg value, PvpTier tier) {
        s.sendSuccess(() -> Chat.line(label, value, tier.color()), false);
    }

    private static int fail(CommandSourceStack s, Msg text) {
        s.sendFailure(Chat.of(text));
        return 0;
    }

    private static Msg lit(String text) {
        return Msg.literal(text);
    }

    private static double avg(List<FightSample> samples, ToDoubleFunction<FightSample> f) {
        return samples.stream().mapToDouble(f).average().orElse(0);
    }
}
