package dev.pvpanalysis.client;

import dev.pvpanalysis.core.review.DossierView;
import dev.pvpanalysis.core.text.Msg;
import dev.pvpanalysis.mc.Chat;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The dossier on a modded client: header with tier, Skill and Elo, the tier ladder with progress, core metrics on the
 * left and the review on the right. Sizes follow the GUI scale; both columns scroll when they do not fit.
 */
public final class PvpDossierScreen extends Screen {
    private static final String[] TIERS =
            {"LT6", "HT6", "LT5", "HT5", "LT4", "HT4", "LT3", "HT3", "LT2", "HT2", "LT1", "HT1"};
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
    private static final int PAD = 8;
    private static final int ROW = 13;

    private final DossierView view;
    private int left;
    private int top;
    private int panelWidth;
    private int panelHeight;
    private int columnsTop;
    private int columnsBottom;
    private int leftScroll;
    private int rightScroll;
    private int leftContent;
    private int rightContent;

    public PvpDossierScreen(DossierView view) {
        super(Component.translatable("screen.pvp_analysis.dossier.title", view.name()));
        this.view = view;
    }

    @Override
    protected void init() {
        panelWidth = Math.min(width - 16, 460);
        panelHeight = Math.min(height - 16, 300);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        columnsTop = top + 84;
        columnsBottom = top + panelHeight - 30;
        addRenderableWidget(Button.builder(Component.translatable("screen.pvp_analysis.dossier.close"),
                b -> onClose()).bounds(width / 2 - 50, top + panelHeight - 25, 100, 20).build());
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        g.fill(left, top, left + panelWidth, top + panelHeight, BG);
        g.fill(left, top, left + panelWidth, top + 46, HEADER_BG);
        g.renderOutline(left, top, panelWidth, panelHeight, BORDER);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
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
        if (!tooltip.isEmpty()) g.renderComponentTooltip(font, tooltip, mouseX, mouseY);
    }

    private void renderHeader(GuiGraphics g) {
        int x = left + PAD;
        int y = top + PAD;
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(1.5f, 1.5f, 1);
        g.drawString(font, view.name(), 0, 0, GOLD, true);
        g.pose().popPose();
        int badgeX = x + (int) (font.width(view.name()) * 1.5f) + 8;
        String tier = view.tier();
        int badgeWidth = font.width(tier) + 8;
        g.fill(badgeX, y - 1, badgeX + badgeWidth, y + 12, tierColor(tier));
        g.drawString(font, tier, badgeX + 4, y + 2, 0xFF101016, false);
        if (view.provisionalTier() != null) {
            g.drawString(font, Component.translatable("screen.pvp_analysis.dossier.provisional",
                    view.provisionalTier(), view.fightsToRank()), badgeX + badgeWidth + 6, y + 2, MUTED, false);
        }

        Component stats = Component.translatable("screen.pvp_analysis.dossier.stats", num(view.skill()),
                num(view.elo()), num(view.peakElo()), view.validFights(), view.wins(), view.losses(), view.draws());
        g.drawString(font, stats, x, y + 18, TEXT, false);

        Component progress = view.nextTier() == null
                ? Component.translatable("screen.pvp_analysis.dossier.max_tier")
                : Component.translatable("screen.pvp_analysis.dossier.progress", view.nextTier(),
                pct(view.tierProgress()), num(view.pointsToNextTier()));
        g.drawString(font, progress, left + panelWidth - PAD - font.width(progress), y + 2, GREEN, false);

        int chipX = x;
        int chipY = y + 29;
        for (String tag : view.styleTags()) {
            int w = font.width(tag) + 6;
            if (chipX + w > left + panelWidth - PAD) break;
            g.fill(chipX, chipY, chipX + w, chipY + 11, 0xFF263040);
            g.drawString(font, tag, chipX + 3, chipY + 2, AQUA, false);
            chipX += w + 4;
        }
    }

    /** LT6 → HT1 with the reached tiers filled, the current one highlighted and a bar of progress to the next. */
    private void renderLadder(GuiGraphics g) {
        int x = left + PAD;
        int y = top + 52;
        int total = panelWidth - PAD * 2;
        int gap = 2;
        int segment = (total - gap * (TIERS.length - 1)) / TIERS.length;
        String current = view.provisionalTier() != null ? view.provisionalTier() : view.tier();
        int currentIndex = indexOf(current);
        boolean labels = segment >= font.width("HT6") + 2;
        for (int i = 0; i < TIERS.length; i++) {
            int sx = x + i * (segment + gap);
            int color = i < currentIndex ? 0xFF3A7D44 : i == currentIndex
                    ? (view.provisionalTier() != null ? 0xFF8A8FB8 : GOLD) : TRACK;
            g.fill(sx, y, sx + segment, y + 6, color);
            if (i == currentIndex) g.renderOutline(sx - 1, y - 1, segment + 2, 8, 0xFFFFFFFF);
            if (labels || i == currentIndex || i == 0 || i == TIERS.length - 1) {
                int labelColor = i == currentIndex ? TEXT : MUTED;
                g.drawString(font, TIERS[i], sx + (segment - font.width(TIERS[i])) / 2, y + 9, labelColor, false);
            }
        }
        int barY = y + 21;
        g.fill(x, barY, x + total, barY + 3, TRACK);
        g.fill(x, barY, x + (int) (total * view.tierProgress()), barY + 3, GREEN);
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
        int bodyTop = columnsTop + 17;
        g.enableScissor(x + 1, bodyTop, x + width - 1, columnsBottom - 1);
        int height = content.draw(bodyTop - scroll, width - 10);
        g.disableScissor();
        int visible = columnsBottom - bodyTop;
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
            g.drawString(font, label, x, y, m.measured() ? TEXT : MUTED, false);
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
                    && mouseY >= columnsTop + 17 && mouseY < columnsBottom;
            if (hovered && m.detail() != null) {
                tooltip.add(label);
                for (String part : m.detail().split(", ")) tooltip.add(Component.literal(part));
            }
            y += ROW;
        }
        return y - startY;
    }

    private int renderInsights(GuiGraphics g, int x, int y, int width) {
        int startY = y;
        x += 5;
        Component none = Component.literal("—");
        y = section(g, x, y, Component.translatable("screen.pvp_analysis.dossier.strengths"), GREEN);
        if (view.strengths().isEmpty()) y = wrapped(g, x, y, width, none, MUTED);
        for (DossierView.Insight i : view.strengths()) {
            y = wrapped(g, x, y, width, Component.translatable("screen.pvp_analysis.dossier.strength",
                    Chat.of(i.label()), Chat.of(i.value()), Chat.of(i.gap())), TEXT);
        }
        y = section(g, x, y + 4, Component.translatable("screen.pvp_analysis.dossier.weaknesses",
                view.targetTier()), RED);
        if (view.weaknesses().isEmpty()) y = wrapped(g, x, y, width, none, MUTED);
        for (DossierView.Insight i : view.weaknesses()) {
            y = wrapped(g, x, y, width, Component.translatable("screen.pvp_analysis.dossier.weakness",
                    Chat.of(i.label()), Chat.of(i.value()), Chat.of(i.target()), Chat.of(i.gap())), TEXT);
        }
        y = section(g, x, y + 4, Component.translatable("screen.pvp_analysis.dossier.recommendations"), AQUA);
        if (view.recommendations().isEmpty()) y = wrapped(g, x, y, width, none, MUTED);
        for (Msg tip : view.recommendations()) {
            y = wrapped(g, x, y, width, Component.literal("» ").append(Chat.of(tip)), MUTED) + 2;
        }
        return y - startY;
    }

    private int section(GuiGraphics g, int x, int y, Component title, int color) {
        g.drawString(font, title, x, y, color, false);
        return y + 11;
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
        int visible = columnsBottom - columnsTop - 17;
        int step = (int) (-scrollY * ROW);
        if (mouseY >= columnsTop && mouseY < columnsBottom) {
            if (mouseX >= left + PAD && mouseX < left + PAD + columnWidth) {
                leftScroll = clampScroll(leftScroll + step, leftContent, visible);
                return true;
            }
            if (mouseX >= left + PAD * 2 + columnWidth && mouseX < left + panelWidth - PAD) {
                rightScroll = clampScroll(rightScroll + step, rightContent, visible);
                return true;
            }
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private static int clampScroll(int scroll, int content, int visible) {
        return Math.max(0, Math.min(scroll, Math.max(0, content - visible)));
    }

    private static int indexOf(String tier) {
        for (int i = 0; i < TIERS.length; i++) if (TIERS[i].equals(tier)) return i;
        return -1;
    }

    /** Grey for UNRANKED, then from silver at LT6 to gold at HT1. */
    private static int tierColor(String tier) {
        int i = indexOf(tier);
        if (i < 0) return 0xFF77798A;
        float t = i / (float) (TIERS.length - 1);
        int r = (int) (0xB0 + (0xFF - 0xB0) * t);
        int gr = (int) (0xB4 + (0xC9 - 0xB4) * t);
        int b = (int) (0xC0 + (0x4A - 0xC0) * t);
        return 0xFF000000 | r << 16 | gr << 8 | b;
    }

    private static String num(Double v) {
        if (v == null) return "—";
        return String.format(Locale.ROOT, v == Math.rint(v) ? "%.0f" : "%.1f", v);
    }

    private static String pct(double v) {
        return Math.round(v * 100) + "%";
    }
}
