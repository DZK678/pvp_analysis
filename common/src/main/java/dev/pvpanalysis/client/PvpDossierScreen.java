package dev.pvpanalysis.client;

import dev.pvpanalysis.core.model.CombatKit;
import dev.pvpanalysis.core.rating.PvpTier;
import dev.pvpanalysis.core.review.DossierView;
import dev.pvpanalysis.core.review.KitDossiers;
import dev.pvpanalysis.core.text.Msg;
import dev.pvpanalysis.core.text.Texts;
import dev.pvpanalysis.mc.Chat;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.IntStream;

/**
 * The dossier on a modded client: header with tier, Skill and Elo, the tier ladder with progress, core metrics on the
 * left and the review on the right. Sizes follow the GUI scale; both columns scroll when they do not fit. A strip of
 * tabs above the header switches between all fights and the played kits; it is not there without kits. When there is
 * room for every kit, the ones without fights are there too, dimmed, and tell what counts for them.
 */
public final class PvpDossierScreen extends Screen {
    private static final PvpTier[] LADDER = PvpTier.ranked();
    private static final int BG = 0xF0101016;
    private static final int HEADER_BG = 0xFF1A1B24;
    private static final int BORDER = 0xFF34364A;
    private static final int CARD = 0xFF181922;
    private static final int TEXT = 0xFFE8E8EE;
    private static final int MUTED = 0xFF9A9CB0;
    private static final int GOLD = 0xFFFFC94A;
    private static final int GREEN = 0xFF6BD47A;
    private static final int RED = 0xFFFF6B6B;
    private static final int AQUA = 0xFF5FD3E6;
    private static final int TRACK = 0xFF2C2E3C;
    /** The label of a kit without fights. */
    private static final int DIMMED = 0xFF5C5E70;
    /** Black: readable (4.5:1) on the colour of every tier. */
    static final int BADGE_TEXT = 0xFF000000;
    private static final int PAD = 8;
    private static final int ROW = 13;
    private static final String ELLIPSIS = "...";
    private static final String TIP_MARKER = "» ";
    /** In front of the tier of a kit, which rests on fewer fights than the player's own. */
    private static final String APPROXIMATELY = "≈";
    /** Offsets from the top of the panel, below the tab strip. */
    private static final int HEADER_HEIGHT = 58;
    private static final int LADDER_TOP = 63;
    private static final int COLUMNS_TOP = 92;
    private static final int COLUMN_TITLE_HEIGHT = 17;

    private final KitDossiers dossiers;
    /** Keys and names of the tabs, overall first. */
    private final List<String> tabKeys = new ArrayList<>();
    private final List<Component> tabNames = new ArrayList<>();
    /** The shown tab and its dossier; they stay when a resized window rebuilds the widgets. */
    private int tab;
    private DossierView view;
    /** Null while every tab has a button of its own. */
    private DossierGeometry.Pager pager;
    private int left;
    /** Of the panel, and of the header under the tab strip. */
    private int top;
    private int headerTop;
    private int panelWidth;
    private int panelHeight;
    private int columnsTop;
    private int columnsBottom;
    private int leftScroll;
    private int rightScroll;
    private int leftContent;
    private int rightContent;

    public PvpDossierScreen(KitDossiers dossiers) {
        super(Component.translatable("screen.pvp_analysis.dossier.title", dossiers.overall().name()));
        this.dossiers = dossiers;
        tabKeys.add(KitDossiers.OVERALL);
        tabNames.add(Chat.of(Texts.kit(KitDossiers.OVERALL)));
        for (KitDossiers.KitTab kit : dossiers.kits()) {
            tabKeys.add(kit.key());
            tabNames.add(Chat.of(kit.label()));
        }
        show(tabKeys.indexOf(dossiers.selected()));
    }

    private void show(int index) {
        tab = index;
        view = dossiers.view(tabKeys.get(index));
        leftScroll = 0;
        rightScroll = 0;
    }

    @Override
    protected void init() {
        panelWidth = Math.min(width - 16, 460);
        boolean hasKits = !dossiers.kits().isEmpty();
        panelHeight = DossierGeometry.panelHeight(height, hasKits);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        headerTop = top + DossierGeometry.stripHeight(hasKits);
        columnsTop = headerTop + COLUMNS_TOP;
        columnsBottom = top + panelHeight - 30;
        clampScroll();
        pager = null;
        if (hasKits) addTabs();
        addRenderableWidget(Button.builder(Component.translatable("screen.pvp_analysis.dossier.close"),
                b -> onClose()).bounds(width / 2 - 50, top + panelHeight - 25, 100, 20).build());
    }

    private void addTabs() {
        int x = left + PAD;
        int total = panelWidth - PAD * 2;
        // Overall and every kit, played or not
        List<String> keys = new ArrayList<>(List.of(KitDossiers.OVERALL));
        for (CombatKit kit : CombatKit.values()) keys.add(kit.key);
        List<Component> names = keys.stream().<Component>map(k -> Chat.of(Texts.kit(k))).toList();
        boolean[] played = new boolean[keys.size()];
        for (int i = 0; i < keys.size(); i++) played[i] = tabKeys.contains(keys.get(i));

        DossierGeometry.Strip strip = DossierGeometry.strip(widths(names), played, total);
        for (int i = 0; i < strip.tabs().size(); i++) {
            int all = strip.tabs().get(i);
            if (played[all]) addTab(x, strip.spans().get(i), tabKeys.indexOf(keys.get(all)));
            else addUnplayedTab(x, strip.spans().get(i), keys.get(all), names.get(all));
        }
        if (!strip.tabs().isEmpty()) return;
        pager = DossierGeometry.pager(widths(IntStream.range(0, tabNames.size()).mapToObj(this::pageName).toList()),
                total);
        addRenderableWidget(new StripButton(x, pager.previous(), Component.literal("◀"), () -> false,
                () -> Component.translatable("screen.pvp_analysis.dossier.previous_tab", pageName(tab)),
                () -> show(DossierGeometry.wrap(tab - 1, tabKeys.size()))));
        addRenderableWidget(new StripButton(x, pager.next(), Component.literal("▶"), () -> false,
                () -> Component.translatable("screen.pvp_analysis.dossier.next_tab", pageName(tab)),
                () -> show(DossierGeometry.wrap(tab + 1, tabKeys.size()))));
    }

    private void addTab(int stripLeft, DossierGeometry.Span span, int index) {
        addRenderableWidget(new StripButton(stripLeft, span, tabNames.get(index), () -> tab == index,
                () -> Component.translatable("gui.narrate.tab", tab != index ? tabNames.get(index)
                        : Component.translatable("screen.pvp_analysis.dossier.tab_selected", tabNames.get(index))),
                () -> show(index)));
    }

    /** An inactive button: it cannot be clicked or focused, only hovered for what counts for the kit. */
    private void addUnplayedTab(int stripLeft, DossierGeometry.Span span, String key, Component name) {
        StripButton button = new StripButton(stripLeft, span, name, () -> false,
                () -> Component.translatable("gui.narrate.tab", name), () -> {
        });
        button.active = false;
        button.setTooltip(Tooltip.create(Component.translatable("screen.pvp_analysis.dossier.no_fights")
                .append("\n").append(Chat.of(Texts.kitHint(key)))));
        addRenderableWidget(button);
    }

    /** "Crystal (2/5)" */
    private Component pageName(int index) {
        return Component.translatable("screen.pvp_analysis.dossier.page", tabNames.get(index), index + 1,
                tabNames.size());
    }

    private int[] widths(List<Component> texts) {
        return texts.stream().mapToInt(font::width).toArray();
    }

    /** A flat, focusable button of the tab strip: a tab, or an arrow of the pager. */
    private final class StripButton extends AbstractButton {
        private final BooleanSupplier selected;
        private final Supplier<Component> narration;
        private final Runnable action;

        /** @param narration read again after a press, so the narrator tells what is shown now */
        StripButton(int stripLeft, DossierGeometry.Span span, Component label, BooleanSupplier selected,
                    Supplier<Component> narration, Runnable action) {
            super(stripLeft + span.x(), top + 2, span.width(), DossierGeometry.STRIP_HEIGHT - 2, label);
            this.selected = selected;
            this.narration = narration;
            this.action = action;
        }

        @Override
        public void onPress() {
            action.run();
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            boolean shown = selected.getAsBoolean();
            int right = getX() + width;
            int bottom = getY() + height;
            // The selected tab has the colour of the header it belongs to
            g.fill(getX(), getY(), right, bottom, shown ? HEADER_BG : active && isHovered() ? TRACK : CARD);
            if (shown) g.fill(getX(), getY(), right, getY() + 1, GOLD);
            if (isFocused()) g.renderOutline(getX(), getY(), width, height, 0xFFFFFFFF);
            g.drawString(font, getMessage(), getX() + (width - font.width(getMessage())) / 2, getY() + 3,
                    !active ? DIMMED : shown ? GOLD : isHoveredOrFocused() ? TEXT : MUTED, false);
        }

        @Override
        protected MutableComponent createNarrationMessage() {
            return narration.get().copy();
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        g.fill(left, top, left + panelWidth, top + panelHeight, BG);
        g.fill(left, headerTop, left + panelWidth, headerTop + HEADER_HEIGHT, HEADER_BG);
        g.renderOutline(left, top, panelWidth, panelHeight, BORDER);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        if (pager != null) {
            FormattedCharSequence page = fit(pageName(tab), pager.label().width());
            g.drawString(font, page, left + PAD + pager.label().x() + (pager.label().width() - font.width(page)) / 2,
                    top + 5, GOLD, false);
        }
        renderHeader(g);
        renderLadder(g);
        int columnWidth = (panelWidth - PAD * 3) / 2;
        int leftX = left + PAD;
        int rightX = leftX + columnWidth + PAD;
        List<Component> tooltip = new ArrayList<>();
        leftContent = renderColumn(g, leftX, columnWidth, leftScroll,
                Component.translatable("screen.pvp_analysis.dossier.core_metrics"),
                (y, w) -> renderMetrics(g, leftX, y, w, mouseX, mouseY, tooltip));
        rightContent = renderColumn(g, rightX, columnWidth, rightScroll,
                Component.translatable("screen.pvp_analysis.dossier.insights"),
                (y, w) -> renderInsights(g, rightX, y, w));
        clampScroll(); // the content height is only known after drawing
        if (!tooltip.isEmpty()) g.renderComponentTooltip(font, tooltip, mouseX, mouseY);
    }

    private void renderHeader(GuiGraphics g) {
        KitDossiers.KitTab kit = dossiers.tab(tabKeys.get(tab));
        int x = left + PAD;
        int y = headerTop + PAD;
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(1.5f, 1.5f, 1);
        g.drawString(font, view.name(), 0, 0, GOLD, true);
        g.pose().popPose();
        int right = left + panelWidth - PAD;
        int badgeX = x + (int) (font.width(view.name()) * 1.5f) + 8;
        boolean ranked = view.provisionalTier() == null;
        String tier = kit != null && ranked ? APPROXIMATELY + view.tier() : view.tier();
        int badgeWidth = font.width(tier) + 8;
        g.fill(badgeX, y - 1, badgeX + badgeWidth, y + 12, tierColor(view.tier()));
        g.drawString(font, tier, badgeX + 4, y + 2, BADGE_TEXT, false);
        MutableComponent note = Component.empty();
        if (kit != null) {
            note.append(Component.translatable("screen.pvp_analysis.dossier.kit_fights",
                    Chat.of(Texts.confidence(kit.confidence())), view.validFights()));
            if (!ranked) note.append(" · ");
        }
        if (!ranked) {
            note.append(Component.translatable("screen.pvp_analysis.dossier.provisional",
                    view.provisionalTier(), view.fightsToRank()));
        }
        int noteX = badgeX + badgeWidth + 6;
        g.drawString(font, fit(note, right - noteX), noteX, y + 2, MUTED, false);

        // There is no Elo per kit. The fights of a kit are already next to its tier
        Component stats = kit == null
                ? Component.translatable("screen.pvp_analysis.dossier.stats", num(view.skill()), num(view.elo()),
                num(view.peakElo()), view.validFights(), view.wins(), view.losses(), view.draws())
                : Component.translatable("screen.pvp_analysis.dossier.stats_kit", num(view.skill()), view.wins(),
                view.losses(), view.draws(), num(view.elo()), num(view.peakElo()));
        g.drawString(font, fit(stats, right - x), x, y + 16, TEXT, false);

        Component progress = view.nextTier() == null
                ? Component.translatable("screen.pvp_analysis.dossier.max_tier")
                : Component.translatable("screen.pvp_analysis.dossier.progress", view.nextTier(),
                pct(view.tierProgress()), num(view.pointsToNextTier()));
        g.drawString(font, fit(progress, right - x), x, y + 26, GREEN, false);

        int chipX = x;
        int chipY = y + 37;
        for (Msg tag : view.styleTags()) {
            Component name = Chat.of(tag);
            int w = font.width(name) + 6;
            if (chipX + w > right) break;
            g.fill(chipX, chipY, chipX + w, chipY + 11, 0xFF263040);
            g.drawString(font, name, chipX + 3, chipY + 2, AQUA, false);
            chipX += w + 4;
        }
    }

    /** The text, cut with "..." when it is wider than the space it has. */
    private FormattedCharSequence fit(Component text, int width) {
        if (font.width(text) <= width) return text.getVisualOrderText();
        int room = width - font.width(ELLIPSIS);
        if (room <= 0) return FormattedCharSequence.EMPTY;
        return Component.literal(font.plainSubstrByWidth(text.getString(), room).stripTrailing() + ELLIPSIS)
                .getVisualOrderText();
    }

    /** LT6 → HT1 with the reached tiers filled, the current one highlighted and a bar up to the player's place on it. */
    private void renderLadder(GuiGraphics g) {
        int x = left + PAD;
        int y = headerTop + LADDER_TOP;
        int total = panelWidth - PAD * 2;
        int gap = 2;
        PvpTier current = PvpTier.byName(view.provisionalTier() != null ? view.provisionalTier() : view.tier());
        // -1, so nothing is highlighted, for UNRANKED and for a tier this version does not know
        int currentIndex = current == null ? -1 : Arrays.asList(LADDER).indexOf(current);
        int[] widths = Arrays.stream(LADDER).mapToInt(t -> font.width(t.name())).toArray();
        boolean[] labelled = DossierGeometry.ladderLabels(LADDER, widths, currentIndex, total, gap);
        for (int i = 0; i < LADDER.length; i++) {
            int from = x + DossierGeometry.segmentStart(i, LADDER.length, total, gap);
            int to = x + DossierGeometry.segmentEnd(i, LADDER.length, total, gap);
            int color = i < currentIndex ? 0xFF3A7D44 : i == currentIndex
                    ? (view.provisionalTier() != null ? 0xFF8A8FB8 : tierColor(view.tier())) : TRACK;
            g.fill(from, y, to, y + 6, color);
            if (i == currentIndex) g.renderOutline(from - 1, y - 1, to - from + 2, 8, 0xFFFFFFFF);
            if (labelled[i]) {
                int labelColor = i == currentIndex ? TEXT : MUTED;
                int center = x + DossierGeometry.labelCenter(i, LADDER.length, total, gap);
                g.drawString(font, LADDER[i].name(), center - widths[i] / 2, y + 9, labelColor, false);
            }
        }
        int barY = y + 21;
        g.fill(x, barY, x + total, barY + 3, TRACK);
        g.fill(x, barY, x + DossierGeometry.progressWidth(currentIndex, view.tierProgress(), LADDER.length,
                total, gap), barY + 3, GREEN);
    }

    private interface Content {
        /** Draws from y and returns the height used. */
        int draw(int y, int width);
    }

    /** A card with a title and clipped, scrollable content; returns the content height. */
    private int renderColumn(GuiGraphics g, int x, int width, int scroll, Component title, Content content) {
        g.fill(x, columnsTop, x + width, columnsBottom, CARD);
        g.renderOutline(x, columnsTop, width, columnsBottom - columnsTop, BORDER);
        g.drawString(font, title, x + 5, columnsTop + 5, GOLD, false);
        int bodyTop = columnsTop + COLUMN_TITLE_HEIGHT;
        int visible = DossierGeometry.visibleHeight(bodyTop, columnsBottom);
        g.enableScissor(x + 1, bodyTop, x + width - 1, bodyTop + visible);
        int height = content.draw(bodyTop - scroll, width - 10);
        g.disableScissor();
        if (height > visible) {
            int thumb = Math.max(10, visible * visible / height);
            int thumbY = bodyTop + (visible - thumb) * scroll / Math.max(1, height - visible);
            g.fill(x + width - 3, thumbY, x + width - 1, thumbY + thumb, MUTED);
        }
        return height;
    }

    private int renderMetrics(GuiGraphics g, int x, int y, int width, int mouseX, int mouseY,
                              List<Component> tooltip) {
        int startY = y;
        x += 5;
        for (DossierView.Metric m : view.metrics()) {
            Component label = Chat.of(m.label());
            Component value = m.measured() ? Chat.of(m.value())
                    : Component.translatable("screen.pvp_analysis.dossier.na");
            int labelWidth = width - font.width(value) - 4;
            g.drawString(font, fit(label, labelWidth), x, y, m.measured() ? TEXT : MUTED, false);
            int valueColor = !m.measured() ? MUTED : m.score() == null ? TEXT
                    : m.score() >= view.targetScore() ? GREEN : RED;
            g.drawString(font, value, x + width - font.width(value), y, valueColor, false);
            if (m.score() != null) {
                int barY = y + 9;
                g.fill(x, barY, x + width, barY + 2, TRACK);
                g.fill(x, barY, x + (int) (width * Math.min(1, m.score())), barY + 2, valueColor);
                int target = x + (int) (width * view.targetScore());
                g.fill(target, barY - 1, target + 1, barY + 3, 0xFFFFFFFF);
            }
            boolean hovered = mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + ROW
                    && mouseY >= columnsTop + COLUMN_TITLE_HEIGHT && mouseY < columnsBottom - DossierGeometry.BOTTOM_PADDING;
            if (hovered && (!m.details().isEmpty() || font.width(label) > labelWidth)) {
                tooltip.add(label);
                for (Msg detail : m.details()) tooltip.add(Chat.of(detail));
            }
            y += ROW;
        }
        return y - startY;
    }

    private int renderInsights(GuiGraphics g, int x, int y, int width) {
        int startY = y;
        x += 5;
        Component none = Component.literal("—");
        y = section(g, x, y, width, Component.translatable("screen.pvp_analysis.dossier.strengths"), GREEN);
        if (view.strengths().isEmpty()) y = wrapped(g, x, y, width, none, MUTED);
        for (DossierView.Insight i : view.strengths()) {
            y = wrapped(g, x, y, width, Component.translatable("screen.pvp_analysis.dossier.strength",
                    Chat.of(i.label()), Chat.of(i.value()), Chat.of(i.gap())), TEXT);
        }
        y = section(g, x, y + 4, width, Component.translatable("screen.pvp_analysis.dossier.weaknesses",
                view.targetTier()), RED);
        if (view.weaknesses().isEmpty()) y = wrapped(g, x, y, width, none, MUTED);
        for (DossierView.Insight i : view.weaknesses()) {
            y = wrapped(g, x, y, width, Component.translatable("screen.pvp_analysis.dossier.weakness",
                    Chat.of(i.label()), Chat.of(i.value()), Chat.of(i.target()), Chat.of(i.gap())), TEXT);
        }
        y = section(g, x, y + 4, width, Component.translatable("screen.pvp_analysis.dossier.recommendations"), AQUA);
        if (view.recommendations().isEmpty()) y = wrapped(g, x, y, width, none, MUTED);
        for (Msg tip : view.recommendations()) {
            // Further lines of a tip start under its text, not under the marker
            g.drawString(font, TIP_MARKER, x, y, MUTED, false);
            int indent = font.width(TIP_MARKER);
            y = wrapped(g, x + indent, y, width - indent, Chat.of(tip), MUTED) + 2;
        }
        return y - startY;
    }

    /** A section title; long translations wrap instead of running past the column. */
    private int section(GuiGraphics g, int x, int y, int width, Component title, int color) {
        return wrapped(g, x, y, width, title, color) + 1;
    }

    private int wrapped(GuiGraphics g, int x, int y, int width, Component text, int color) {
        for (FormattedCharSequence line : font.split(text, width)) {
            g.drawString(font, line, x, y, color, false);
            y += 10;
        }
        return y;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int columnWidth = (panelWidth - PAD * 3) / 2;
        int step = (int) (-scrollY * ROW);
        if (mouseY >= columnsTop && mouseY < columnsBottom) {
            if (mouseX >= left + PAD && mouseX < left + PAD + columnWidth) {
                leftScroll += step;
                clampScroll();
                return true;
            }
            if (mouseX >= left + PAD * 2 + columnWidth && mouseX < left + panelWidth - PAD) {
                rightScroll += step;
                clampScroll();
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    /** Keeps both columns inside their content, also after the window was resized. */
    private void clampScroll() {
        int visible = DossierGeometry.visibleHeight(columnsTop + COLUMN_TITLE_HEIGHT, columnsBottom);
        leftScroll = DossierGeometry.clampScroll(leftScroll, leftContent, visible);
        rightScroll = DossierGeometry.clampScroll(rightScroll, rightContent, visible);
    }

    /** The colour of the tier, opaque; the grey of UNRANKED for a tier this version does not know. */
    private static int tierColor(String tier) {
        PvpTier known = PvpTier.byName(tier);
        return 0xFF000000 | (known == null ? PvpTier.UNRANKED : known).color();
    }

    private static String num(Double v) {
        if (v == null) return "—";
        return String.format(Locale.ROOT, v == Math.rint(v) ? "%.0f" : "%.1f", v);
    }

    private static String pct(double v) {
        return Math.round(v * 100) + "%";
    }
}
