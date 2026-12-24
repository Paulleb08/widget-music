package local.musicwidget;

import android.app.WallpaperColors;
import android.app.WallpaperManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.LruCache;
import java.util.Arrays;

// Everything the widget shows, as pictures: the launcher and Touch then draw exactly the same thing.
// Sizes are shares of the side, measured on photos of Nothing's own media widget.
final class Face {
    static final float CORNER = 0.14f;
    static final int WAIT = 3000;  // for a cover, in ms
    static final float BEAT_AT = 0.04f, BEAT_SIZE = 0.2f;  // the equalizer's square, from the bottom left corner

    static synchronized Bitmap draw(Context c, int side, float width, MediaController player, boolean info) {
        return draw(c, side, width, player, info, player == null ? null : cover(player.getMetadata()));
    }

    // The same with the last cover out of focus: what comes in until the player tells the next track.
    static synchronized Bitmap soft(Context c, int side, float width, MediaController player, boolean info) {
        return draw(c, side, width, player, info, last == null ? null : blurred(last));
    }

    private static Bitmap draw(Context c, int side, float width, MediaController player, boolean info, Bitmap cover) {
        String style = MusicWidget.style(c);
        if (style.equals("nothing")) {
            return player == null ? idle(c, side) : info ? info(c, side, player, cover) : full(c, side, player, cover);
        }
        boolean glass = style.equals("glass");
        Bitmap out = glass ? glass(c, side, width, cover) : scaled(frame(cover == null ? placeholder(c) : cover, CORNER), side);
        Canvas canvas = new Canvas(out);
        if (glass && cover == null) icon(c, canvas, R.drawable.ic_note, side / 2f, side / 2f, side / 3f, 0xFFFFFFFF);
        if (player == null || MusicWidget.playing(player)) return out;
        canvas.drawColor(0x59000000, android.graphics.PorterDuff.Mode.SRC_ATOP);
        icon(c, canvas, R.drawable.nothing_play, side / 2f, side / 2f, side * 0.36f, 0xFFFFFFFF);
        return out;
    }

    // What a dragged face uncovers. null: a glass that lets the real wallpaper through hides nothing.
    static synchronized Bitmap behind(Context c, int side, float width) {
        if (!"glass".equals(MusicWidget.style(c))) return plate(c, side);
        Bitmap out = glass(c, side, width, null);
        return bare[0] >>> 24 < 255 ? null : out;
    }

    private static Bitmap plate(Context c, int side) {
        Bitmap out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        Paint p = paint(c.getColor(R.color.plate));
        new Canvas(out).drawRoundRect(new RectF(0, 0, side, side), side * CORNER, side * CORNER, p);
        return out;
    }

    // The cover edge to edge.
    private static Bitmap full(Context c, int s, MediaController player, Bitmap cover) {
        Bitmap out = scaled(frame(cover == null ? placeholder(c) : cover, CORNER), s);
        Canvas canvas = new Canvas(out);
        Paint shade = new Paint();  // white dots on a white cover
        shade.setShader(new RadialGradient(s * 0.1f, s * 0.9f, s * 0.3f, 0x80000000, 0, Shader.TileMode.CLAMP));
        shade.setBlendMode(BlendMode.SRC_ATOP);
        canvas.drawPaint(shade);
        app(c, canvas, s, 0xFF1A1A1A, 0xFFFFFFFF);
        if (MusicWidget.playing(player)) return out;  // MusicWidget adds the moving dots, drawable/beats
        for (int i = 0; i < 4; i++) {
            canvas.drawCircle(s * (BEAT_AT + 0.037f + 0.036f * i), s * (1 - BEAT_AT - BEAT_SIZE + 0.154f), s * 0.0125f, paint(0xFFFFFFFF));
        }
        return out;
    }

    // Small cover, title, artist, progress.
    private static Bitmap info(Context c, int s, MediaController player, Bitmap cover) {
        Bitmap out = plate(c, s);
        Canvas canvas = new Canvas(out);
        int ink = c.getColor(R.color.ink);
        canvas.drawBitmap(scaled(frame(cover == null ? placeholder(c) : cover, 0.05f), Math.round(s * 0.39f)), s * 0.092f, s * 0.092f, null);
        app(c, canvas, s, ink, c.getColor(R.color.plate));

        MediaMetadata m = player.getMetadata();
        text(canvas, m, MediaMetadata.METADATA_KEY_TITLE, "sans-serif", s, 0.666f, 0.085f, ink);
        text(canvas, m, MediaMetadata.METADATA_KEY_ARTIST, "sans-serif-light", s, 0.783f, 0.078f, ink);
        double done = progress(player);
        if (done < 0) return out;  // a live radio has no end
        float left = s * 0.092f, right = s * 0.895f, y = s * 0.88f, h = s * 0.013f;
        canvas.drawRect(left, y, right, y + h, paint(c.getColor(R.color.track)));
        canvas.drawRect(left, y, left + (float) ((right - left) * done), y + h, paint(ink));
        return out;
    }

    private static void text(Canvas canvas, MediaMetadata m, String key, String font, int s, float base, float size, int color) {
        String text = m == null ? null : m.getString(key);
        if (text == null) return;
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        p.setTypeface(Typeface.create(font, Typeface.NORMAL));
        p.setTextSize(s * size);
        p.setColor(color);
        CharSequence fit = TextUtils.ellipsize(text, p, s * 0.8f, TextUtils.TruncateAt.END);
        canvas.drawText(fit, 0, fit.length(), s * 0.092f, s * base, p);
    }

    // From 0 to 1, or -1 without a length. Players report a position now and then; it moves on by itself in between.
    private static double progress(MediaController player) {
        MediaMetadata m = player.getMetadata();
        PlaybackState s = player.getPlaybackState();
        long length = m == null ? 0 : m.getLong(MediaMetadata.METADATA_KEY_DURATION);
        if (length <= 0 || s == null) return -1;
        double at = s.getPosition() + (s.getState() == PlaybackState.STATE_PLAYING
                ? (SystemClock.elapsedRealtime() - s.getLastPositionUpdateTime()) * s.getPlaybackSpeed() : 0);
        return Math.max(0, Math.min(1, at / length));
    }

    // The app's round icon, top right.
    private static void app(Context c, Canvas canvas, int s, int circle, int note) {
        canvas.drawCircle(s * 0.835f, s * 0.165f, s * 0.0725f, paint(circle));
        icon(c, canvas, R.drawable.ic_note, s * 0.835f, s * 0.165f, s * 0.09f, note);
    }

    private static Bitmap idle(Context c, int s) {
        Bitmap out = plate(c, s);
        icon(c, new Canvas(out), R.drawable.nothing_note, s / 2f, s / 2f, s * 0.4f, c.getColor(R.color.ink));
        return out;
    }

    private static void icon(Context c, Canvas canvas, int id, float x, float y, float size, int color) {
        Drawable d = c.getDrawable(id).mutate();
        d.setTint(color);
        d.setBounds(Math.round(x - size / 2), Math.round(y - size / 2), Math.round(x + size / 2), Math.round(y + size / 2));
        d.draw(canvas);
    }

    // Two triangles, to the right for the next track.
    static void skip(Canvas canvas, float x, float y, float size, boolean next, Paint p) {
        Path path = new Path();
        float w = next ? size / 2 : -size / 2, h = size * 0.31f;
        for (float from : new float[] {x - w, x}) {
            path.moveTo(from, y - h);
            path.lineTo(from + w, y);
            path.lineTo(from, y + h);
            path.close();
        }
        canvas.drawPath(path, p);
    }

    static Paint paint(int color) {
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(color);
        return p;
    }

    // art: null for bare glass.
    private static Bitmap glass(Context c, int side, float width, Bitmap art) {
        int[] cover = art == null ? null : new int[side * side];
        if (art != null) scaled(frame(art, 0), side).getPixels(cover, 0, side, 0, 0, side, side);
        SharedPreferences p = MusicWidget.prefs(c);
        WallpaperManager wallpaper = c.getSystemService(WallpaperManager.class);
        WallpaperColors colors = wallpaper.getWallpaperColors(WallpaperManager.FLAG_SYSTEM);  // free to read
        int tint = colors == null ? 0xFF808080 : colors.getPrimaryColor().toArgb();
        // Slow to make, and the same from one track to the next.
        String now = Arrays.asList(side, width, tint, p.getInt("clear", 100), p.getInt("page", 0), p.getFloat("left", 0), p.getFloat("top", 0),
                Wallpaper.readable(c), wallpaper.getWallpaperId(WallpaperManager.FLAG_SYSTEM), Wallpaper.screen(c)).toString();
        if (!now.equals(bareFor)) {
            int[] wall = wall(c, side, width);
            bare = Glass.bare(wall, tint, side, p.getInt("clear", 100) / 100.0);
            bareFor = wall == null && Wallpaper.readable(c) ? null : now;  // perhaps not ready yet
        }
        Bitmap out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        out.setPixels(Glass.print(cover, bare, tint, side), 0, side, 0, 0, side, side);
        return out;
    }

    private static int[] bare;
    private static String bareFor;

    // shortcut: one place for all the widgets, the one Touch saw last. Keep one per widget if someone wants two in glass.
    private static int[] wall(Context c, int side, float width) {
        SharedPreferences p = MusicWidget.prefs(c);  // not seen yet: about where launchers put a first widget
        return Wallpaper.behind(c, p.getInt("page", 0), p.getFloat("left", 0.05f), p.getFloat("top", 0.12f), width, side, Glass.margin(side));
    }

    // The middle square of a picture, with rounded corners (a share of the side).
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

    // Always a new, mutable picture.
    private static Bitmap scaled(Bitmap b, int side) {
        Bitmap out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        new Canvas(out).drawBitmap(b, null, new RectF(0, 0, side, side), new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG));
        return out;
    }

    // No picture: a music note on a dark gradient.
    private static Bitmap placeholder(Context c) {
        Bitmap b = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(b);
        Paint shade = new Paint();
        shade.setShader(new LinearGradient(0, 0, 0, 600, 0xFF3A3A3C, 0xFF1C1C1E, Shader.TileMode.CLAMP));
        canvas.drawPaint(shade);
        icon(c, canvas, R.drawable.ic_note, 300, 300, 200, 0xFFFFFFFF);
        return b;
    }

    private static final LruCache<String, Bitmap> covers = new LruCache<>(8);
    private static Bitmap last;
    private static String coming;  // the track without its cover, since when
    private static long since;
    static volatile boolean loading;

    // Apple Music tells the title first and the cover about half a second later. Until then: the one already seen for that
    // album, or the last one out of focus.
    private static Bitmap cover(MediaMetadata m) {
        String album = m == null ? null : m.getString(MediaMetadata.METADATA_KEY_ALBUM);
        String key = m == null ? "" : (album != null ? album : m.getString(MediaMetadata.METADATA_KEY_TITLE)) + "/" + m.getString(MediaMetadata.METADATA_KEY_ARTIST);
        Bitmap found = covers.get(key);
        if (m != null) for (String from : new String[] {MediaMetadata.METADATA_KEY_DISPLAY_ICON, MediaMetadata.METADATA_KEY_ART,
                MediaMetadata.METADATA_KEY_ALBUM_ART}) {
            Bitmap b = m.getBitmap(from);
            if (b != null) found = b;
        }
        if (found != null) {
            if (found != covers.get(key)) covers.put(key, found = scaled(frame(found.copy(Bitmap.Config.ARGB_8888, false), 0), 640));
            loading = false;
            coming = null;
            return last = found;
        }
        if (!key.equals(coming)) since = SystemClock.elapsedRealtime();
        coming = key;
        loading = last != null && SystemClock.elapsedRealtime() - since < WAIT;
        return loading ? blurred(last) : null;
    }

    private static Bitmap blurred(Bitmap b) {
        int side = 40;
        Bitmap small = scaled(scaled(b, 160), side);
        int[] px = new int[side * side];
        small.getPixels(px, 0, side, 0, 0, side, side);
        small.setPixels(Glass.blur(Glass.blur(px, side, 3), side, 3), 0, side, 0, 0, side, side);
        return scaled(small, 640);
    }
}
