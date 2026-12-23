package local.musicwidget;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.TypedValue;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.view.View;
import android.widget.RemoteViews;

// The Home Screen widget: Apple Music's current track on a card (Nothing style) or its cover alone
// (Liquid Glass, Coloré). A tap pauses or plays, a swipe changes track (Swipe).
public class MusicWidget extends AppWidgetProvider {
    static final String APPLE_MUSIC = "com.apple.android.music";
    private static final String PLAYPAUSE = "local.musicwidget.PLAYPAUSE";

    // "nothing", "glass" or "color".
    static String style(Context c) {
        return prefs(c).getString("look", "nothing");
    }

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    @Override
    public void onUpdate(Context c, AppWidgetManager manager, int[] ids) {
        refresh(c);
    }

    // Resized, or the screen's resolution or display size changed.
    @Override
    public void onAppWidgetOptionsChanged(Context c, AppWidgetManager manager, int id, Bundle options) {
        refresh(c);
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        super.onReceive(c, intent);
        MediaListener.wake(c);
        if (!PLAYPAUSE.equals(intent.getAction())) return;
        MediaController player = MediaListener.player(c);
        if (player != null) {
            if (playing(player)) player.getTransportControls().pause(); else player.getTransportControls().play();
        }
        boolean moved = moved(c, intent);
        if (player == null || moved) refresh(c);  // closed since: a tap must open Apple Music again
    }

    // A tap tells where the widget is, which Liquid Glass needs to show the right part of the wallpaper.
    private static boolean moved(Context c, Intent tap) {
        Rect at = tap.getSourceBounds();
        if (at == null || !"glass".equals(style(c))) return false;
        if (tap.getBooleanExtra("card", false)) at = Swipe.widget(at);
        int id = tap.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0);
        Point screen = Wallpaper.screen(c);
        float left = (float) at.left / screen.x, top = (float) at.top / screen.y;
        SharedPreferences p = prefs(c);
        if (Math.abs(left - p.getFloat("left" + id, -1)) < 0.004f && Math.abs(top - p.getFloat("top" + id, -1)) < 0.004f) return false;
        p.edit().putFloat("left" + id, left).putFloat("top" + id, top).apply();
        return true;
    }

    static boolean playing(MediaController player) {
        PlaybackState s = player == null ? null : player.getPlaybackState();
        return s != null && s.isActive();  // playing, or loading the next track
    }

    // Redraws every widget from the current player state and settings.
    static void refresh(Context c) {
        AppWidgetManager manager = AppWidgetManager.getInstance(c);
        int[] ids = manager.getAppWidgetIds(new ComponentName(c, MusicWidget.class));
        for (int id : ids) {
            Bundle size = manager.getAppWidgetOptions(id);  // in portrait: the smallest width, the largest height
            int side = Math.min(size.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH),
                    size.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT));
            manager.updateAppWidget(id, render(c, id, side > 0 ? side : 170));  // 0: the launcher has not said yet
        }
    }

    // id: the widget, 0 for the preview in the settings. side: its square, in dp.
    static RemoteViews render(Context c, int id, int side) {
        MediaController player = MediaListener.player(c);
        Bitmap cover = player == null ? null : cover(player.getMetadata());
        RemoteViews v = "nothing".equals(style(c)) ? nothing(c, side, player, cover) : coverOnly(c, id, side, player, cover);
        size(v, R.id.card, side);
        clicks(c, v, id, side, player);
        return v;
    }

    // Shares of the card's side, measured on Nothing's own media widget.
    private static RemoteViews nothing(Context c, int side, MediaController player, Bitmap cover) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_nothing);
        size(v, R.id.cover, side * 0.45f);
        margin(v, R.id.cover, RemoteViews.MARGIN_START, side * 0.05f);
        margin(v, R.id.cover, RemoteViews.MARGIN_TOP, side * 0.05f);
        size(v, R.id.playpause, side * 0.32f);
        margin(v, R.id.playpause, RemoteViews.MARGIN_TOP, side * 0.03f);
        margin(v, R.id.playpause, RemoteViews.MARGIN_END, side * 0.035f);
        margin(v, R.id.info, RemoteViews.MARGIN_START, side * 0.077f);
        margin(v, R.id.info, RemoteViews.MARGIN_END, side * 0.085f);
        margin(v, R.id.info, RemoteViews.MARGIN_BOTTOM, side * 0.095f);
        v.setTextViewTextSize(R.id.title, TypedValue.COMPLEX_UNIT_DIP, side * 0.083f);
        v.setTextViewTextSize(R.id.artist, TypedValue.COMPLEX_UNIT_DIP, side * 0.07f);
        margin(v, R.id.artist, RemoteViews.MARGIN_TOP, side * 0.015f);
        margin(v, R.id.progress, RemoteViews.MARGIN_TOP, side * 0.06f);
        v.setViewLayoutHeight(R.id.progress, side * 0.015f, TypedValue.COMPLEX_UNIT_DIP);
        size(v, R.id.note, side * 0.4f);

        boolean on = player != null;
        v.setViewVisibility(R.id.note, on ? View.GONE : View.VISIBLE);
        v.setViewVisibility(R.id.cover, on ? View.VISIBLE : View.GONE);
        v.setViewVisibility(R.id.playpause, on ? View.VISIBLE : View.GONE);
        v.setViewVisibility(R.id.info, on ? View.VISIBLE : View.GONE);
        if (!on) return v;

        MediaMetadata m = player.getMetadata();
        v.setTextViewText(R.id.title, m == null ? "" : m.getString(MediaMetadata.METADATA_KEY_TITLE));
        v.setTextViewText(R.id.artist, m == null ? "" : m.getString(MediaMetadata.METADATA_KEY_ARTIST));
        v.setImageViewBitmap(R.id.cover, frame(cover == null ? placeholder(c, false) : cover, 0.2f));
        v.setImageViewResource(R.id.playpause, playing(player) ? R.drawable.nothing_pause : R.drawable.nothing_play);
        progress(v, player);
        return v;
    }

    // Moves the progress bar alone, without redrawing the widget.
    static void progress(Context c, MediaController player) {
        if (!"nothing".equals(style(c)) || !c.getSystemService(PowerManager.class).isInteractive()) return;
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_nothing);
        progress(v, player);
        AppWidgetManager manager = AppWidgetManager.getInstance(c);
        manager.partiallyUpdateAppWidget(manager.getAppWidgetIds(new ComponentName(c, MusicWidget.class)), v);
    }

    private static void progress(RemoteViews v, MediaController player) {
        MediaMetadata m = player.getMetadata();
        PlaybackState s = player.getPlaybackState();
        long duration = m == null ? 0 : m.getLong(MediaMetadata.METADATA_KEY_DURATION);
        // Players report a position now and then; it moves on by itself in between.
        double position = s == null ? 0 : s.getPosition() + (s.getState() == PlaybackState.STATE_PLAYING
                ? (SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime()) * s.getPlaybackSpeed() : 0);
        v.setViewVisibility(R.id.progress, duration > 0 ? View.VISIBLE : View.INVISIBLE);  // a live radio has no end
        v.setProgressBar(R.id.progress, 1000, duration > 0 ? (int) (1000 * position / duration) : 0, false);
    }

    private static RemoteViews coverOnly(Context c, int id, int side, MediaController player, Bitmap cover) {
        boolean glass = "glass".equals(style(c));
        Bitmap art = cover == null ? placeholder(c, glass) : cover;
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        v.setImageViewBitmap(R.id.cover, glass
                ? glass(c, id, side, art, cover == null ? 1 : prefs(c).getInt("transparency", 50) / 100.0) : frame(art, 0.14f));
        boolean paused = player != null && !playing(player);
        v.setInt(R.id.cover, "setColorFilter", paused ? 0x59000000 : 0);
        v.setViewVisibility(R.id.playpause, paused ? View.VISIBLE : View.GONE);
        size(v, R.id.playpause, side * 0.36f);
        return v;
    }

    private static Bitmap glass(Context c, int id, int dp, Bitmap art, double transparency) {
        float width = dp * c.getResources().getDisplayMetrics().density;  // on the screen
        int side = Math.min(600, Math.round(width));
        int[] cover = new int[side * side];
        Bitmap.createScaledBitmap(frame(art, 0), side, side, true).getPixels(cover, 0, side, 0, 0, side, side);
        SharedPreferences p = prefs(c);  // before the first tap: about where launchers put a first widget
        int[] wall = Wallpaper.behind(c, p.getInt("page", 0), p.getFloat("left" + id, 0.05f), p.getFloat("top" + id, 0.12f), width, side, Glass.margin(side));
        return Bitmap.createBitmap(Glass.render(cover, wall, side, transparency), side, side, Bitmap.Config.ARGB_8888);
    }

    private static void clicks(Context c, RemoteViews v, int id, int side, MediaController player) {
        v.setViewVisibility(R.id.swipe, View.GONE);
        // With nothing to control, a tap opens Apple Music (or the settings, until access is granted).
        PendingIntent tap;
        if (player != null) {
            // FLAG_RECEIVER_FOREGROUND: a tap must not wait behind background work. Mutable: the launcher adds the
            // widget's place on the screen.
            tap = PendingIntent.getBroadcast(c, id, new Intent(c, MusicWidget.class).setAction(PLAYPAUSE)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id).addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
                    PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            if (id != 0) Swipe.attach(c, v, id, side, tap);
        } else {
            Intent open = MediaListener.granted(c) ? c.getPackageManager().getLaunchIntentForPackage(APPLE_MUSIC) : null;
            tap = open != null ? activity(c, open, 2) : activity(c, new Intent(c, SettingsActivity.class), 1);
        }
        v.setOnClickPendingIntent(R.id.card, tap);
    }

    private static void margin(RemoteViews v, int view, int edge, float dp) {
        v.setViewLayoutMargin(view, edge, dp, TypedValue.COMPLEX_UNIT_DIP);
    }

    private static void size(RemoteViews v, int button, float dp) {
        v.setViewLayoutWidth(button, dp, TypedValue.COMPLEX_UNIT_DIP);
        v.setViewLayoutHeight(button, dp, TypedValue.COMPLEX_UNIT_DIP);
    }

    // The middle square of a picture, with rounded corners (a share of the side; 0.14 for Apple's widgets).
    static Bitmap frame(Bitmap art, float corner) {
        int side = Math.min(art.getWidth(), art.getHeight());
        Bitmap out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        BitmapShader shader = new BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Matrix centre = new Matrix();
        centre.setTranslate((side - art.getWidth()) / 2f, (side - art.getHeight()) / 2f);
        shader.setLocalMatrix(centre);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(shader);
        new Canvas(out).drawRoundRect(new RectF(0, 0, side, side), side * corner, side * corner, paint);
        return out;
    }

    // Nothing playing: a music note, on a dark gradient for Coloré, alone for Liquid Glass.
    private static Bitmap placeholder(Context c, boolean glass) {
        Bitmap b = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(b);
        if (!glass) {
            Paint shade = new Paint();
            shade.setShader(new LinearGradient(0, 0, 0, 600, 0xFF3A3A3C, 0xFF1C1C1E, Shader.TileMode.CLAMP));
            canvas.drawPaint(shade);
        }
        Drawable note = c.getDrawable(R.drawable.ic_note);
        note.setBounds(200, 200, 400, 400);
        note.draw(canvas);
        return b;
    }

    private static Bitmap cover(MediaMetadata m) {
        if (m == null) return null;
        for (String key : new String[] {MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART,
                MediaMetadata.METADATA_KEY_DISPLAY_ICON}) {
            Bitmap b = m.getBitmap(key);
            if (b != null) return scaled(b.copy(Bitmap.Config.ARGB_8888, false));
        }
        return null;
    }

    // Widget updates have a memory cap: 600 px is plenty for a widget.
    private static Bitmap scaled(Bitmap b) {
        int side = Math.max(b.getWidth(), b.getHeight());
        if (side <= 600) return b;
        return Bitmap.createScaledBitmap(b, b.getWidth() * 600 / side, b.getHeight() * 600 / side, true);
    }

    private static PendingIntent activity(Context c, Intent i, int code) {
        return PendingIntent.getActivity(c, code, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
