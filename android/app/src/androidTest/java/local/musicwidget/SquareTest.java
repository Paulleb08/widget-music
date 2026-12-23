package local.musicwidget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.test.InstrumentationTestCase;
import android.view.View;
import android.widget.FrameLayout;

// Runs on the emulator: drawing needs Android's real graphics. e2e.py then uses the widget on the Home Screen.
public class SquareTest extends InstrumentationTestCase {
    public void testWideCoverBecomesRoundedSquare() {
        Bitmap wide = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888);
        wide.eraseColor(Color.RED);
        Bitmap out = MusicWidget.frame(wide, 0.14f);
        assertEquals(400, out.getWidth());
        assertEquals(400, out.getHeight());
        assertEquals(0, Color.alpha(out.getPixel(0, 0)));        // rounded corner
        assertEquals(255, Color.alpha(out.getPixel(200, 200)));  // cover inside
    }

    public void testEveryStyleIsASquareWithoutPlayer() {
        Context c = getInstrumentation().getTargetContext();
        float dp = c.getResources().getDisplayMetrics().density;
        for (String look : new String[] {"nothing", "glass", "color"}) for (int side : new int[] {80, 170, 350}) {
            MusicWidget.prefs(c).edit().putString("look", look).commit();
            View w = MusicWidget.render(c, 0, side).apply(c, new FrameLayout(c));
            w.measure(View.MeasureSpec.makeMeasureSpec((int) (400 * dp), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec((int) (500 * dp), View.MeasureSpec.EXACTLY));
            View card = w.findViewById(R.id.card);
            assertEquals(look, side * dp, card.getMeasuredWidth(), 1);
            assertEquals(look, side * dp, card.getMeasuredHeight(), 1);
        }
    }

    public void testWidgetPlaceFromItsTurnedCard() {
        assertEquals(new Rect(100, 200, 500, 600), Swipe.widget(new Rect(500, 150, 1850, 1500)));
    }

    @Override
    protected void tearDown() throws Exception {
        MusicWidget.prefs(getInstrumentation().getTargetContext()).edit().remove("look").commit();
        super.tearDown();
    }
}
