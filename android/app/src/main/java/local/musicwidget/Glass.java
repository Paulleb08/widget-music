package local.musicwidget;

// Liquid Glass on plain ARGB pixels: the wallpaper blurred and bent by the edges of the glass, the cover in
// white as opaque as it is bright (as in Apple's clear widgets), and light catching two opposite corners.
final class Glass {
    static final float CORNER = 0.16f, MARGIN = 0.1f;  // shares of the side; wall reaches MARGIN past each edge, for the blur

    // cover: side x side. wall: the wallpaper behind, (side + 2 margins) wide and high, or null if unknown.
    // transparency 0: the cover in opaque black and white; 1: only its bright parts, the glass shows through.
    static int[] render(int[] cover, int[] wall, int side, double transparency) {
        int margin = margin(side), wide = side + 2 * margin;
        if (wall != null) wall = blur(blur(wall, wide, side / 48), wide, side / 48);
        int[] out = new int[side * side];
        double radius = CORNER * side, half = side / 2.0, bezel = 0.17 * side, rim = Math.max(1.2, side / 190.0);
        double[] p = new double[4];  // red, green, blue, alpha, 0 to 1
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
            if (wall != null) {
                double bend = 0.2 * side * (1 - Math.sqrt(1 - edge * edge));
                sample(wall, wide, x + margin - nx * bend, y + margin - ny * bend, p);
                double l = luminance(p[0], p[1], p[2]);
                for (int i = 0; i < 3; i++) p[i] = Math.min(1, Math.max(0, l + (p[i] - l) * 1.25));
                p[3] = 1;
                over(p, 1, 0.10);
            } else {
                p[0] = p[1] = p[2] = 1; p[3] = 0.10;
            }
            int c = cover[y * side + x];
            double light = luminance((c >> 16 & 255) / 255.0, (c >> 8 & 255) / 255.0, (c & 255) / 255.0);
            over(p, light, 1 - transparency);
            over(p, 1, 0.8 * transparency * light);

            double facing = Math.abs(nx + ny) / Math.sqrt(2);  // 1 at the top left and bottom right corners, 0 at the others
            over(p, 0, 0.10 * edge * edge);
            over(p, 1, 0.22 * Math.pow(edge, 3) * facing);
            over(p, 1, Math.exp(-Math.pow((inside - rim * 0.6) / rim, 2)) * (0.18 + 0.72 * Math.pow(facing, 1.5)));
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

    private static void sample(int[] px, int w, double x, double y, double[] p) {
        int x0 = Math.min(w - 2, Math.max(0, (int) x)), y0 = Math.min(w - 2, Math.max(0, (int) y));
        double fx = Math.min(1, Math.max(0, x - x0)), fy = Math.min(1, Math.max(0, y - y0));
        int a = px[y0 * w + x0], b = px[y0 * w + x0 + 1], c = px[(y0 + 1) * w + x0], d = px[(y0 + 1) * w + x0 + 1];
        for (int i = 0; i < 3; i++) {
            int s = 16 - 8 * i;
            p[i] = (((a >> s & 255) * (1 - fx) + (b >> s & 255) * fx) * (1 - fy)
                    + ((c >> s & 255) * (1 - fx) + (d >> s & 255) * fx) * fy) / 255;
        }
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
