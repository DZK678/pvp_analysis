package dev.pvpanalysis.client;

import dev.pvpanalysis.core.rating.PvpTier;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

/** The arithmetic of {@link PvpDossierScreen}, without any client state. */
final class DossierGeometry {
    private DossierGeometry() {
    }

    /** Left edge of ladder segment i; leftover pixels are spread so that the last segment ends exactly at total. */
    static int segmentStart(int i, int count, int total, int gap) {
        return i * (total + gap) / count;
    }

    /** Right edge (exclusive) of ladder segment i. */
    static int segmentEnd(int i, int count, int total, int gap) {
        return segmentStart(i + 1, count, total, gap) - gap;
    }

    /**
     * Width of the progress bar under the ladder: everything up to the current tier plus the reached part of its
     * segment, so the bar never shrinks on a promotion. Nothing for an unknown tier (-1).
     */
    static int progressWidth(int current, double tierProgress, int count, int total, int gap) {
        if (current < 0) return 0;
        int from = segmentStart(current, count, total, gap);
        int to = segmentEnd(current, count, total, gap);
        return from + (int) ((to - from) * Math.clamp(tierProgress, 0.0, 1.0));
    }

    static int labelCenter(int i, int count, int total, int gap) {
        return (segmentStart(i, count, total, gap) + segmentEnd(i, count, total, gap)) / 2;
    }

    /**
     * Which tier names are written under the ladder. All of them when every segment has room for the widest one; on a
     * narrower ladder the current tier, every LT tier and HT1, except those that would run into the current one.
     *
     * @param current index of the highlighted segment, or -1
     */
    static boolean[] ladderLabels(PvpTier[] ladder, int[] labelWidths, int current, int total, int gap) {
        int count = ladder.length;
        boolean all = (total - gap * (count - 1)) / count >= Arrays.stream(labelWidths).max().orElse(0) + 2;
        boolean[] shown = new boolean[count];
        for (int i = 0; i < count; i++) {
            boolean anchor = ladder[i].name().startsWith("LT") || ladder[i] == PvpTier.HT1;
            shown[i] = all || i == current || anchor && (current < 0 || !labelsOverlap(
                    labelCenter(i, count, total, gap), labelWidths[i],
                    labelCenter(current, count, total, gap), labelWidths[current]));
        }
        return shown;
    }

    /** True when two centered labels would touch or leave less than 2 pixels between them. */
    static boolean labelsOverlap(int centerA, int widthA, int centerB, int widthB) {
        return Math.abs(centerA - centerB) < (widthA + widthB) / 2 + 2;
    }

    /** Height of the kit tabs above the header. */
    static final int STRIP_HEIGHT = 16;
    private static final int TAB_PADDING = 4;
    private static final int TAB_GAP = 2;
    private static final int ARROW_WIDTH = 16;
    private static final int MAX_PANEL_HEIGHT = 300;

    /** Horizontal place of a widget, measured from the left end of the tab strip. */
    record Span(int x, int width) {
        /** Exclusive. */
        int end() {
            return x + width;
        }
    }

    /** The narrow tab strip: an arrow, the shown tab, an arrow. */
    record Pager(Span previous, Span label, Span next) {
    }

    /** By how much the tab strip moves the rest of the panel down; without kits there is no strip. */
    static int stripHeight(boolean hasKits) {
        return hasKits ? STRIP_HEIGHT : 0;
    }

    static int panelHeight(int windowHeight, boolean hasKits) {
        return Math.min(windowHeight - 16, MAX_PANEL_HEIGHT + stripHeight(hasKits));
    }

    /** One tab per label, side by side; empty when they do not fit, and the {@link #pager} is shown instead. */
    static List<Span> tabs(int[] labelWidths, int total) {
        List<Span> tabs = new ArrayList<>();
        int x = 0;
        for (int width : labelWidths) {
            Span tab = new Span(x, width + TAB_PADDING * 2);
            if (tab.end() > total) return List.of();
            tabs.add(tab);
            x = tab.end() + TAB_GAP;
        }
        return tabs;
    }

    /**
     * The tabs that get a button.
     *
     * @param tabs  their indices in the full list of tabs
     * @param spans their places, one per tab; both empty when the {@link #pager} is shown instead
     */
    record Strip(List<Integer> tabs, List<Span> spans) {
    }

    /**
     * Every tab, the kits without fights too, when they all fit side by side; else only the played ones, and none of
     * them when those do not fit either.
     *
     * @param labelWidths of every tab
     * @param played      which of them have fights
     */
    static Strip strip(int[] labelWidths, boolean[] played, int total) {
        List<Span> spans = tabs(labelWidths, total);
        if (!spans.isEmpty()) return new Strip(IntStream.range(0, labelWidths.length).boxed().toList(), spans);
        List<Integer> shown = IntStream.range(0, labelWidths.length).filter(i -> played[i]).boxed().toList();
        spans = tabs(shown.stream().mapToInt(i -> labelWidths[i]).toArray(), total);
        return new Strip(spans.isEmpty() ? List.of() : shown, spans);
    }

    /**
     * Centred, with room for the widest label, so the arrows stay under the cursor while paging. A label that is
     * wider than the strip has to be cut.
     */
    static Pager pager(int[] labelWidths, int total) {
        int arrows = 2 * (ARROW_WIDTH + TAB_GAP);
        int label = Math.min(Arrays.stream(labelWidths).max().orElse(0) + TAB_PADDING * 2, total - arrows);
        Span previous = new Span((total - arrows - label) / 2, ARROW_WIDTH);
        Span middle = new Span(previous.end() + TAB_GAP, label);
        return new Pager(previous, middle, new Span(middle.end() + TAB_GAP, ARROW_WIDTH));
    }

    /** The index after stepping past either end of the tabs. */
    static int wrap(int index, int count) {
        return Math.floorMod(index, count);
    }

    /** Free space between the text of a column and its bottom border. */
    static final int BOTTOM_PADDING = 6;

    /** Height of the scrolled text in a column whose body starts at top and whose border is at bottom. */
    static int visibleHeight(int top, int bottom) {
        return Math.max(0, bottom - BOTTOM_PADDING - top);
    }

    static int clampScroll(int scroll, int content, int visible) {
        return Math.max(0, Math.min(scroll, Math.max(0, content - visible)));
    }
}
