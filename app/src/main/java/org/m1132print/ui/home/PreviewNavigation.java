package org.m1132print;

/** Navigation uses printable sheet indices, including for N-up. */
final class PreviewNavigation {
    private PreviewNavigation() {}

    static int page(String text, int count) {
        try {
            int number = Integer.parseInt(text);
            return number > 0 && number <= count ? number - 1 : -1;
        } catch (NumberFormatException invalid) {
            return -1;
        }
    }

    static int swipe(float dx, float dy, float minimum, int current, int count) {
        if (Math.abs(dx) < minimum || Math.abs(dx) <= Math.abs(dy)) return current;
        int next = current + (dx < 0 ? 1 : -1);
        return next >= 0 && next < count ? next : current;
    }

    // Positions are relative to the centre of the viewport, in pixels.
    static float offset(float old, float ratio, float focus, float pan, float scaledSize, int viewport) {
        float limit = Math.max(0, (scaledSize - viewport) / 2);
        float moved = focus + (old - focus) * ratio + pan;
        return Math.max(-limit, Math.min(moved, limit));
    }

    static int detail(float scale, float fittedWidth, int baseHeight) {
        if (baseHeight < PreviewRenderer.DOCUMENT_SIDE || scale <= 1) return 0;
        return fittedWidth * scale * 297 / 210 > baseHeight ? 3840 : 0;
    }

    static int limit(int requested, boolean lowRam, int heapMiB) {
        if (requested <= PreviewRenderer.DOCUMENT_SIDE) return requested;
        if (lowRam || heapMiB < 256) return 0;
        return Math.min(requested, heapMiB < 384 ? 3456 : 3840);
    }
}
