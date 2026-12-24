package dev.pvpanalysis.client;

import dev.pvpanalysis.core.rating.PvpTier;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DossierGeometryTest {
    private static final PvpTier[] LADDER = PvpTier.ranked();
    private static final int COUNT = LADDER.length;

    @Test
    void ladderSegmentsFillTheWholeWidth() {
        assertEquals(18, COUNT);
        for (int total = 100; total <= 460; total++) {
            assertEquals(0, DossierGeometry.segmentStart(0, COUNT, total, 2));
            assertEquals(total, DossierGeometry.segmentEnd(COUNT - 1, COUNT, total, 2), "right edge at " + total);
            int min = Integer.MAX_VALUE;
            int max = 0;
            for (int i = 0; i < COUNT; i++) {
                int width = DossierGeometry.segmentEnd(i, COUNT, total, 2)
                        - DossierGeometry.segmentStart(i, COUNT, total, 2);
                min = Math.min(min, width);
                max = Math.max(max, width);
                if (i > 0) {
                    assertEquals(2, DossierGeometry.segmentStart(i, COUNT, total, 2)
                            - DossierGeometry.segmentEnd(i - 1, COUNT, total, 2), "gap");
                }
            }
            assertTrue(max - min <= 1, "even segments at " + total);
        }
    }

    @Test
    void progressBarEndsInsideTheCurrentTier() {
        for (int total = 100; total <= 460; total++) {
            for (int i = 0; i < COUNT; i++) {
                int from = DossierGeometry.segmentStart(i, COUNT, total, 2);
                int to = DossierGeometry.segmentEnd(i, COUNT, total, 2);
                assertEquals(from, DossierGeometry.progressWidth(i, 0, COUNT, total, 2));
                assertEquals(to, DossierGeometry.progressWidth(i, 1, COUNT, total, 2));
                int half = DossierGeometry.progressWidth(i, 0.5, COUNT, total, 2);
                assertTrue(half > from && half < to, "half of tier " + i + " at " + total);
            }
        }
        assertEquals(444, DossierGeometry.progressWidth(COUNT - 1, 1, COUNT, 444, 2), "HT1 fills the bar");
        assertEquals(0, DossierGeometry.progressWidth(-1, 0.5, COUNT, 444, 2), "unknown tier");
    }

    @Test
    void promotionNeverShrinksTheProgressBar() {
        // LT2 88% -> MT2 7%
        int lt2 = PvpTier.LT2.ordinal() - 1;
        assertTrue(DossierGeometry.progressWidth(lt2 + 1, 0.07, COUNT, 444, 2)
                > DossierGeometry.progressWidth(lt2, 0.88, COUNT, 444, 2));
        int previous = 0;
        for (int step = 0; step < COUNT * 100; step++) {
            int width = DossierGeometry.progressWidth(step / 100, step % 100 / 100.0, COUNT, 444, 2);
            assertTrue(width >= previous, "step " + step);
            previous = width;
        }
    }

    /** The default font draws every tier name 18 pixels wide. */
    private static final int LABEL = 18;

    private static List<String> labels(int current, int total) {
        int[] widths = new int[COUNT];
        Arrays.fill(widths, LABEL);
        boolean[] shown = DossierGeometry.ladderLabels(LADDER, widths, current, total, 2);
        assertEquals(COUNT, shown.length);
        List<String> names = new ArrayList<>();
        int previous = -1;
        for (int i = 0; i < COUNT; i++) {
            if (!shown[i]) continue;
            names.add(LADDER[i].name());
            if (previous >= 0) {
                assertFalse(DossierGeometry.labelsOverlap(
                                DossierGeometry.labelCenter(previous, COUNT, total, 2), LABEL,
                                DossierGeometry.labelCenter(i, COUNT, total, 2), LABEL),
                        LADDER[previous] + " runs into " + LADDER[i] + " at " + total);
            }
            previous = i;
        }
        return names;
    }

    private static int index(PvpTier t) {
        return t.ordinal() - 1;
    }

    @Test
    void wideLadderLabelsEveryTier() {
        List<String> all = Arrays.stream(LADDER).map(Enum::name).toList();
        for (int total : new int[]{394, 444}) {
            for (int current = -1; current < COUNT; current++) assertEquals(all, labels(current, total), "" + total);
        }
    }

    @Test
    void narrowLadderLabelsTheLowTiersTheTopAndTheCurrentOne() {
        List<String> anchors = List.of("LT6", "LT5", "LT4", "LT3", "LT2", "LT1", "HT1");
        for (int total : new int[]{288, 393}) {
            assertEquals(anchors, labels(-1, total), "no current tier at " + total);
            for (int current = 0; current < COUNT; current++) {
                List<String> shown = labels(current, total); // also checks that nothing overlaps
                assertTrue(shown.contains(LADDER[current].name()), "the current tier is always labelled");
                List<String> others = new ArrayList<>(shown);
                others.remove(LADDER[current].name());
                assertTrue(anchors.containsAll(others), others.toString());
            }
        }
        // A neighbour's label gives way to the current one, a farther one stays
        assertEquals(List.of("MT6", "LT5", "LT4", "LT3", "LT2", "LT1", "HT1"), labels(index(PvpTier.MT6), 288));
        // MT1 sits between LT1 and HT1, so both give way
        assertEquals(List.of("LT6", "LT5", "LT4", "LT3", "LT2", "MT1"), labels(index(PvpTier.MT1), 288));
        assertEquals(List.of("LT6", "HT6", "LT4", "LT3", "LT2", "LT1", "HT1"), labels(index(PvpTier.HT6), 288));
    }

    @Test
    void labelsOverlapWhenTheirTextWouldTouch() {
        assertTrue(DossierGeometry.labelsOverlap(10, 18, 25, 18));
        assertFalse(DossierGeometry.labelsOverlap(10, 18, 40, 18));
        assertTrue(DossierGeometry.labelsOverlap(40, 18, 22, 18), "order does not matter");
    }

    @Test
    void lastLineKeepsClearOfTheBottomBorder() {
        int visible = DossierGeometry.visibleHeight(100, 200);
        int content = 150;
        int scroll = DossierGeometry.clampScroll(999, content, visible);
        assertEquals(200 - DossierGeometry.BOTTOM_PADDING, 100 - scroll + content, "end of the text, fully scrolled");
        assertTrue(DossierGeometry.BOTTOM_PADDING >= 5);
        assertEquals(0, DossierGeometry.visibleHeight(100, 90), "a window too low for any text");
    }

    @Test
    void scrollStaysInsideTheContent() {
        assertEquals(50, DossierGeometry.clampScroll(80, 150, 100), "content got shorter or the window taller");
        assertEquals(0, DossierGeometry.clampScroll(80, 90, 100));
        assertEquals(0, DossierGeometry.clampScroll(-5, 150, 100));
        assertEquals(30, DossierGeometry.clampScroll(30, 150, 100));
    }

    /** Overall and six kits: about as wide as in English, as in Ukrainian, and far too long. */
    private static final int[] SHORT = {39, 36, 27, 30, 18, 66, 32};
    private static final int[] MEDIUM = {47, 49, 40, 26, 18, 72, 22};
    private static final int[] LONG = {90, 120, 80, 110, 70, 160, 95};

    private static void assertInside(List<DossierGeometry.Span> spans, int total) {
        int previousEnd = 0;
        for (DossierGeometry.Span s : spans) {
            assertTrue(s.x() >= previousEnd, "overlap in " + spans + " at " + total);
            assertTrue(s.width() > 0, spans + " at " + total);
            previousEnd = s.end();
        }
        assertTrue(previousEnd <= total, spans + " leaves the panel at " + total);
    }

    @Test
    void kitTabsNeverOverlapOrLeaveThePanel() {
        for (int[] labels : new int[][]{SHORT, MEDIUM, LONG}) {
            for (int count = 2; count <= labels.length; count++) {
                int[] widths = Arrays.copyOf(labels, count);
                for (int total = 288; total <= 444; total++) {
                    List<DossierGeometry.Span> tabs = DossierGeometry.tabs(widths, total);
                    assertInside(tabs, total);
                    if (!tabs.isEmpty()) {
                        assertEquals(count, tabs.size(), "all of them or none");
                        assertEquals(0, tabs.get(0).x());
                        for (int i = 0; i < count; i++) {
                            assertTrue(tabs.get(i).width() >= widths[i] + 4, "room around the label");
                        }
                    }
                    DossierGeometry.Pager pager = DossierGeometry.pager(widths, total);
                    assertInside(List.of(pager.previous(), pager.label(), pager.next()), total);
                    assertTrue(pager.label().width() >= 200 || pager.label().width() >= Arrays.stream(widths).max()
                            .orElseThrow(), "room for the label");
                }
            }
        }
    }

    @Test
    void pagerIsUsedExactlyWhenTheTabsDoNotFit() {
        assertTrue(DossierGeometry.tabs(SHORT, 288).isEmpty());
        assertFalse(DossierGeometry.tabs(SHORT, 395).isEmpty());
        assertFalse(DossierGeometry.tabs(SHORT, 444).isEmpty());
        assertTrue(DossierGeometry.tabs(LONG, 444).isEmpty());
        assertFalse(DossierGeometry.tabs(new int[]{39, 36}, 288).isEmpty(), "two tabs fit in a small window");
        int needed = DossierGeometry.tabs(SHORT, 444).get(6).end();
        assertFalse(DossierGeometry.tabs(SHORT, needed).isEmpty());
        assertTrue(DossierGeometry.tabs(SHORT, needed - 1).isEmpty());
    }

    @Test
    void unplayedKitsGetATabOnlyWhenAllSevenFit() {
        boolean[] played = {true, false, true, false, false, true, false};
        int needed = DossierGeometry.tabs(SHORT, 444).get(6).end();
        DossierGeometry.Strip all = DossierGeometry.strip(SHORT, played, needed);
        assertEquals(List.of(0, 1, 2, 3, 4, 5, 6), all.tabs());
        assertEquals(DossierGeometry.tabs(SHORT, needed), all.spans());

        DossierGeometry.Strip some = DossierGeometry.strip(SHORT, played, needed - 1);
        assertEquals(List.of(0, 2, 5), some.tabs(), "only the played ones");
        assertEquals(DossierGeometry.tabs(new int[]{39, 27, 66}, needed - 1), some.spans());
        assertInside(some.spans(), needed - 1);

        // The played ones do not fit either: the pager
        DossierGeometry.Strip none = DossierGeometry.strip(LONG, played, 288);
        assertTrue(none.tabs().isEmpty() && none.spans().isEmpty());
    }

    @Test
    void pagerWrapsAround() {
        assertEquals(1, DossierGeometry.wrap(0 + 1, 7));
        assertEquals(0, DossierGeometry.wrap(6 + 1, 7));
        assertEquals(6, DossierGeometry.wrap(0 - 1, 7));
    }

    @Test
    void tabStripMakesThePanelTallerByItsOwnHeight() {
        assertEquals(300, DossierGeometry.panelHeight(600, false));
        assertEquals(316, DossierGeometry.panelHeight(600, true));
        assertEquals(224, DossierGeometry.panelHeight(240, false));
        assertEquals(224, DossierGeometry.panelHeight(240, true), "never past the window");
        assertEquals(0, DossierGeometry.stripHeight(false), "without kits nothing moves");
        assertEquals(16, DossierGeometry.stripHeight(true));
    }

    @Test
    void badgeTextIsReadableOnEveryTierColour() {
        assertEquals(0xFF000000, PvpDossierScreen.BADGE_TEXT); // a constant: the screen itself is not loaded
        for (PvpTier tier : PvpTier.values()) {
            double contrast = (luminance(tier.color()) + 0.05) / (luminance(PvpDossierScreen.BADGE_TEXT) + 0.05);
            assertTrue(contrast >= 4.5, tier + ": " + contrast);
        }
    }

    /** Relative luminance as in WCAG 2. */
    private static double luminance(int rgb) {
        double[] weights = {0.2126, 0.7152, 0.0722};
        double sum = 0;
        for (int i = 0; i < 3; i++) {
            double v = (rgb >> 16 - 8 * i & 0xFF) / 255.0;
            sum += weights[i] * (v <= 0.04045 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4));
        }
        return sum;
    }
}
