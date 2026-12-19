package dev.pvpanalysis.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DossierGeometryTest {
    @Test
    void ladderSegmentsFillTheWholeWidth() {
        for (int total = 100; total <= 460; total++) {
            assertEquals(0, DossierGeometry.segmentStart(0, 12, total, 2));
            assertEquals(total, DossierGeometry.segmentEnd(11, 12, total, 2), "right edge at " + total);
            int min = Integer.MAX_VALUE;
            int max = 0;
            for (int i = 0; i < 12; i++) {
                int width = DossierGeometry.segmentEnd(i, 12, total, 2) - DossierGeometry.segmentStart(i, 12, total, 2);
                min = Math.min(min, width);
                max = Math.max(max, width);
                if (i > 0) {
                    assertEquals(2, DossierGeometry.segmentStart(i, 12, total, 2)
                            - DossierGeometry.segmentEnd(i - 1, 12, total, 2), "gap");
                }
            }
            assertTrue(max - min <= 1, "even segments at " + total);
        }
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
}
