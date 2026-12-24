package local.musicwidget;

import java.util.Arrays;

// Liquid Glass on plain ARGB pixels, measured on Apple's own Photos widget in clear mode. The wallpaper stays sharp, evened
// out and more vivid, and folds along the edges. The cover is printed in light, as opaque as it is bright: white, with some
// of the color behind.
final class Glass {
    static final float CORNER = Face.CORNER, MARGIN = 0.1f;  // shares of the side; wall reaches MARGIN past each edge, for the blur

    // The glass alone. wall: the wallpaper behind, (side + 2 margins) wide and high, or null if unknown: the real one then
    // shows through, but cannot fold. tint: the wallpaper's main color.
    // transparency 1: as Apple's. Lower, the wallpaper blurs and darkens behind the cover, down to its color alone.
    static int[] bare(int[] wall, int tint, int side, double transparency) {
        int[] out = new int[side * side];
        double frost = 1 - transparency, dark = 1 - 0.45 * frost;
        double[] p = new double[4], n = new double[3];  // red, green, blue, alpha, 0 to 1; see edge
        if (wall == null) {  // the same evening out as below, by a gray that lets 0.68 of the wallpaper through
            for (int i = 0; i < 3; i++) p[i] = 0.41 * transparency + (tint >> 16 - 8 * i & 255) / 255.0 * dark * frost;
            p[3] = 0.32 + 0.68 * frost;
            Arrays.fill(out, pack(p, 1));
            return out;
        }
        int margin = margin(side), wide = side + 2 * margin;
        int[] clear = blur(blur(wall, wide, side / 200), wide, side / 200);
        int[] frosted = frost == 0 ? clear : blur(blur(wall, wide, side / 10), wide, side / 10);
        double bezel = 0.14 * side;
        p[3] = 1;
        for (int y = 0; y < side; y++) for (int x = 0; x < side; x++) {
            edge(x, y, side, n);
            double near = Math.min(1, Math.max(0, 1 - n[0] / bezel)), bend = 0.3 * side * (1 - Math.sqrt(1 - near * near));
            double sx = x + margin - n[1] * bend, sy = y + margin - n[2] * bend;
            for (int i = 0; i < 3; i++) {
                p[i] = sample(clear, wide, sx, sy, i);
                if (frost > 0) p[i] = p[i] * transparency + sample(frosted, wide, sx, sy, i) * frost;
            }
            double l = luminance(p[0], p[1], p[2]);
            for (int i = 0; i < 3; i++) p[i] = Math.min(1, Math.max(0, 0.13 + 0.68 * l + (p[i] - l) * 1.15)) * dark;
            out[y * side + x] = pack(p, 1);
        }
        return out;
    }

    // The cover, side x side, on the bare glass, and light on the edges. cover: null for none.
    static int[] print(int[] cover, int[] bare, int tint, int side) {
        int[] out = new int[side * side];
        double rim = Math.max(1, side / 300.0);
        double[] p = new double[4], color = new double[4], n = new double[3];
        for (int y = 0; y < side; y++) for (int x = 0; x < side; x++) {
            edge(x, y, side, n);
            double inside = n[0];
            if (inside <= -0.5) continue;
            int at = y * side + x;
            unpack(bare[at], p);
            if (cover != null) {
                unpack(cover[at], color);
                double light = luminance(color[0], color[1], color[2]), a = light + p[3] * (1 - light);
                unpack(p[3] < 1 ? tint : bare[at], color);
                double gray = luminance(color[0], color[1], color[2]), kept = Math.sqrt(1 - light) - (1 - light);
                for (int i = 0; i < 3; i++) p[i] = Math.min(1, Math.max(0, (light + (color[i] - gray) * kept + p[i] * p[3] * (1 - light)) / a));
                p[3] = a;
            }
            // Light runs along the top and the bottom, shade along the sides.
            if (inside < 6 * rim) {
                over(p, 1, Math.exp(-Math.pow((inside - rim * 0.6) / rim, 2)) * (0.12 + 0.33 * n[2] * n[2]));
                over(p, 0, Math.exp(-Math.pow(inside / (rim * 0.6), 2)) * 0.45 * n[1] * n[1]);
            }
            out[at] = pack(p, Math.min(1, inside + 0.5));
        }
        return out;
    }

    // n: the distance from this pixel to the nearest edge of the rounded square, and that edge's direction.
    private static void edge(int x, int y, int side, double[] n) {
        double radius = CORNER * side, half = side / 2.0;
        if (Math.min(Math.min(x, y), side - 1 - Math.max(x, y)) >= radius) {  // well inside: the edge no longer matters
            n[0] = radius;
            return;
        }
        double cx = x + 0.5 - half, cy = y + 0.5 - half;
        double qx = Math.abs(cx) - (half - radius), qy = Math.abs(cy) - (half - radius), far = Math.max(qx, qy), nx = qx, ny = qy;
        n[0] = radius - (qx > 0 && qy > 0 ? Math.hypot(qx, qy) : far);
        if (qx <= 0 || qy <= 0) {  // turns smoothly from one side to the next along the diagonals, or the bend would show a crease
            nx = Math.exp(6 * (qx - far) / radius);
            ny = Math.exp(6 * (qy - far) / radius);
        }
        double l = Math.hypot(nx, ny);
        n[1] = nx / l * Math.signum(cx);
        n[2] = ny / l * Math.signum(cy);
    }

    private static void unpack(int c, double[] p) {
        for (int i = 0; i < 4; i++) p[i] = (c >>> (i == 3 ? 24 : 16 - 8 * i) & 255) / 255.0;
    }

    private static int pack(double[] p, double cover) {
        return (int) Math.round(255 * p[3] * cover) << 24
                | (int) Math.round(255 * p[0]) << 16 | (int) Math.round(255 * p[1]) << 8 | (int) Math.round(255 * p[2]);
    }

    static int margin(int side) {
        return (int) (side * MARGIN);
    }

    private static double luminance(double r, double g, double b) {
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    // Lays a gray over the pixel.
    private static void over(double[] p, double gray, double alpha) {
        double a = alpha + p[3] * (1 - alpha);
        if (a == 0) return;
        for (int i = 0; i < 3; i++) p[i] = (gray * alpha + p[i] * p[3] * (1 - alpha)) / a;
        p[3] = a;
    }

    // One color (0 red, 1 green, 2 blue) between four pixels.
    private static double sample(int[] px, int w, double x, double y, int color) {
        int x0 = Math.min(w - 2, Math.max(0, (int) x)), y0 = Math.min(w - 2, Math.max(0, (int) y)), at = y0 * w + x0, s = 16 - 8 * color;
        double fx = Math.min(1, Math.max(0, x - x0)), fy = Math.min(1, Math.max(0, y - y0));
        return (((px[at] >> s & 255) * (1 - fx) + (px[at + 1] >> s & 255) * fx) * (1 - fy)
                + ((px[at + w] >> s & 255) * (1 - fx) + (px[at + w + 1] >> s & 255) * fx) * fy) / 255;
    }

    // A box blur, across then down (the second pass reads the first one's transposed result).
    private static int[] blur(int[] px, int w, int r) {
        for (int pass = 0; pass < 2; pass++) {
            int[] out = new int[w * w];
            for (int y = 0; y < w; y++) {
                int red = 0, green = 0, blue = 0;
                for (int x = -r - 1; x < w; x++) {
                    int in = px[y * w + Math.min(w - 1, Math.max(0, x + r))], old = px[y * w + Math.max(0, x - r - 1)];
                    red += in >> 16 & 255; green += in >> 8 & 255; blue += in & 255;
                    if (x < 0) {
                        if (x == -r - 1) {  // start with a full window of the first pixel
                            int f = px[y * w], n = 2 * r + 1;
                            red = n * (f >> 16 & 255); green = n * (f >> 8 & 255); blue = n * (f & 255);
                        } else {
                            red -= px[y * w] >> 16 & 255; green -= px[y * w] >> 8 & 255; blue -= px[y * w] & 255;
                        }
                        continue;
                    }
                    red -= old >> 16 & 255; green -= old >> 8 & 255; blue -= old & 255;
                    int n = 2 * r + 1;
                    out[x * w + y] = 0xFF << 24 | red / n << 16 | green / n << 8 | blue / n;
                }
            }
            px = out;
        }
        return px;
    }
}
