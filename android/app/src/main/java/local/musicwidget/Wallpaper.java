package local.musicwidget;

import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Point;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.hardware.display.DisplayManager;
import android.os.Environment;
import android.view.Display;

// The wallpaper behind the widget, for Liquid Glass. Android gives it only to an app with access to all files.
final class Wallpaper {
    private static Bitmap image;  // as on the screen, at half its size: the glass blurs it anyway
    private static int imageId;

    static boolean readable() {
        return Environment.isExternalStorageManager();
    }

    static Point screen(Context c) {
        Point size = new Point();
        c.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY).getRealSize(size);
        return size;
    }

    // The pixels behind a widget whose corner is at left, top (shares of the screen) and margin pixels around it,
    // when width pixels of the screen are drawn on side pixels. null: no access, or a live wallpaper.
    static synchronized int[] behind(Context c, float left, float top, float width, int side, int margin) {
        WallpaperManager manager = c.getSystemService(WallpaperManager.class);
        if (!readable() || manager.getWallpaperInfo() != null) return null;
        Point screen = screen(c);
        int id = manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM);
        if (image == null || id != imageId || image.getWidth() != screen.x / 2 || image.getHeight() != screen.y / 2) {
            Drawable d;
            try {
                d = manager.getDrawable();
            } catch (SecurityException e) {
                return null;
            }
            if (d == null) return null;
            image = Bitmap.createBitmap(screen.x / 2, screen.y / 2, Bitmap.Config.ARGB_8888);
            // Fills the screen. shortcut: a wallpaper wider than the screen is taken from its left edge, where the
            // first page shows it, use the page if launchers ever tell it.
            float scale = Math.max((float) image.getWidth() / d.getIntrinsicWidth(), (float) image.getHeight() / d.getIntrinsicHeight());
            d.setBounds(0, 0, Math.round(d.getIntrinsicWidth() * scale), Math.round(d.getIntrinsicHeight() * scale));
            d.draw(new Canvas(image));
            manager.forgetLoadedWallpaper();
            imageId = id;
        }
        int wide = side + 2 * margin;
        Bitmap out = Bitmap.createBitmap(wide, wide, Bitmap.Config.ARGB_8888);
        out.eraseColor(0xFF000000);
        float zoom = side / width, x = margin - left * screen.x * zoom, y = margin - top * screen.y * zoom;
        new Canvas(out).drawBitmap(image, null, new RectF(x, y, x + screen.x * zoom, y + screen.y * zoom),
                new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
        int[] px = new int[wide * wide];
        out.getPixels(px, 0, wide, 0, 0, wide, wide);
        return px;
    }
}
