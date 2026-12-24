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

    private static int[] render(int[] cover, int[] wall, int tint, int side, double transparency) {
        return Glass.print(cover, Glass.bare(wall, tint, side, transparency), tint, side);
    }

    private static int middle(int[] px) {
        return px[SIDE / 2 * SIDE + SIDE / 2];
    }

    private static double light(int c) {
        return (0.2126 * (c >> 16 & 0xFF) + 0.7152 * (c >> 8 & 0xFF) + 0.0722 * (c & 0xFF)) / 255;
    }

    // Read on a screenshot of Apple's Photos widget: gray clouds behind, then the same cover's dark and light parts.
    @Test public void likeApples() {
        int[] wall = plain(WIDE, 0xFF52606E);  // evened out: 0.38 of light
        int[][] seen = {{0x26, 0x76}, {0x40, 0x88}, {0xA6, 0xCE}, {0xD9, 0xEC}};  // the cover's gray, what shows
        for (int[] s : seen) {
            int c = middle(render(plain(SIDE, 0xFF000000 | s[0] * 0x10101), wall, 0, SIDE, 1));
            assertEquals(Integer.toHexString(c), s[1] / 255.0, light(c), 0.03);
        }
    }

    @Test public void theWallpaperShowsThroughTheDarkParts() {
        int c = middle(render(plain(SIDE, 0xFF000000), plain(WIDE, 0xFF0000FF), 0, SIDE, 1));
        assertTrue(Integer.toHexString(c), (c & 0xFF) > 240 && (c >> 16 & 0xFF) < 30);
    }

    @Test public void lessTransparentShowsLessOfTheWallpaper() {
        int[] wall = plain(WIDE, 0xFF000000);  // a white line down the middle
        for (int i = 0; i < wall.length; i++) if (Math.abs(i % WIDE - WIDE / 2) < 4) wall[i] = 0xFFFFFFFF;
        int[] cover = plain(SIDE, 0xFF000000);
        assertTrue(light(middle(render(cover, wall, 0, SIDE, 1))) > 0.6);
        assertTrue(light(middle(render(cover, wall, 0, SIDE, 0))) < 0.25);
    }

    @Test public void withoutTheWallpaperTheRealOneShowsThrough() {
        int[] px = render(plain(SIDE, 0xFF000000), null, 0xFF0000FF, SIDE, 1);
        assertEquals(0.32 * 255, middle(px) >>> 24, 1);
        assertEquals(0, px[0]);  // outside the rounded corner
        assertEquals(255, middle(render(null, null, 0xFF0000FF, SIDE, 0)) >>> 24);
    }

    @Test public void theEdgesBendTheWallpaper() {
        int[] wall = plain(WIDE, 0xFF000000);  // white in the first 10 pixels behind the glass only
        for (int i = 0; i < wall.length; i++) if (i % WIDE < Glass.margin(SIDE) + 10) wall[i] = 0xFFFFFFFF;
        int[] px = render(plain(SIDE, 0xFF000000), wall, 0, SIDE, 1);
        int c = px[SIDE / 2 * SIDE + 6] & 0xFF;
        assertTrue("" + c, c < 100);  // the edge shows what lies further in
    }
}
