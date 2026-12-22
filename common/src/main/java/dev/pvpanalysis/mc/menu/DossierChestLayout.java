package dev.pvpanalysis.mc.menu;

import dev.pvpanalysis.core.rating.PvpTier;
import dev.pvpanalysis.core.review.DossierView;
import dev.pvpanalysis.core.text.Msg;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.Unit;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.ResolvableProfile;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Fills the 54 slots of {@link PvpChestMenu}. Only clients without the mod see this menu, and they have no mod
 * translations, so its text is plain English.
 *
 * <p>Rows: 0 tier, head and style; 1 progress to the next tier; 2-4 metrics
 * on the left and the review on the right; 5 the close button. Everything else is decorative glass.
 */
public final class DossierChestLayout {
    public static final int TIER = 1;
    public static final int HEAD = 4;
    public static final int STYLE = 7;
    /** Slots 10..16 show progress to the next tier, one pane per seventh. */
    public static final int PROGRESS_FROM = 10;
    public static final int PROGRESS_SLOTS = 7;
    public static final int STRENGTHS = 24;
    public static final int WEAKNESSES = 33;
    public static final int RECOMMENDATIONS = 42;
    public static final int CLOSE = 49;
    /** Metric key to its slot and item; shield_parries is shown on the defense shield. */
    static final Map<String, Integer> METRIC_SLOTS = Map.of(
            "attack_charge", 19, "damage_ratio", 20, "crit_rate", 21, "defense", 22,
            "retotem", 28, "heal_efficiency", 29, "mace_techniques", 30, "spear_techniques", 31,
            "mechanics", 37, "consistency", 38);
    private static final Map<String, Item> METRIC_ITEMS = Map.of(
            "attack_charge", Items.DIAMOND_SWORD, "damage_ratio", Items.NETHERITE_AXE,
            "crit_rate", Items.SPECTRAL_ARROW, "defense", Items.SHIELD,
            "retotem", Items.TOTEM_OF_UNDYING, "heal_efficiency", Items.GOLDEN_APPLE,
            "mace_techniques", Items.MACE, "spear_techniques", Items.TRIDENT,
            "mechanics", Items.BLAZE_POWDER, "consistency", Items.CLOCK);
    private static final int LORE_WIDTH = 40;

    private DossierChestLayout() {
    }

    public static Container fill(DossierView v, ResolvableProfile head) {
        SimpleContainer c = new SimpleContainer(PvpChestMenu.SIZE);
        for (int i = 0; i < PvpChestMenu.SIZE; i++) {
            int row = i / 9;
            c.setItem(i, pane(row == 0 || row == 5 || i % 9 == 0 || i % 9 == 8
                    ? Items.BLACK_STAINED_GLASS_PANE : Items.GRAY_STAINED_GLASS_PANE));
        }
        c.setItem(TIER, tier(v));
        ItemStack skull = new ItemStack(Items.PLAYER_HEAD);
        skull.set(DataComponents.PROFILE, head);
        c.setItem(HEAD, named(skull, text(v.name(), ChatFormatting.GOLD), List.of(
                line("Tier: ", tierText(v)),
                line("Skill Score: ", num(v.skill()) + " / 1000"),
                line("Elo: ", num(v.elo()) + " (peak " + num(v.peakElo()) + ")"),
                line("Fights: ", v.validFights() + " valid, " + v.wins() + "W / " + v.losses() + "L / "
                        + v.draws() + "D"))));
        c.setItem(STYLE, named(new ItemStack(Items.NAME_TAG), text("Combat style", ChatFormatting.AQUA),
                v.styleTags().isEmpty() ? List.of(gray("No data yet"))
                        : v.styleTags().stream().<Component>map(t -> text("• " + t.english(), ChatFormatting.WHITE)).toList()));
        progress(c, v);
        for (DossierView.Metric m : v.metrics()) {
            Integer slot = METRIC_SLOTS.get(m.key());
            if (slot != null) c.setItem(slot, metric(m, v));
        }
        c.setItem(STRENGTHS, insights(Items.EMERALD, "Strengths", ChatFormatting.GREEN, v.strengths(), v, true));
        c.setItem(WEAKNESSES, insights(Items.REDSTONE, "Top weaknesses (up to 3)", ChatFormatting.RED, v.weaknesses(), v, false));
        List<Component> tips = new ArrayList<>();
        for (Msg tip : v.recommendations()) {
            List<String> lines = wrap(tip.english());
            for (int i = 0; i < lines.size(); i++) tips.add(text((i == 0 ? "» " : "  ") + lines.get(i), ChatFormatting.GRAY));
        }
        if (tips.isEmpty()) tips.add(gray("No tips yet"));
        c.setItem(RECOMMENDATIONS, named(new ItemStack(Items.BOOK), text("Recommendations", ChatFormatting.AQUA), tips));
        c.setItem(CLOSE, named(new ItemStack(Items.BARRIER), text("Close", ChatFormatting.RED), List.of()));
        return c;
    }

    private static ItemStack tier(DossierView v) {
        List<Component> lore = new ArrayList<>();
        lore.add(line("Skill Score: ", num(v.skill())));
        if (v.provisionalTier() != null) {
            lore.add(line("About: ", v.provisionalTier() + ", " + v.fightsToRank() + " more valid fights"));
        }
        if (v.nextTier() == null) {
            lore.add(text("Top tier", ChatFormatting.GOLD));
        } else {
            lore.add(line("Next: ", v.nextTier() + ", " + num(v.pointsToNextTier()) + " Skill to go"));
            lore.add(text(bar(v.tierProgress()) + " " + pct(v.tierProgress()), ChatFormatting.GREEN));
        }
        MutableComponent name = text("Tier " + tierText(v), ChatFormatting.WHITE)
                .withStyle(style -> style.withColor(PvpTier.valueOf(v.tier()).color()));
        return named(new ItemStack(Items.NETHER_STAR), name, lore);
    }

    private static void progress(SimpleContainer c, DossierView v) {
        int filled = (int) Math.floor(v.tierProgress() * PROGRESS_SLOTS + 1e-9);
        Component name = text(v.nextTier() == null ? "Top tier"
                : "Progress to " + v.nextTier() + ": " + pct(v.tierProgress()), ChatFormatting.GREEN);
        List<Component> lore = v.nextTier() == null ? List.of()
                : List.of(gray(num(v.pointsToNextTier()) + " Skill Score to go"));
        for (int i = 0; i < PROGRESS_SLOTS; i++) {
            Item item = i < filled ? Items.LIME_STAINED_GLASS_PANE : Items.LIGHT_GRAY_STAINED_GLASS_PANE;
            c.setItem(PROGRESS_FROM + i, named(new ItemStack(item), name, lore));
        }
    }

    private static ItemStack metric(DossierView.Metric m, DossierView v) {
        ItemStack stack = new ItemStack(METRIC_ITEMS.getOrDefault(m.key(), Items.PAPER));
        List<Component> lore = new ArrayList<>();
        ChatFormatting color;
        if (!m.measured()) {
            color = ChatFormatting.GRAY;
            lore.add(gray("N/A, not measured yet"));
        } else {
            color = m.score() == null ? ChatFormatting.YELLOW
                    : m.score() >= v.targetScore() ? ChatFormatting.GREEN : ChatFormatting.RED;
            lore.add(line("Value: ", m.value().english()));
            if (m.score() != null) {
                lore.add(line("Score: ", Math.round(m.score() * 100) + " / 100 (" + v.targetTier() + " needs "
                        + Math.round(v.targetScore() * 100) + ")"));
            }
            for (Msg detail : m.details()) lore.add(gray(detail.english()));
        }
        if (m.key().equals("defense")) {
            v.metrics().stream().filter(o -> o.key().equals("shield_parries") && o.measured()).findFirst()
                    .ifPresent(p -> lore.add(line("Shield parries: ", p.value().english())));
        }
        return named(stack, text(m.label().english(), color), lore);
    }

    private static ItemStack insights(Item item, String title, ChatFormatting color, List<DossierView.Insight> list,
                                      DossierView v, boolean strengths) {
        List<Component> lore = new ArrayList<>();
        for (DossierView.Insight i : list) {
            lore.add(text("• " + i.label().english() + ": " + i.value().english(), color));
            lore.add(gray(strengths ? "  " + i.gap().english() + " above " + v.targetTier()
                    : "  " + v.targetTier() + " needs " + i.target().english() + " (" + i.gap().english() + " short)"));
        }
        if (lore.isEmpty()) lore.add(gray(strengths ? "None yet" : "None, all at " + v.targetTier() + " level"));
        return named(new ItemStack(item), text(title, color), lore);
    }

    private static ItemStack pane(Item item) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.HIDE_TOOLTIP, Unit.INSTANCE);
        return stack;
    }

    private static ItemStack named(ItemStack stack, Component name, List<Component> lore) {
        stack.set(DataComponents.CUSTOM_NAME, name);
        stack.set(DataComponents.LORE, new ItemLore(List.copyOf(lore)));
        stack.update(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY, m -> m.withTooltip(false));
        stack.set(DataComponents.HIDE_ADDITIONAL_TOOLTIP, Unit.INSTANCE);
        return stack;
    }

    private static String tierText(DossierView v) {
        return v.provisionalTier() == null ? v.tier() : v.tier() + " (about " + v.provisionalTier() + ")";
    }

    /** Names and lore are italic by default; dossier text is not. */
    private static MutableComponent text(String s, ChatFormatting color) {
        return Component.literal(s).withStyle(style -> style.withItalic(false).applyFormat(color));
    }

    private static Component gray(String s) {
        return text(s, ChatFormatting.GRAY);
    }

    private static Component line(String label, String value) {
        return text(label, ChatFormatting.GRAY).append(text(value, ChatFormatting.WHITE));
    }

    static String bar(double progress) {
        int filled = (int) Math.round(Math.clamp(progress, 0.0, 1.0) * 10);
        return "■".repeat(filled) + "□".repeat(10 - filled);
    }

    /** Splits text into lines of at most {@link #LORE_WIDTH} characters, at spaces where possible. */
    static List<String> wrap(String s) {
        List<String> lines = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : s.split(" ")) {
            if (!line.isEmpty() && line.length() + 1 + word.length() > LORE_WIDTH) {
                lines.add(line.toString());
                line.setLength(0);
            }
            if (!line.isEmpty()) line.append(' ');
            line.append(word);
        }
        if (!line.isEmpty()) lines.add(line.toString());
        return lines;
    }

    private static String num(Double v) {
        if (v == null) return "—";
        return String.format(Locale.ROOT, v == Math.rint(v) ? "%.0f" : "%.1f", v);
    }

    private static String pct(double v) {
        return Math.round(v * 100) + "%";
    }
}
