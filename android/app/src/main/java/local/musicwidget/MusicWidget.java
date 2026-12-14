package local.musicwidget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.view.View;
import android.widget.RemoteViews;

// The Home Screen widget: Apple Music's current cover, and the player buttons after a tap on it.
public class MusicWidget extends AppWidgetProvider {
    static final String APPLE_MUSIC = "com.apple.android.music";
    private static final String TOGGLE = "local.musicwidget.TOGGLE", PREV = "local.musicwidget.PREV",
            PLAYPAUSE = "local.musicwidget.PLAYPAUSE", NEXT = "local.musicwidget.NEXT";

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    @Override
    public void onUpdate(Context c, AppWidgetManager manager, int[] ids) {
        refresh(c);
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        super.onReceive(c, intent);
        String action = String.valueOf(intent.getAction());
        MediaController player = MediaListener.player;
        if (action.equals(TOGGLE)) {
            SharedPreferences p = prefs(c);
            p.edit().putBoolean("controls", !p.getBoolean("controls", false)).apply();
            refresh(c);
        } else if (player != null) {
            MediaController.TransportControls t = player.getTransportControls();
            if (action.equals(PREV)) t.skipToPrevious();
            else if (action.equals(NEXT)) t.skipToNext();
            else if (action.equals(PLAYPAUSE)) {
                if (playing(player)) t.pause(); else t.play();
            }
        }
    }

    static boolean playing(MediaController player) {
        PlaybackState s = player.getPlaybackState();
        return s != null && s.getState() == PlaybackState.STATE_PLAYING;
    }

    // Redraws every widget from the current player state and settings.
    static void refresh(Context c) {
        AppWidgetManager manager = AppWidgetManager.getInstance(c);
        int[] ids = manager.getAppWidgetIds(new ComponentName(c, MusicWidget.class));
        if (ids.length > 0) manager.updateAppWidget(ids, render(c));
    }

    static RemoteViews render(Context c) {
        SharedPreferences p = prefs(c);
        boolean glass = !"color".equals(p.getString("style", "glass"));
        double transparency = p.getInt("transparency", 50) / 100.0;
        MediaController player = MediaListener.player;
        Bitmap cover = player == null ? null : cover(player.getMetadata());

        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        v.setInt(android.R.id.background, "setBackgroundResource", glass ? R.drawable.glass : R.drawable.colored);
        if (cover != null) {
            v.setImageViewBitmap(R.id.cover, glass ? Glass.apply(cover, transparency) : cover);
        } else {
            v.setImageViewResource(R.id.cover, R.drawable.ic_note);
        }
        boolean controls = player != null && p.getBoolean("controls", false);
        v.setViewVisibility(R.id.controls, controls ? View.VISIBLE : View.GONE);
        v.setImageViewResource(R.id.playpause, player != null && playing(player) ? R.drawable.ic_pause : R.drawable.ic_play);

        // With nothing to control, a tap opens Apple Music (or the settings, until access is granted).
        PendingIntent tap;
        if (player != null) {
            tap = broadcast(c, TOGGLE);
        } else if (!MediaListener.granted(c)) {
            tap = activity(c, new Intent(c, SettingsActivity.class), 1);
        } else {
            Intent open = c.getPackageManager().getLaunchIntentForPackage(APPLE_MUSIC);
            tap = open != null ? activity(c, open, 2) : activity(c, new Intent(c, SettingsActivity.class), 1);
        }
        v.setOnClickPendingIntent(R.id.cover, tap);
        v.setOnClickPendingIntent(R.id.controls, broadcast(c, TOGGLE));
        v.setOnClickPendingIntent(R.id.prev, broadcast(c, PREV));
        v.setOnClickPendingIntent(R.id.playpause, broadcast(c, PLAYPAUSE));
        v.setOnClickPendingIntent(R.id.next, broadcast(c, NEXT));
        v.setOnClickPendingIntent(R.id.settings, activity(c, new Intent(c, SettingsActivity.class), 1));
        return v;
    }

    private static Bitmap cover(MediaMetadata m) {
        if (m == null) return null;
        for (String key : new String[] {MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART,
                MediaMetadata.METADATA_KEY_DISPLAY_ICON}) {
            Bitmap b = m.getBitmap(key);
            if (b != null) return scaled(b);
        }
        return null;
    }

    // Widget updates have a memory cap: 600 px is plenty for a widget.
    private static Bitmap scaled(Bitmap b) {
        int side = Math.max(b.getWidth(), b.getHeight());
        if (side <= 600) return b;
        return Bitmap.createScaledBitmap(b, b.getWidth() * 600 / side, b.getHeight() * 600 / side, true);
    }

    private static PendingIntent broadcast(Context c, String action) {
        Intent i = new Intent(c, MusicWidget.class).setAction(action);
        return PendingIntent.getBroadcast(c, action.hashCode(), i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static PendingIntent activity(Context c, Intent i, int code) {
        return PendingIntent.getActivity(c, code, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
