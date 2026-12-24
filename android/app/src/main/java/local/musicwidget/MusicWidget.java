package local.musicwidget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Point;
import android.graphics.Rect;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.util.TypedValue;
import android.widget.RemoteViews;

// The Home Screen widget: one picture (Face) and one tap (Tap), which every launcher can show. Touch adds the swipes.
public class MusicWidget extends AppWidgetProvider {
    static final String APPLE_MUSIC = "com.apple.android.music";
    // What the widget shows now, for Touch to move under the finger.
    static Bitmap face, behind;
    static String track = "";

    // "nothing", "glass" or "color".
    static String style(Context c) {
        return prefs(c).getString("look", "nothing");
    }

    // Nothing's second page: the track instead of its cover.
    static boolean info(Context c) {
        return "nothing".equals(style(c)) && prefs(c).getBoolean("info", false);
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        super.onReceive(c, intent);
        MediaListener.wake(c);
    }

    @Override
    public void onUpdate(Context c, AppWidgetManager manager, int[] ids) {
        refresh(c);
    }

    // Resized, or the screen's resolution or display size changed.
    @Override
    public void onAppWidgetOptionsChanged(Context c, AppWidgetManager manager, int id, Bundle options) {
        Touch.resized();
        refresh(c);
    }

    static boolean playing(MediaController player) {
        PlaybackState s = player == null ? null : player.getPlaybackState();
        return s != null && s.isActive();  // playing, or loading the next track
    }

    // Redraws every widget from the current player state and settings.
    static void refresh(Context c) {
        AppWidgetManager manager = AppWidgetManager.getInstance(c);
        for (int id : manager.getAppWidgetIds(new ComponentName(c, MusicWidget.class))) {
            Bundle size = manager.getAppWidgetOptions(id);  // in portrait: the smallest width, the largest height
            int side = Math.min(size.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH),
                    size.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT));
            if (side <= 0) side = 170;  // the launcher has not said yet
            RemoteViews v = render(c, side);
            face = drawn;
            behind = Face.behind(c, face.getWidth(), pixels(c, side));
            manager.updateAppWidget(id, v);
        }
        MediaController player = MediaListener.player(c);
        MediaMetadata m = player == null ? null : player.getMetadata();
        track = m == null ? "" : m.getString(MediaMetadata.METADATA_KEY_TITLE) + "/" + m.getString(MediaMetadata.METADATA_KEY_ARTIST);
        Touch.changed();
    }

    // Liquid Glass shows the part of the wallpaper that is behind the widget.
    static void placed(Context c, Rect r) {
        Point screen = Wallpaper.screen(c);
        float left = (float) r.left / screen.x, top = (float) r.top / screen.y;
        SharedPreferences p = prefs(c);
        if (Math.abs(left - p.getFloat("left", -1)) < 0.002f && Math.abs(top - p.getFloat("top", -1)) < 0.002f) return;
        p.edit().putFloat("left", left).putFloat("top", top).apply();
        if ("glass".equals(style(c))) refresh(c);
    }

    private static Bitmap drawn;

    private static float pixels(Context c, int dp) {
        return dp * c.getResources().getDisplayMetrics().density;
    }

    // side: the widget's square, in dp.
    static RemoteViews render(Context c, int side) {
        MediaController player = MediaListener.player(c);
        float width = pixels(c, side);
        int px = Math.min(640, Math.round(width));  // Android caps the memory of a widget's pictures
        drawn = Face.draw(c, px, width, player, info(c));

        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        size(v, R.id.card, side);
        v.setImageViewBitmap(R.id.face, drawn);
        v.removeAllViews(R.id.beats);
        if (playing(player) && "nothing".equals(style(c)) && !info(c)) {
            RemoteViews beats = new RemoteViews(c.getPackageName(), R.layout.beats);
            size(v, R.id.beats, side * Face.BEAT_SIZE);
            v.setViewLayoutMargin(R.id.beats, RemoteViews.MARGIN_START, side * Face.BEAT_AT, TypedValue.COMPLEX_UNIT_DIP);
            v.setViewLayoutMargin(R.id.beats, RemoteViews.MARGIN_BOTTOM, side * Face.BEAT_AT, TypedValue.COMPLEX_UNIT_DIP);
            int[] frames = {R.id.beat0, R.id.beat1, R.id.beat2, R.id.beat3, R.id.beat4};
            for (int i = 0; i < frames.length; i++) beats.setImageViewBitmap(frames[i], Face.beat(px, Face.BEATS[i]));
            v.addView(R.id.beats, beats);
        }
        // An activity, not a broadcast: phones that keep apps from running in the background (Xiaomi) block those.
        // Mutable: the launcher adds the widget's place on the screen.
        v.setOnClickPendingIntent(R.id.card, PendingIntent.getActivity(c, 0, new Intent(c, Tap.class), PendingIntent.FLAG_MUTABLE));
        return v;
    }

    private static void size(RemoteViews v, int view, float dp) {
        v.setViewLayoutWidth(view, dp, TypedValue.COMPLEX_UNIT_DIP);
        v.setViewLayoutHeight(view, dp, TypedValue.COMPLEX_UNIT_DIP);
    }
}
