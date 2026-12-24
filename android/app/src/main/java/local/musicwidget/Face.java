package local.musicwidget;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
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

// Everything the widget shows, as pictures: the launcher and Touch then draw exactly the same thing.
// Sizes are shares of the side, measured on photos of Nothing's own media widget.
final class Face {
    static final float CORNER = 0.14f;
    // Nothing's equalizer while playing: how many dots in each of the four columns. Paused, a single row.
    static final int[][] BEATS = {{2, 4, 3, 1}, {3, 2, 4, 2}, {1, 3, 2, 4}, {4, 1, 3, 2}, {2, 3, 1, 3}};
    static final float BEAT_AT = 0.04f, BEAT_SIZE = 0.2f;  // its square, from the bottom left corner

    static Bitmap draw(Context c, int side, float width, MediaController player, boolean info) {
        Bitmap cover = player == null ? null : cover(player.getMetadata());
        String style = MusicWidget.style(c);
        if (style.equals("nothing")) {
            return player == null ? idle(c, side) : info ? info(c, side, player, cover) : full(c, side, player, cover);
        }
        boolean glass = style.equals("glass");
        Bitmap art = cover == null ? placeholder(c, glass) : cover;
        Bitmap out = glass ? glass(c, side, width, art, cover == null ? 1 : MusicWidget.prefs(c).getInt("transparency", 50) / 100.0)
                : scaled(frame(art, CORNER), side);
        if (player == null || MusicWidget.playing(player)) return out;
        Canvas canvas = new Canvas(out);
        canvas.drawColor(0x59000000, android.graphics.PorterDuff.Mode.SRC_ATOP);
        icon(c, canvas, R.drawable.nothing_play, side / 2f, side / 2f, side * 0.36f, 0xFFFFFFFF);
        return out;
    }

    // What a dragged face uncovers. null: a glass that lets the real wallpaper through hides nothing.
    static Bitmap behind(Context c, int side, float width) {
        if (!"glass".equals(MusicWidget.style(c))) return plate(c, side);
        if (wall(c, side, width) == null) return null;
        Bitmap none = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        none.eraseColor(0xFF000000);
        return glass(c, side, width, none, 1);
    }

    private static Bitmap plate(Context c, int side) {
        Bitmap out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        Paint p = paint(c.getColor(R.color.plate));
        new Canvas(out).drawRoundRect(new RectF(0, 0, side, side), side * CORNER, side * CORNER, p);
        return out;
    }

    // The cover edge to edge.
    private static Bitmap full(Context c, int s, MediaController player, Bitmap cover) {
        Bitmap out = scaled(frame(cover == null ? placeholder(c, false) : cover, CORNER), s);
        Canvas canvas = new Canvas(out);
        app(c, canvas, s, 0xFF1A1A1A, 0xFFFFFFFF);
        canvas.translate(s * BEAT_AT, s * (1 - BEAT_AT - BEAT_SIZE));
        if (!MusicWidget.playing(player)) dots(canvas, s, new int[] {1, 1, 1, 1});  // playing, MusicWidget animates them
        return out;
    }

    static Bitmap beat(int side, int[] heights) {
        int size = Math.max(1, Math.round(side * BEAT_SIZE));
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        dots(new Canvas(out), side, heights);
        return out;
    }

    private static void dots(Canvas canvas, int s, int[] heights) {
        Paint p = paint(0xFFFFFFFF);
        p.setShadowLayer(s * 0.012f, 0, 0, 0x80000000);  // white dots on a white cover
        for (int i = 0; i < heights.length; i++) for (int k = 0; k < heights[i]; k++) {
            canvas.drawCircle(s * (0.037f + 0.036f * i), s * (0.154f - 0.036f * k), s * 0.0125f, p);
        }
    }

    // Small cover, title, artist, progress.
    private static Bitmap info(Context c, int s, MediaController player, Bitmap cover) {
        Bitmap out = plate(c, s);
        Canvas canvas = new Canvas(out);
        int ink = c.getColor(R.color.ink);
        canvas.drawBitmap(scaled(frame(cover == null ? placeholder(c, false) : cover, 0.05f), Math.round(s * 0.39f)), s * 0.092f, s * 0.092f, null);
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

    private static Bitmap glass(Context c, int side, float width, Bitmap art, double transparency) {
        int[] cover = new int[side * side];
        scaled(frame(art, 0), side).getPixels(cover, 0, side, 0, 0, side, side);
        Bitmap out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        out.setPixels(Glass.render(cover, wall(c, side, width), side, transparency), 0, side, 0, 0, side, side);
        return out;
    }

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

    // No picture: a music note, on a dark gradient, alone for Liquid Glass.
    private static Bitmap placeholder(Context c, boolean glass) {
        Bitmap b = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(b);
        if (!glass) {
            Paint shade = new Paint();
            shade.setShader(new LinearGradient(0, 0, 0, 600, 0xFF3A3A3C, 0xFF1C1C1E, Shader.TileMode.CLAMP));
            canvas.drawPaint(shade);
        }
        icon(c, canvas, R.drawable.ic_note, 300, 300, 200, 0xFFFFFFFF);
        return b;
    }

    private static Bitmap cover(MediaMetadata m) {
        if (m == null) return null;
        for (String key : new String[] {MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART,
                MediaMetadata.METADATA_KEY_DISPLAY_ICON}) {
            Bitmap b = m.getBitmap(key);
            if (b != null) return b.copy(Bitmap.Config.ARGB_8888, false);
        }
        return null;
    }
}
