package dev.pvpanalysis.client;

import dev.pvpanalysis.core.rating.PvpTier;

import java.util.Arrays;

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
