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
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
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
// (Liquid Glass, Coloré), and the player buttons after a tap on it.
public class MusicWidget extends AppWidgetProvider {
    static final String APPLE_MUSIC = "com.apple.android.music";
    private static final String TOGGLE = "local.musicwidget.TOGGLE", PREV = "local.musicwidget.PREV",
            PLAYPAUSE = "local.musicwidget.PLAYPAUSE", NEXT = "local.musicwidget.NEXT";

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
        String action = String.valueOf(intent.getAction());
        MediaListener.wake(c);
        MediaController player = MediaListener.player(c);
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
        } else if (action.equals(PREV) || action.equals(NEXT) || action.equals(PLAYPAUSE)) {
            refresh(c);  // Apple Music was closed since: stop showing its buttons
        }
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
            manager.updateAppWidget(id, render(c, side > 0 ? side : 170));  // 0: the launcher has not said yet
        }
    }

    // side: the widget's square, in dp.
    static RemoteViews render(Context c, int side) {
        MediaController player = MediaListener.player(c);
        Bitmap cover = player == null ? null : cover(player.getMetadata());
        boolean controls = player != null && prefs(c).getBoolean("controls", false);
        RemoteViews v = "nothing".equals(style(c))
                ? nothing(c, side, player, cover, controls) : coverOnly(c, side, player, cover, controls);
        clicks(c, v, player);
        return v;
    }

    // Shares of the card's side, measured on Nothing's own media widget.
    private static RemoteViews nothing(Context c, int side, MediaController player, Bitmap cover, boolean controls) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_nothing);
        size(v, R.id.card, side);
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
        margin(v, R.id.controls, RemoteViews.MARGIN_BOTTOM, side * 0.06f);
        for (int button : new int[] {R.id.prev, R.id.next, R.id.settings}) size(v, button, side * 0.29f);
        size(v, R.id.note, side * 0.4f);

        boolean on = player != null;
        v.setViewVisibility(R.id.note, on ? View.GONE : View.VISIBLE);
        v.setViewVisibility(R.id.cover, on ? View.VISIBLE : View.GONE);
        v.setViewVisibility(R.id.playpause, on ? View.VISIBLE : View.GONE);
        v.setViewVisibility(R.id.info, on && !controls ? View.VISIBLE : View.GONE);
        v.setViewVisibility(R.id.controls, controls ? View.VISIBLE : View.GONE);
        if (!on) return v;

        MediaMetadata m = player.getMetadata();
        v.setTextViewText(R.id.title, m == null ? "" : m.getString(MediaMetadata.METADATA_KEY_TITLE));
        v.setTextViewText(R.id.artist, m == null ? "" : m.getString(MediaMetadata.METADATA_KEY_ARTIST));
        v.setImageViewBitmap(R.id.cover, frame(cover == null ? placeholder(c, false) : cover, false, false, 0.2f));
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

    private static RemoteViews coverOnly(Context c, int side, MediaController player, Bitmap cover, boolean controls) {
        boolean glass = "glass".equals(style(c));
        double transparency = prefs(c).getInt("transparency", 50) / 100.0;
        Bitmap art = cover == null ? placeholder(c, glass) : glass ? Glass.apply(cover, transparency) : cover;

        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget);
        v.setImageViewBitmap(R.id.cover, frame(art, glass, controls, 0.14f));
        v.setViewVisibility(R.id.controls, controls ? View.VISIBLE : View.GONE);
        v.setImageViewResource(R.id.playpause, playing(player) ? R.drawable.ic_pause : R.drawable.ic_play);

        size(v, R.id.prev, side * 0.26f);
        size(v, R.id.playpause, side * 0.36f);
        size(v, R.id.next, side * 0.26f);
        size(v, R.id.settings, side * 0.21f);
        return v;
    }

    private static void clicks(Context c, RemoteViews v, MediaController player) {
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
        v.setOnClickPendingIntent(R.id.card, tap);
        v.setOnClickPendingIntent(R.id.controls, broadcast(c, TOGGLE));
        v.setOnClickPendingIntent(R.id.prev, broadcast(c, PREV));
        v.setOnClickPendingIntent(R.id.playpause, broadcast(c, PLAYPAUSE));
        v.setOnClickPendingIntent(R.id.next, broadcast(c, NEXT));
        v.setOnClickPendingIntent(R.id.settings, activity(c, new Intent(c, SettingsActivity.class), 1));
    }

    private static void margin(RemoteViews v, int view, int edge, float dp) {
        v.setViewLayoutMargin(view, edge, dp, TypedValue.COMPLEX_UNIT_DIP);
    }

    private static void size(RemoteViews v, int button, float dp) {
        v.setViewLayoutWidth(button, dp, TypedValue.COMPLEX_UNIT_DIP);
        v.setViewLayoutHeight(button, dp, TypedValue.COMPLEX_UNIT_DIP);
    }

    // A square with rounded corners (radius: share of the side, 0.14 for Apple's widgets); Liquid Glass adds a faint sheen and a lit rim, the controls frost the cover.
    static Bitmap frame(Bitmap art, boolean glass, boolean dim, float corner) {
        int side = Math.min(art.getWidth(), art.getHeight());
        if (dim) art = blur(art);
        Bitmap out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        RectF square = new RectF(0, 0, side, side);
        float radius = side * corner;
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (glass) {
            paint.setColor(0x14FFFFFF);
            canvas.drawRoundRect(square, radius, radius, paint);
        }
        BitmapShader shader = new BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Matrix centre = new Matrix();
        centre.setTranslate((side - art.getWidth()) / 2f, (side - art.getHeight()) / 2f);
        shader.setLocalMatrix(centre);
        paint.setColor(Color.BLACK);  // opaque: the shader is drawn with the paint's alpha
        paint.setShader(shader);
        canvas.drawRoundRect(square, radius, radius, paint);
        paint.setShader(null);
        if (dim) {
            paint.setColor(0x59000000);
            canvas.drawRoundRect(square, radius, radius, paint);
        }
        if (glass) {
            float w = side / 150f;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(w);
            paint.setColor(0x66FFFFFF);
            square.inset(w / 2, w / 2);
            canvas.drawRoundRect(square, radius, radius, paint);
        }
        return out;
    }

    // Halving then doubling with filtering: a smooth blur that a widget, which cannot blur live, can carry.
    private static Bitmap blur(Bitmap b) {
        Bitmap s = b;
        for (int i = 0; i < 4; i++) s = Bitmap.createScaledBitmap(s, Math.max(1, s.getWidth() / 2), Math.max(1, s.getHeight() / 2), true);
        for (int i = 0; i < 4; i++) s = Bitmap.createScaledBitmap(s, s.getWidth() * 2, s.getHeight() * 2, true);
        return Bitmap.createScaledBitmap(s, b.getWidth(), b.getHeight(), true);
    }

    // Nothing playing: a music note, on a dark gradient for Coloré, on the glass sheen for Liquid Glass.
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

    private static PendingIntent broadcast(Context c, String action) {
        Intent i = new Intent(c, MusicWidget.class).setAction(action)
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND);  // a tap must not wait behind background work
        return PendingIntent.getBroadcast(c, action.hashCode(), i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private static PendingIntent activity(Context c, Intent i, int code) {
        return PendingIntent.getActivity(c, code, i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
