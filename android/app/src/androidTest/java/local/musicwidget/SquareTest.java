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
                Bitmap out = MusicWidget.frame(wide, glass, dim, 0.14f);
                assertEquals(400, out.getWidth());
                assertEquals(400, out.getHeight());
                assertEquals(0, Color.alpha(out.getPixel(0, 0)));        // rounded corner
                assertEquals(255, Color.alpha(out.getPixel(200, 200)));  // cover inside
            }
        }
    }

    public void testWidgetRendersWithoutPlayer() {
        Context c = getInstrumentation().getTargetContext();
        MusicWidget.render(c, 170).apply(c, new FrameLayout(c));
    }

    public void testControlsScaleWithTheWidget() {
        Context c = getInstrumentation().getTargetContext();
        float dp = c.getResources().getDisplayMetrics().density;
        for (String look : new String[] {"nothing", "color"}) for (int side : new int[] {80, 170, 350}) {
            look(c, look);
            View w = MusicWidget.render(c, side).apply(c, new FrameLayout(c));
            View controls = w.findViewById(R.id.controls);
            controls.setVisibility(View.VISIBLE);
            controls.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
            float share = controls.getMeasuredWidth() / (side * dp);
            assertTrue(look + " " + side + " dp: " + share, share > 0.8 && share < 0.95);
            assertTrue(controls.getMeasuredHeight() < side * dp);
        }
    }

    private static void look(Context c, String look) {
        MusicWidget.prefs(c).edit().putString("look", look).commit();
    }

    @Override
    protected void tearDown() throws Exception {
        MusicWidget.prefs(getInstrumentation().getTargetContext()).edit().remove("look").commit();
        super.tearDown();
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

        look(c, "color");  // the cover-only layout; e2e.py shows the Nothing style on the Home Screen
        snapshot(c, "widget-glass", 170, MusicWidget.frame(Glass.apply(cover, 0.5), true, false, 0.14f), false);
        snapshot(c, "widget-color", 170, MusicWidget.frame(cover, false, false, 0.14f), false);
        snapshot(c, "widget-controls", 170, MusicWidget.frame(cover, false, true, 0.14f), true);
        snapshot(c, "widget-controls-small", 90, MusicWidget.frame(cover, false, true, 0.14f), true);
        snapshot(c, "widget-controls-large", 350, MusicWidget.frame(cover, false, true, 0.14f), true);
    }

    private static void snapshot(Context c, String name, int side, Bitmap art, boolean controls) throws IOException {
        RemoteViews v = MusicWidget.render(c, side);
        v.setImageViewBitmap(R.id.cover, art);
        v.setViewVisibility(R.id.controls, controls ? View.VISIBLE : View.GONE);
        View w = v.apply(c, new FrameLayout(c));
        float dp = c.getResources().getDisplayMetrics().density;
        int width = (int) (side * dp), height = (int) (side * 1.24 * dp);  // a cell taller than wide as some launchers give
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
