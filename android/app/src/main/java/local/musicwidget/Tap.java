package local.musicwidget;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.session.MediaController;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

// A tap on the widget: pause or play. Shows nothing.
public class Tap extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (getIntent().getSourceBounds() != null) MusicWidget.placed(this, getIntent().getSourceBounds());
        act(this);
        finish();
    }

    // With nothing to control, opens Apple Music (or the settings, until access is granted).
    static void act(Context c) {
        MediaListener.wake(c);
        MediaController player = MediaListener.player(c);
        if (player == null) {
            open(c);
            return;
        }
        if (MusicWidget.playing(player)) player.getTransportControls().pause(); else player.getTransportControls().play();
        later(c);
    }

    static void open(Context c) {
        Intent music = MediaListener.granted(c) ? c.getPackageManager().getLaunchIntentForPackage(MusicWidget.APPLE_MUSIC) : null;
        c.startActivity((music != null ? music : new Intent(c, SettingsActivity.class)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    // The widget must follow even if the phone has stopped MediaListener.
    static void later(Context c) {
        Context app = c.getApplicationContext();
        for (int ms : new int[] {400, 1200}) new Handler(Looper.getMainLooper()).postDelayed(() -> MusicWidget.refresh(app), ms);
    }
}
