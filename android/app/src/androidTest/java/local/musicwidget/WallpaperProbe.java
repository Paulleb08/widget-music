package local.musicwidget;

import android.app.WallpaperManager;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.test.InstrumentationTestCase;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;

public class WallpaperProbe extends InstrumentationTestCase {
    public void testDump() throws Exception {
        Context c = getInstrumentation().getTargetContext();
        WallpaperManager m = c.getSystemService(WallpaperManager.class);
        Drawable d = m.getDrawable();
        int id = Resources.getSystem().getIdentifier("config_wallpaperMaxScale", "dimen", "android");
        Log.i("PROBE", "drawable " + d.getIntrinsicWidth() + "x" + d.getIntrinsicHeight() + " " + d.getClass().getSimpleName()
                + " desired " + m.getDesiredMinimumWidth() + "x" + m.getDesiredMinimumHeight()
                + " id " + m.getWallpaperId(1) + " scale " + (id == 0 ? "none" : "" + Resources.getSystem().getFloat(id)));
        Bitmap b = Bitmap.createBitmap(d.getIntrinsicWidth() / 2, d.getIntrinsicHeight() / 2, Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, b.getWidth(), b.getHeight());
        d.draw(new Canvas(b));
        try (FileOutputStream o = new FileOutputStream(new File(c.getExternalFilesDir(null), "wall.png"))) {
            b.compress(Bitmap.CompressFormat.PNG, 100, o);
        }
    }
}
