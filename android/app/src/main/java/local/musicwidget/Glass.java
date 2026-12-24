package local.musicwidget;

// Liquid Glass on plain ARGB pixels, measured on Apple's own Photos widget in clear mode. The wallpaper stays sharp, evened
// out and more vivid, and folds along the edges. The cover is printed in light, as opaque as it is bright: white, with some
// of the color behind.
final class Glass {
    static final float CORNER = Face.CORNER, MARGIN = 0.1f;  // shares of the side; wall reaches MARGIN past each edge, for the blur

    // cover: side x side, or null for bare glass. wall: the wallpaper behind, (side + 2 margins) wide and high, or null if
    // unknown: the real one then shows through, but cannot fold. tint: the wallpaper's main color.
    // transparency 1: as Apple's. Lower, the wallpaper blurs and darkens behind the cover, down to its color alone.
    static int[] render(int[] cover, int[] wall, int tint, int side, double transparency) {
        int margin = margin(side), wide = side + 2 * margin;
        double frost = 1 - transparency, dark = 1 - 0.45 * frost;
        int[] clear = wall == null ? null : blur(blur(wall, wide, side / 200), wide, side / 200);
        int[] frosted = wall == null || frost == 0 ? clear : blur(blur(wall, wide, side / 10), wide, side / 10);
        int[] out = new int[side * side];
        double radius = CORNER * side, half = side / 2.0, bezel = 0.14 * side, rim = Math.max(1, side / 300.0);
        double[] p = new double[4], color = new double[3];  // red, green, blue, alpha, 0 to 1; how far each is from gray
        for (int i = 0; i < 3; i++) color[i] = (tint >> 16 - 8 * i & 255) / 255.0;
        double gray = luminance(color[0], color[1], color[2]);
        for (int i = 0; i < 3; i++) color[i] -= gray;
        for (int y = 0; y < side; y++) for (int x = 0; x < side; x++) {
            double cx = x + 0.5 - half, cy = y + 0.5 - half;
            double qx = Math.abs(cx) - (half - radius), qy = Math.abs(cy) - (half - radius);
            double inside, nx, ny;  // distance to the edge, and the direction of the nearest edge
            if (qx > 0 && qy > 0) {
                double l = Math.hypot(qx, qy);
                inside = radius - l; nx = qx / l; ny = qy / l;
            } else {
                inside = radius - Math.max(qx, qy);
                // Turns smoothly from one side to the next along the diagonals, or the bend would show a crease.
                double wx = Math.exp(6 * (qx - Math.max(qx, qy)) / radius), wy = Math.exp(6 * (qy - Math.max(qx, qy)) / radius);
                double l = Math.hypot(wx, wy);
                nx = wx / l; ny = wy / l;
            }
            if (inside <= -0.5) continue;
            nx *= Math.signum(cx); ny *= Math.signum(cy);

            if (wall != null) {
                double edge = Math.max(0, 1 - Math.max(0, inside) / bezel);
                double bend = 0.3 * side * (1 - Math.sqrt(1 - edge * edge)), sx = x + margin - nx * bend, sy = y + margin - ny * bend;
                for (int i = 0; i < 3; i++) p[i] = sample(clear, wide, sx, sy, i) * transparency + sample(frosted, wide, sx, sy, i) * frost;
                double l = luminance(p[0], p[1], p[2]), even = 0.13 + 0.68 * l;
                for (int i = 0; i < 3; i++) {
                    color[i] = (p[i] - l) * 1.15;
                    p[i] = Math.min(1, Math.max(0, even + color[i])) * dark;
                }
                p[3] = 1;
            } else {  // the same evening out, by a gray that lets 0.68 of the wallpaper through
                for (int i = 0; i < 3; i++) p[i] = 0.41 * transparency + (tint >> 16 - 8 * i & 255) / 255.0 * dark * frost;
                p[3] = 0.32 + 0.68 * frost;
            }
            if (cover != null) {
                int c = cover[y * side + x];
                double light = luminance((c >> 16 & 255) / 255.0, (c >> 8 & 255) / 255.0, (c & 255) / 255.0);
                double a = light + p[3] * (1 - light), kept = Math.sqrt(1 - light) - (1 - light);
                for (int i = 0; i < 3; i++) p[i] = Math.min(1, Math.max(0, (light + color[i] * kept + p[i] * p[3] * (1 - light)) / a));
                p[3] = a;
            }
            // Light runs along the top and the bottom, shade along the sides.
            over(p, 1, Math.exp(-Math.pow((inside - rim * 0.6) / rim, 2)) * (0.12 + 0.33 * ny * ny));
            over(p, 0, Math.exp(-Math.pow(inside / (rim * 0.6), 2)) * 0.45 * nx * nx);
            out[y * side + x] = (int) Math.round(255 * p[3] * Math.min(1, inside + 0.5)) << 24
                    | (int) Math.round(255 * p[0]) << 16 | (int) Math.round(255 * p[1]) << 8 | (int) Math.round(255 * p[2]);
        }
        return out;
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
