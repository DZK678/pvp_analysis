package dev.pvpanalysis.client;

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

    /** True when two centered labels would touch or leave less than 2 pixels between them. */
    static boolean labelsOverlap(int centerA, int widthA, int centerB, int widthB) {
        return Math.abs(centerA - centerB) < (widthA + widthB) / 2 + 2;
    }

    static int clampScroll(int scroll, int content, int visible) {
        return Math.max(0, Math.min(scroll, Math.max(0, content - visible)));
    }
}
