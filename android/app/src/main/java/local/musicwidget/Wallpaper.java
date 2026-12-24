package local.musicwidget;

import android.Manifest;
import android.app.WallpaperManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Environment;
import android.util.Log;
import android.view.Display;

// The wallpaper behind the widget, for Liquid Glass. Android gives it only to an app with access to all files.
final class Wallpaper {
    private static Bitmap image;  // whole, filling the screen's height or width, at half its size: the glass blurs it
    private static int imageId;
    private static Point imageScreen;

    static boolean readable(Context c) {
        return Environment.isExternalStorageManager() && !needsPhotos(c);
    }

    // Android 13 to 15 want the photos permission as well.
    static boolean needsPhotos(Context c) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && Build.VERSION.SDK_INT <= Build.VERSION_CODES.VANILLA_ICE_CREAM
                && c.checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED;
    }

    static Point screen(Context c) {
        Point size = new Point();
        c.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY).getRealSize(size);
        return size;
    }

    // Whether the wallpaper is wider than the screen, and so slides from one Home Screen page to the next.
    static synchronized boolean slides(Context c) {
        return load(c) && image.getWidth() > imageScreen.x / 2 + 2;
    }

    // false: no access, or a live wallpaper.
    private static boolean load(Context c) {
        WallpaperManager manager = c.getSystemService(WallpaperManager.class);
        if (!readable(c)) return false;
        if (manager.getWallpaperInfo() != null) {
            Log.i("MusicWidget", "live wallpaper");
            return false;
        }
        Point screen = screen(c);
        int id = manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM);
        if (image != null && id == imageId && screen.equals(imageScreen)) return true;
        Drawable d;
        try {
            d = manager.getDrawable();
        } catch (SecurityException e) {
            Log.w("MusicWidget", "no wallpaper", e);
            return false;
        }
        if (d == null) return false;
        float scale = Math.max(screen.x / 2f / d.getIntrinsicWidth(), screen.y / 2f / d.getIntrinsicHeight());
        image = Bitmap.createBitmap(Math.round(d.getIntrinsicWidth() * scale), Math.round(d.getIntrinsicHeight() * scale), Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, image.getWidth(), image.getHeight());
        d.draw(new Canvas(image));
        manager.forgetLoadedWallpaper();
        imageId = id;
        imageScreen = screen;
        return true;
    }

    // The pixels behind a widget whose corner is at left, top (shares of the screen) and margin pixels around it,
    // when width pixels of the screen are drawn on side pixels. page: of the Home Screen, from 0. null: see load.
    static synchronized int[] behind(Context c, int page, float left, float top, float width, int side, int margin) {
        if (!load(c)) return null;
        Point screen = imageScreen;
        // As Android's WallpaperController places it: enlarged around the middle of the screen, and sliding by a third
        // of what sticks out per page. shortcut: with more than 4 pages launchers slide less, ask for their number then.
        int id = Resources.getSystem().getIdentifier("config_wallpaperMaxScale", "dimen", "android");
        float larger = id == 0 ? 1 : Resources.getSystem().getFloat(id);
        float wide = image.getWidth() * 2, high = image.getHeight() * 2;
        float x = screen.x / 2f - larger * (screen.x / 2f + (wide - screen.x) * page / 3);
        float y = screen.y / 2f - larger * high / 2;

        int out = side + 2 * margin;
        Bitmap b = Bitmap.createBitmap(out, out, Bitmap.Config.ARGB_8888);
        b.eraseColor(0xFF000000);
        float zoom = side / width;
        x = margin + (x - left * screen.x) * zoom;
        y = margin + (y - top * screen.y) * zoom;
        new Canvas(b).drawBitmap(image, null, new RectF(x, y, x + wide * larger * zoom, y + high * larger * zoom), new Paint(Paint.FILTER_BITMAP_FLAG));
        int[] px = new int[out * out];
        b.getPixels(px, 0, out, 0, 0, out, out);
        return px;
    }
}
