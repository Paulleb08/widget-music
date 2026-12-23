package local.musicwidget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class GlassTest {
    private static final int SIDE = 200, WIDE = SIDE + 2 * Glass.margin(SIDE);

    private static int[] plain(int side, int color) {
        int[] px = new int[side * side];
        Arrays.fill(px, color);
        return px;
    }

    private static int middle(int[] px) {
        return px[SIDE / 2 * SIDE + SIDE / 2];
    }

    @Test public void opaqueBlackAndWhiteAtZero() {
        int c = middle(Glass.render(plain(SIDE, 0xFFFF0000), plain(WIDE, 0xFF0000FF), SIDE, 0));
        assertEquals(0xFF, c >>> 24);
        assertEquals(54, c & 0xFF, 1);  // red's luminance, 0.2126
        assertEquals(c >> 16 & 0xFF, c & 0xFF);
    }

    @Test public void darkCoverLetsTheWallpaperThrough() {
        int c = middle(Glass.render(plain(SIDE, 0xFF000000), plain(WIDE, 0xFF0000FF), SIDE, 1));
        assertTrue(Integer.toHexString(c), (c & 0xFF) > 240 && (c >> 16 & 0xFF) < 40);
    }

    @Test public void withoutTheWallpaperTheGlassIsSeeThrough() {
        int[] px = Glass.render(plain(SIDE, 0xFF000000), null, SIDE, 1);
        assertTrue(middle(px) >>> 24 < 40);
        assertEquals(0, px[0]);  // outside the rounded corner
    }

    @Test public void theEdgesBendTheWallpaper() {
        int[] wall = plain(WIDE, 0xFF000000);  // white in the first 10 pixels behind the glass only
        for (int i = 0; i < wall.length; i++) if (i % WIDE < Glass.margin(SIDE) + 10) wall[i] = 0xFFFFFFFF;
        int[] px = Glass.render(plain(SIDE, 0xFF000000), wall, SIDE, 1);
        int c = px[SIDE / 2 * SIDE + 6] & 0xFF;
        assertTrue("" + c, c < 100);  // the edge shows what lies further in
    }
}
