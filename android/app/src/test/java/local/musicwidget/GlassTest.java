package local.musicwidget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class GlassTest {
    private static int[] run(int color, double t) {
        int[] px = {color};
        Glass.filter(px, t);
        return new int[] {px[0] >>> 24, px[0] & 0xFF};  // alpha, gray level
    }

    @Test public void opaqueBlackAndWhiteAtZero() {
        assertEquals(255, run(0xFFFF0000, 0)[0]);        // opaque
        assertEquals(54, run(0xFFFF0000, 0)[1]);         // red's luminance, 0.2126
    }

    @Test public void seeThroughAtFull() {
        assertEquals(0, run(0xFF000000, 1)[0]);          // black lets the wallpaper through
        assertEquals(204, run(0xFFFFFFFF, 1)[0]);        // white: 80 % white
        assertEquals(255, run(0xFFFFFFFF, 1)[1]);
    }

    @Test public void halfwayIsBetween() {
        int alpha = run(0xFF808080, 0.5)[0];
        assertTrue(alpha > 0 && alpha < 255);
    }
}
