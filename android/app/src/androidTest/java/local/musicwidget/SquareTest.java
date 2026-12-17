package local.musicwidget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.test.InstrumentationTestCase;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.RemoteViews;
import java.io.FileOutputStream;
import java.io.IOException;

// Runs on the emulator: drawing needs Android's real graphics.
public class SquareTest extends InstrumentationTestCase {
    public void testWideCoverBecomesRoundedSquare() {
        Bitmap wide = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888);
        wide.eraseColor(Color.RED);
        for (boolean glass : new boolean[] {false, true}) {
            for (boolean dim : new boolean[] {false, true}) {
                Bitmap out = MusicWidget.frame(wide, glass, dim);
                assertEquals(400, out.getWidth());
                assertEquals(400, out.getHeight());
                assertEquals(0, Color.alpha(out.getPixel(0, 0)));        // rounded corner
                assertEquals(255, Color.alpha(out.getPixel(200, 200)));  // cover inside
            }
        }
    }

    public void testWidgetRendersWithoutPlayer() {
        Context c = getInstrumentation().getTargetContext();
        MusicWidget.render(c).apply(c, new FrameLayout(c));
    }

    // Pictures of the widget over a wallpaper, pulled by CI to be looked at.
    public void testSnapshots() throws IOException {
        Context c = getInstrumentation().getTargetContext();
        Bitmap cover = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(cover);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new LinearGradient(0, 0, 600, 600, 0xFF6A3DE8, 0xFFFF8A3D, Shader.TileMode.CLAMP));
        k.drawPaint(paint);
        paint.setShader(null);
        paint.setColor(0xFFFFE08A);
        k.drawCircle(380, 230, 120, paint);
        paint.setColor(0xFF101030);
        k.drawCircle(220, 430, 150, paint);

        snapshot(c, "widget-glass", MusicWidget.frame(Glass.apply(cover, 0.5), true, false), false);
        snapshot(c, "widget-color", MusicWidget.frame(cover, false, false), false);
        snapshot(c, "widget-controls", MusicWidget.frame(cover, false, true), true);
    }

    private static void snapshot(Context c, String name, Bitmap art, boolean controls) throws IOException {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        v.setImageViewBitmap(R.id.cover, art);
        v.setViewVisibility(R.id.controls, controls ? View.VISIBLE : View.GONE);
        View w = v.apply(c, new FrameLayout(c));
        float dp = c.getResources().getDisplayMetrics().density;
        int width = (int) (170 * dp), height = (int) (210 * dp);  // a 2x2 cell, taller than wide as some launchers give
        w.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        w.layout(0, 0, width, height);
        Bitmap out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint wall = new Paint();
        wall.setShader(new LinearGradient(0, 0, 0, height, 0xFF2F6B3A, 0xFF9FC7E8, Shader.TileMode.CLAMP));
        canvas.drawPaint(wall);
        w.draw(canvas);
        try (FileOutputStream f = c.openFileOutput(name + ".png", Context.MODE_PRIVATE)) {
            out.compress(Bitmap.CompressFormat.PNG, 100, f);
        }
    }
}
