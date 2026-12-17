package local.musicwidget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.test.InstrumentationTestCase;
import android.widget.FrameLayout;

// Runs on the emulator: drawing needs Android's real graphics.
public class SquareTest extends InstrumentationTestCase {
    public void testWideCoverBecomesRoundedSquare() {
        Bitmap wide = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888);
        wide.eraseColor(Color.RED);
        for (boolean glass : new boolean[] {false, true}) {
            Bitmap out = MusicWidget.frame(wide, glass, false);
            assertEquals(400, out.getWidth());
            assertEquals(400, out.getHeight());
            assertEquals(0, Color.alpha(out.getPixel(0, 0)));        // rounded corner
            assertEquals(255, Color.alpha(out.getPixel(200, 200)));  // cover inside
        }
    }

    public void testWidgetRendersWithoutPlayer() {
        Context c = getInstrumentation().getTargetContext();
        MusicWidget.render(c).apply(c, new FrameLayout(c));
    }
}
