package local.musicwidget;

// Liquid Glass on plain ARGB pixels: a thick pane with rounded edges. Its edge is clear and bends what lies behind, a
// little more for blue than for red, and light runs along it. The cover, in its own colors, lies inside and melts into the edge.
final class Glass {
    static final float CORNER = 0.16f, MARGIN = 0.1f;  // shares of the side; wall reaches MARGIN past each edge, for the blur

    // cover: side x side, or null for bare glass. wall: the wallpaper behind, (side + 2 margins) wide and high, or null if unknown: the edge then
    // bends the cover's own colors, and lets the real wallpaper through.
    // transparency 0: the cover hides the wallpaper; 1: it is a faint print on clear glass.
    static int[] render(int[] cover, int[] wall, int side, double transparency) {
        int margin = wall == null ? 0 : margin(side), wide = side + 2 * margin;
        int[] back = wall == null ? cover : wall;
        int[] frosted = back == null ? null : blur(blur(back, wide, side / 18), wide, side / 18);
        int[] clear = wall == null ? frosted : blur(back, wide, Math.max(1, side / 200));
        int[] out = new int[side * side];
        double radius = CORNER * side, half = side / 2.0, bezel = 0.15 * side, rim = Math.max(1, side / 230.0);
        double[] p = new double[4], q = new double[4];  // red, green, blue, alpha, 0 to 1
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

            double edge = Math.max(0, 1 - Math.max(0, inside) / bezel);
            double bend = 0.24 * side * (1 - Math.sqrt(1 - edge * edge));
            double frost = smooth((inside / side - 0.03) / 0.06) * (1 - 0.8 * transparency * transparency);
            for (int i = 0; i < 3; i++) {
                if (back == null) { p[i] = 1; continue; }
                double far = bend * (0.93 + 0.07 * i), sx = x + margin - nx * far, sy = y + margin - ny * far;
                p[i] = sample(clear, wide, sx, sy, i) * (1 - frost) + sample(frosted, wide, sx, sy, i) * frost;
            }
            double l = 0.2126 * p[0] + 0.7152 * p[1] + 0.0722 * p[2];
            for (int i = 0; i < 3; i++) p[i] = Math.min(1, Math.max(0, l + (p[i] - l) * 1.3));
            p[3] = wall != null ? 1 : back == null ? 0 : 0.2 * (1 - transparency) + 0.35 * edge;
            over(p, 1, 0.07);

            double print = cover == null ? 0 : smooth((inside / side - 0.03) / 0.03) * (1 - 0.82 * transparency);
            if (print > 0) for (int i = 0; i < 3; i++) q[i] = sample(cover, side, x - nx * bend * 0.6, y - ny * bend * 0.6, i);
            double a = print + p[3] * (1 - print);
            for (int i = 0; i < 3; i++) p[i] = (q[i] * print + p[i] * p[3] * (1 - print)) / a;
            p[3] = a;

            double lit = -(nx + ny) / Math.sqrt(2), facing = Math.pow(Math.abs(lit), 1.6);  // the light comes from the top left, and out by the bottom right
            over(p, 1, 0.32 * Math.pow(edge, 3) * (0.2 + 0.8 * facing));
            over(p, 0, 0.22 * Math.exp(-Math.pow((inside - 3.5 * rim) / (1.6 * rim), 2)));  // a hairline of shade, or the rim is lost on white
            over(p, 1, Math.exp(-Math.pow((inside - rim) / rim, 2)) * (0.25 + 0.7 * facing));
            out[y * side + x] = (int) Math.round(255 * p[3] * Math.min(1, inside + 0.5)) << 24
                    | (int) Math.round(255 * p[0]) << 16 | (int) Math.round(255 * p[1]) << 8 | (int) Math.round(255 * p[2]);
        }
        return out;
    }

    static int margin(int side) {
        return (int) (side * MARGIN);
    }

    // From 0 to 1, without corners.
    private static double smooth(double v) {
        v = Math.min(1, Math.max(0, v));
        return v * v * (3 - 2 * v);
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
