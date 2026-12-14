package local.musicwidget;

import android.graphics.Bitmap;

// Liquid Glass, as on the Mac: an opaque black-and-white cover under the cover drawn in white, as opaque
// as it is bright, so its dark parts let the wallpaper through. transparency 0 = the first, 1 = the second.
final class Glass {
    static Bitmap apply(Bitmap cover, double transparency) {
        int w = cover.getWidth(), h = cover.getHeight();
        int[] px = new int[w * h];
        cover.copy(Bitmap.Config.ARGB_8888, false).getPixels(px, 0, w, 0, 0, w, h);
        filter(px, transparency);
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
    }

    static void filter(int[] px, double t) {
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            double l = (0.2126 * ((c >> 16) & 0xFF) + 0.7152 * ((c >> 8) & 0xFF) + 0.0722 * (c & 0xFF)) / 255;
            double gray = 1 - t;          // alpha of the black-and-white layer, gray level l
            double white = 0.8 * t * l;   // alpha of the white layer on top
            double alpha = white + gray * (1 - white);
            double value = alpha == 0 ? 0 : (white + l * gray * (1 - white)) / alpha;
            int a = (int) Math.round(alpha * 255), v = (int) Math.round(value * 255);
            px[i] = a << 24 | v << 16 | v << 8 | v;
        }
    }
}
