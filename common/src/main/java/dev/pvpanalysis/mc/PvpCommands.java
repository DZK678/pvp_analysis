package dev.pvpanalysis.mc;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import dev.pvpanalysis.Constants;
import dev.pvpanalysis.core.PvpAnalysis;
import dev.pvpanalysis.core.cost.LossReport;
import dev.pvpanalysis.core.model.DisconnectReason;
import dev.pvpanalysis.core.model.FightRecord;
import dev.pvpanalysis.core.model.FightSample;
import dev.pvpanalysis.core.model.PlayerProfile;
import dev.pvpanalysis.core.rating.PvpTier;
import dev.pvpanalysis.core.rating.SkillCalculator;
import dev.pvpanalysis.core.review.PlayerReview;
import dev.pvpanalysis.core.review.PlayerReviewAnalyzer;
import dev.pvpanalysis.mc.menu.DossierMenus;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.level.ServerPlayer;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** The /pvp command tree, shared by both loaders. Replies go only to the caller. */
public final class PvpCommands {
    private static final int OP_LEVEL = 2;
    private static final long HISTORY_COOLDOWN_MILLIS = 1000;
    private static final Pattern PERIOD = Pattern.compile("(\\d{1,3})([hd])");
    private static final Map<UUID, Long> lastHistoryQuery = new HashMap<>();

    private record Period(String label, long millis) {
        int days() {
            return (int) Math.max(1, millis / 86_400_000L);
        }
    }

    private PvpCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(literal("pvp")
                .requires(s -> core() != null && (s.hasPermission(OP_LEVEL) || mayUse(s)))
                .then(literal("stats")
                        .executes(c -> withPlayer(c, null, PvpCommands::stats))
                        .then(playerArg().executes(c -> withPlayer(c, word(c, "player"), PvpCommands::stats))))
                .then(literal("review")
                        .executes(c -> withPlayer(c, null, PvpCommands::review))
                        .then(playerArg().executes(c -> withPlayer(c, word(c, "player"), PvpCommands::review))))
                .then(literal("menu")
                        .executes(c -> withPlayer(c, null, PvpCommands::menu))
                        .then(playerArg().executes(c -> withPlayer(c, word(c, "player"), PvpCommands::menu))))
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
                                .then(periodArg().executes(c -> losses(c, word(c, "player"), word(c, "period"))))))
                .then(literal("dossier").requires(s -> s.hasPermission(OP_LEVEL))
                        .then(playerArg()
                                .executes(c -> dossier(c, "30d"))
                                .then(periodArg().executes(c -> dossier(c, word(c, "period"))))))
                .then(literal("config").requires(s -> s.hasPermission(OP_LEVEL))
                        .executes(PvpCommands::listConfig)
                        .then(argument("key", StringArgumentType.string())
                                .suggests((c, b) -> SharedSuggestionProvider.suggest(core().config.keys().stream()
                                        .map(StringArgumentType::escapeIfRequired), b))
                                .executes(PvpCommands::showConfig)
                                .then(argument("value", StringArgumentType.greedyString())
                                        .executes(PvpCommands::setConfig)))));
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
                SharedSuggestionProvider.suggest(core() != null && mayViewOthers(c.getSource())
                        ? core().storage.profiles().stream().map(p -> p.name).toList() : List.of(), b));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> periodArg() {
        return argument("period", StringArgumentType.word())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(List.of("24h", "7d", "30d"), b));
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
        if (name == null && self == null) return fail(s, "Вкажіть гравця");
        boolean own = name == null || self != null && name.equalsIgnoreCase(self.getScoreboardName());
        if (!own && !mayViewOthers(s)) return fail(s, "Немає прав переглядати дані інших гравців");
        PlayerProfile p = own ? core().storage.profile(self.getUUID()) : core().storage.findByName(name);
        return p == null ? fail(s, "Немає даних про бої") : action.run(s, p);
    }

    // ---- stats / top ----

    private static int stats(CommandSourceStack s, PlayerProfile p) {
        header(s, "Статистика " + p.name);
        line(s, "Skill Score", num(p.skill) + " / 1000");
        line(s, "Тір", tierText(p));
        line(s, "Ело (форма)", num(p.elo) + " (пік " + num(p.peakElo) + ")");
        line(s, "Бої", p.validFights + " валідних, " + p.wins + "W / " + p.losses + "L / " + p.draws + "D"
                + (p.combatLogs > 0 ? ", комбат-логів: " + p.combatLogs : ""));
        List<FightSample> recent = SkillCalculator.window(p.samples, core().config.get());
        if (!recent.isEmpty()) {
            line(s, "Середня шкода", num(avg(recent, f -> f.damageDealt)) + " завдано / "
                    + num(avg(recent, f -> f.damageTaken)) + " отримано");
            line(s, "Середні метрики", "крити " + pct(avg(recent, f -> f.critRate)) + ", комбо "
                    + num(avg(recent, f -> f.maxCombo)) + ", витрати " + num(avg(recent, f -> f.consumedValue)));
            if (p.avgAttackCharge != null || p.avgRetotemTicks != null) {
                line(s, "Механіка", (p.avgAttackCharge != null ? "заряд атаки " + pct(p.avgAttackCharge) : "")
                        + (p.avgAttackCharge != null && p.avgRetotemTicks != null ? ", " : "")
                        + (p.avgRetotemTicks != null ? "ретотем " + num(p.avgRetotemTicks) + " тіків" : ""));
            }
            line(s, "Стиль", String.join(", ", p.style.tags()));
            line(s, "Коефіцієнти", p.style.coefficients().entrySet().stream().filter(e -> e.getValue() >= 0.1)
                    .sorted(Map.Entry.<String, Double>comparingByValue().reversed()).limit(6)
                    .map(e -> e.getKey() + " " + String.format(Locale.ROOT, "%.2f", e.getValue()))
                    .collect(Collectors.joining(", ")));
        }
        if (!p.techniqueTotals.isEmpty()) line(s, "Техніки", counts(p.techniqueTotals));
        menuButton(s, p);
        return 1;
    }

    private static int menu(CommandSourceStack s, PlayerProfile p) {
        ServerPlayer viewer = s.getPlayer();
        if (viewer == null) return fail(s, "Меню доступне лише гравцям");
        DossierMenus.open(viewer, p);
        return 1;
    }

    /** A clickable line that opens the dossier menu; only for players, the console cannot open menus. */
    private static void menuButton(CommandSourceStack s, PlayerProfile p) {
        if (s.getPlayer() == null) return;
        String command = "/pvp menu " + p.name;
        s.sendSuccess(() -> Component.literal("[Відкрити меню]").withStyle(style -> style
                .withColor(ChatFormatting.GREEN).withUnderlined(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, command))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(command)))), false);
    }

    private static int top(CommandContext<CommandSourceStack> c, boolean byElo) {
        CommandSourceStack s = c.getSource();
        List<PlayerProfile> top = core().top(byElo);
        header(s, byElo ? "Топ за Ело (поточна форма)" : "Топ за Skill Score");
        if (top.isEmpty()) {
            line(s, "Порожньо", "потрібно щонайменше " + core().config.get().minFightsForTop + " валідних боїв");
        }
        for (int i = 0; i < top.size(); i++) {
            PlayerProfile p = top.get(i);
            String tier = core().tier(p).name();
            line(s, (i + 1) + ". " + p.name + " [" + tier + "]", byElo ? num(p.elo) + " (Skill " + num(p.skill) + ")"
                    : num(p.skill) + " (Ело " + num(p.elo) + ")");
        }
        return top.size();
    }

    private static String tierText(PlayerProfile p) {
        PvpTier tier = core().tier(p);
        if (tier != PvpTier.UNRANKED) return tier.name();
        return "UNRANKED (ще " + (core().config.get().minFightsForTier - p.validFights) + " валідних боїв)";
    }

    private static int review(CommandSourceStack s, PlayerProfile p) {
        PlayerReview r = core().review(p);
        header(s, "Розбір " + p.name);
        String tier = r.currentTier.name();
        if (r.provisionalTier != null) tier += " (орієнтовно " + r.provisionalTier + ", ще " + r.fightsToRank + " боїв)";
        line(s, "Тір", tier + ", Skill " + num(r.skill));
        line(s, "Прогрес", r.nextTier == null ? "максимальний тір, порівняння з еталоном HT1"
                : "до " + r.nextTier + " ще " + num(r.pointsToNextTier) + " Skill");
        if (!r.strengths.isEmpty()) {
            line(s, "Сильні сторони", r.strengths.stream()
                    .map(m -> m.label + " " + PlayerReviewAnalyzer.format(m.value, m.unit))
                    .collect(Collectors.joining(", ")));
        }
        for (PlayerReview.MetricResult m : r.weaknesses) {
            s.sendSuccess(() -> Component.literal("✗ " + m.label + ": ").withStyle(ChatFormatting.RED)
                    .append(Component.literal(PlayerReviewAnalyzer.format(m.value, m.unit) + " / треба "
                            + PlayerReviewAnalyzer.format(m.target, m.unit) + " для " + r.targetTier)
                            .withStyle(ChatFormatting.WHITE)), false);
        }
        for (String tip : r.recommendations) {
            s.sendSuccess(() -> Component.literal("» ").withStyle(ChatFormatting.AQUA)
                    .append(Component.literal(tip).withStyle(ChatFormatting.GRAY)), false);
        }
        menuButton(s, p);
        return 1;
    }

    // ---- history based ----

    private static int last(CommandSourceStack s, PlayerProfile profile) {
        return history(s, () -> core().storage.lastFight(profile.uuid), f -> {
            if (f == null) {
                fail(s, "Немає даних про бої");
                return;
            }
            FightRecord.Participant p = f.participant(profile.uuid);
            header(s, "Останній бій " + p.name + " (" + f.type + ", " + num(f.durationSeconds) + " с)");
            line(s, "Суперники", f.participants.stream().filter(o -> o != p).map(o -> o.name)
                    .collect(Collectors.joining(", ")));
            line(s, "Результат", switch (p.outcome) {
                case WIN -> "перемога";
                case LOSS -> !p.combatLogged ? "поразка"
                        : p.disconnectReason == DisconnectReason.TIMEOUT ? "поразка (обрив зв'язку, не повернувся)"
                        : "поразка (вихід під час бою)";
                case DRAW -> "нічия";
            } + (!f.valid ? " — бій не зараховано" : p.repeatOpponent ? " — повторний суперник, без Ело" : ""));
            line(s, "Шкода", num(p.damageDealt) + " завдано / " + num(p.damageTaken) + " отримано");
            line(s, "Удари", p.meleeHits + ", крити " + pct(p.critRate) + ", макс. комбо " + p.maxCombo
                    + ", пробито щитів " + p.shieldsDisabled
                    + (p.rangedShots > 0 ? ", точність стрільби " + pct(p.rangedAccuracy) : ""));
            if (p.avgAttackCharge != null) line(s, "Заряд атаки", "у середньому " + pct(p.avgAttackCharge));
            if (p.shieldBlocks > 0 || p.meleeHitsTaken > 0) {
                line(s, "Захист", "блоків щитом " + p.shieldBlocks + " (парирувань " + p.shieldParries
                        + "), джамп-ресетів " + p.jumpResets + " з " + p.meleeHitsTaken + " ударів");
            }
            if (!p.techniques.isEmpty()) line(s, "Техніки", counts(p.techniques));
            String retotem = p.avgRetotemTicks == null ? ""
                    : ", ретотем у середньому за " + num(p.avgRetotemTicks) + " тіків";
            line(s, "Витрачено тотемів", p.totemsPopped + " (усі витрати: " + num(p.consumedValue) + ")" + retotem);
            if (p.healsUsed + p.enemyHeals > 0) {
                line(s, "Хіл", p.healsUsed + " (марно " + p.wastedHeals + ", вилікувано ворога " + p.enemyHeals + ")");
            }
            if (!p.consumables.isEmpty()) line(s, "Витратники", counts(p.consumables));
            line(s, "Знос броні", String.valueOf(p.armorWear));
            line(s, "Втрачений лут", num(p.lostLootValue));
            line(s, "Ело / Skill", signed(p.eloAfter - p.eloBefore) + " / " + signed(p.skillAfter - p.skillBefore));
        });
    }

    private static int losses(CommandContext<CommandSourceStack> c, String name, String periodText) {
        Period period = parsePeriod(periodText);
        if (period == null) return fail(c.getSource(), "Період: 24h, 7d, 30d");
        return withPlayer(c, name, (s, profile) -> {
            long since = System.currentTimeMillis() - period.millis;
            return history(s, () -> core().storage.fightsSince(profile.uuid, since), fights -> {
                LossReport r = LossReport.of(profile.uuid, fights, since);
                header(s, "Втрати " + profile.name + " за " + period.label);
                line(s, "Бої", r.fights + ", поразок " + r.defeats);
                line(s, "Витратники", (r.consumables.isEmpty() ? "—" : counts(r.consumables)));
                line(s, "Знос броні", String.valueOf(r.armorWear));
                line(s, "Вартість витрат", num(r.consumedValue));
                line(s, "Втрачений лут", (r.lostItems.isEmpty() ? "—" : counts(r.lostItems))
                        + " = " + num(r.lostLootValue));
                line(s, "Разом", num(r.totalValue));
            });
        });
    }

    private static int dossier(CommandContext<CommandSourceStack> c, String periodText) {
        Period period = parsePeriod(periodText);
        if (period == null) return fail(c.getSource(), "Період: 7d, 30d");
        return withPlayer(c, word(c, "player"), (s, profile) ->
                history(s, () -> core().exportDossier(profile, period.days()), file -> line(s, "Досьє", file.toString())));
    }

    private interface Reply<T> {
        void accept(T value);
    }

    /** Runs the reply on the server thread once the background read is done. */
    private static <T> int history(CommandSourceStack s, Supplier<CompletableFuture<T>> query, Reply<T> reply) {
        ServerPlayer player = s.getPlayer();
        if (player != null && !s.hasPermission(OP_LEVEL)) {
            long now = System.currentTimeMillis();
            Long previous = lastHistoryQuery.get(player.getUUID());
            if (previous != null && now - previous < HISTORY_COOLDOWN_MILLIS) return fail(s, "Занадто часто");
            lastHistoryQuery.put(player.getUUID(), now);
        }
        query.get().whenCompleteAsync((value, error) -> {
            if (error != null) {
                Constants.LOG.error("Reading PvP history failed", error);
                fail(s, "Не вдалося прочитати історію боїв");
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
        header(c.getSource(), "Конфіг");
        for (String key : core().config.keys()) {
            if (!key.startsWith("itemValues.")) line(c.getSource(), key, core().config.display(key));
        }
        return 1;
    }

    private static int showConfig(CommandContext<CommandSourceStack> c) {
        String key = word(c, "key");
        String value = core().config.display(key);
        if (value == null) return fail(c.getSource(), "Невідомий параметр: " + key);
        line(c.getSource(), key, value);
        return 1;
    }

    private static int setConfig(CommandContext<CommandSourceStack> c) {
        CommandSourceStack s = c.getSource();
        String key = word(c, "key");
        String error = core().setConfig(key, word(c, "value"));
        if (error != null) return fail(s, "Помилка: " + error);
        Constants.LOG.info("{} changed config {} to {}", s.getTextName(), key, core().config.display(key));
        line(s, key, core().config.display(key));
        if (key.endsWith("PermissionLevel")) {
            // Clients cache the command tree
            s.getServer().getPlayerList().getPlayers().forEach(p -> s.getServer().getCommands().sendCommands(p));
        }
        return 1;
    }

    // ---- formatting ----

    private static void header(CommandSourceStack s, String text) {
        s.sendSuccess(() -> Component.literal("— " + text + " —").withStyle(ChatFormatting.GOLD), false);
    }

    private static void line(CommandSourceStack s, String label, String value) {
        s.sendSuccess(() -> Component.literal(label + ": ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(value).withStyle(ChatFormatting.WHITE)), false);
    }

    private static int fail(CommandSourceStack s, String text) {
        s.sendFailure(Component.literal(text));
        return 0;
    }

    private static double avg(List<FightSample> samples, ToDoubleFunction<FightSample> f) {
        return samples.stream().mapToDouble(f).average().orElse(0);
    }

    private static String counts(Map<String, Integer> map) {
        return map.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue(Comparator.reverseOrder()))
                .limit(12).map(e -> e.getKey().replace("minecraft:", "") + " ×" + e.getValue())
                .collect(Collectors.joining(", "));
    }

    private static String num(double v) {
        return String.format(Locale.ROOT, v == Math.rint(v) ? "%.0f" : "%.1f", v);
    }

    private static String signed(double v) {
        return String.format(Locale.ROOT, "%+.1f", v);
    }

    private static String pct(double v) {
        return Math.round(v * 100) + "%";
    }
}
