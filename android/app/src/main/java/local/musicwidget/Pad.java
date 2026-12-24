package local.musicwidget;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.AnimatedVectorDrawable;
import android.graphics.drawable.Drawable;
import android.media.session.MediaController;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;

// Lies over one widget, invisible until a finger moves: tap to pause or play, swipe left or right to change track,
// the cover following the finger, and up or down for Nothing's other page.
@SuppressLint("ViewConstructor")
class Pad extends View {
    private static final int NONE = 0, SIDEWAYS = 1, UPWARDS = 2, IGNORED = 3;

    final Rect place;
    private final Touch touch;
    private final Paint smooth = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path round = new Path();
    private final float slop, dp;
    private final Runnable hold = this::hold;
    private final Runnable late = this::late;
    private final Runnable leave = this::finish;
    private final AnimatedVectorDrawable dots;  // ready before the finger comes: slow to load

    private Bitmap face, behind, other;  // other: the other page
    private Bitmap from;                 // what face fades in over, mix from 0 to 1
    private float mix;
    private AnimatedVectorDrawable beats;  // the equalizer, on the cover page while the music plays
    private boolean info;                  // the face is the other page
    private boolean arriving;              // the next track's face, over nothing
    private boolean waiting;               // for the player to leave this track, after a swipe
    private ValueAnimator motion, fading;
    private MediaController player;
    private VelocityTracker speed;
    private float downX, downY, moved;  // moved: how far the face is from its place
    private int axis;
    private boolean down, held, drawing;
    private int gone;             // the side the face leaves by, -1 or 1
    private String track;

    Pad(Touch touch, Rect place) {
        super(touch);
        this.touch = touch;
        this.place = place;
        slop = ViewConfiguration.get(touch).getScaledTouchSlop();
        dp = getResources().getDisplayMetrics().density;
        dots = (AnimatedVectorDrawable) touch.getDrawable(R.drawable.beats);
        int size = Math.round(place.width() * Face.BEAT_SIZE), at = Math.round(place.width() * Face.BEAT_AT);
        dots.setBounds(at, place.height() - at - size, at + size, place.height() - at);
        dots.setCallback(this);
        round.addRoundRect(new RectF(0, 0, place.width(), place.height()),
                place.width() * Face.CORNER, place.width() * Face.CORNER, Path.Direction.CW);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);  // a screen reader uses the widget itself
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(place.width(), place.height(), place.left, place.top,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        p.setFitInsetsTypes(0);
        p.setTitle("MusicWidgetPad");
        touch.getSystemService(WindowManager.class).addView(this, p);
    }

    void remove() {
        removeCallbacks(hold);
        finish();
        touch.getSystemService(WindowManager.class).removeViewImmediate(this);
    }

    boolean busy() {
        return down || motion != null;
    }

    @Override
    @SuppressLint("ClickableViewAccessibility")
    public boolean onTouchEvent(MotionEvent e) {
        // The timer may run before the events of a quicker finger are read.
        if (held && e.getEventTime() - e.getDownTime() < ViewConfiguration.getLongPressTimeout()) held = false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                down = true;
                if (drawing) rest();  // a second swipe need not wait for the first one's animation
                held = false;
                axis = NONE;
                downX = e.getRawX();
                downY = e.getRawY();
                player = MediaListener.player(touch);
                speed = VelocityTracker.obtain();
                speed.addMovement(e);
                postDelayed(hold, ViewConfiguration.getLongPressTimeout());
                return true;
            case MotionEvent.ACTION_MOVE:
                if (down && !held) drag(e);
                return true;
            case MotionEvent.ACTION_UP:
                if (!down) return true;
                if (!held) drag(e);  // on a busy phone, the only event that tells how far the finger went
                if (axis == NONE && e.getEventTime() - e.getDownTime() >= ViewConfiguration.getLongPressTimeout()) held = true;  // or read too late
                end(e);
                if (held) finish();
                if (held) touch.press(e.getRawX(), e.getRawY());
                else if (axis == NONE) tap(e.getX() / getWidth(), e.getY() / getHeight());
                return true;
            case MotionEvent.ACTION_CANCEL:
                if (down) end(null);
                return true;
            default:
                return true;
        }
    }

    private void drag(MotionEvent e) {
        speed.addMovement(e);
        float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
        if (axis == NONE && Math.hypot(dx, dy) > slop) {
            removeCallbacks(hold);
            axis = player == null || MusicWidget.face == null ? IGNORED : Math.abs(dx) > Math.abs(dy) ? SIDEWAYS
                    : "nothing".equals(MusicWidget.style(touch)) ? UPWARDS : IGNORED;
            if (axis != IGNORED) start();
        }
        if (axis == SIDEWAYS || axis == UPWARDS) move(Math.max(-place.width(), Math.min(place.width(), axis == SIDEWAYS ? dx : dy)));
    }

    private void hold() {
        held = true;
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    }

    private void tap(float x, float y) {
        if (MusicWidget.info(touch) && player != null && x > 0.72f && y < 0.3f) Tap.open(touch);  // the app's icon
        else Tap.act(touch);
    }

    private void start() {
        face = waiting ? MusicWidget.soft : MusicWidget.face;
        behind = MusicWidget.behind;
        info = MusicWidget.info(touch);
        arriving = false;
        if (axis == UPWARDS) other = Face.draw(touch, face.getWidth(), place.width(), player, !info);
        beats = "nothing".equals(MusicWidget.style(touch)) && MusicWidget.playing(player) ? dots : null;
        if (beats != null) beats.start();
        drawing = true;
    }

    // Stops every movement, the face in its place.
    private void rest() {
        removeCallbacks(leave);
        if (motion != null) motion.cancel();
        ValueAnimator f = fading;
        fading = null;
        from = null;
        if (f != null) f.cancel();
        if (gone != 0) face = MusicWidget.soft;
        gone = 0;
        arriving = false;
        move(0);
    }

    private void move(float to) {
        moved = to;
        invalidate();
    }

    // up: null when Android took the finger away.
    private void end(MotionEvent up) {
        down = false;
        removeCallbacks(hold);
        speed.computeCurrentVelocity(1000);
        float v = axis == SIDEWAYS ? speed.getXVelocity() : speed.getYVelocity();
        speed.recycle();
        if (axis != SIDEWAYS && axis != UPWARDS) {
            if (drawing) changed();
            return;
        }
        // Far enough, or quick enough the same way.
        if (up != null && v == 0) v = moved * 1000 / Math.max(1, up.getEventTime() - up.getDownTime());  // too few events to tell
        boolean go = up != null && (Math.abs(moved) > place.width() * 0.3f || Math.abs(v) > 400 * dp && v * moved > 0);
        Log.i("MusicWidget", "swipe " + axis + " by " + moved + " at " + v + ": " + go
                + (up == null ? "" : ", felt after " + (SystemClock.uptimeMillis() - up.getEventTime()) + " ms"));
        int to = moved < 0 ? -1 : 1;
        // Leaves as fast as the finger did.
        long out = (long) Math.max(70, Math.min(160, (place.width() - Math.abs(moved)) * 1000 / Math.max(1, Math.abs(v))));
        if (!go) slide(0, 200, this::changed);
        else if (axis == UPWARDS) {
            slide(to * place.width(), out, () -> {
                MusicWidget.prefs(touch).edit().putBoolean("info", !info).apply();
                MusicWidget.later(touch);
                face = other;
                info = !info;
                axis = NONE;
                move(0);
                stay(450);
            });
        } else {
            track = MusicWidget.track;
            waiting = true;
            gone = to;
            slide(to * place.width(), out, this::arrive);
            removeCallbacks(late);
            postDelayed(late, to < 0 ? Face.WAIT : 1500);  // "previous" often is the same track again, from its start
            MediaListener.press(touch, to < 0 ? MediaListener.NEXT : MediaListener.PREVIOUS);
            Tap.later(touch);
        }
    }

    // The next track's face comes in by the other side at once, out of focus until the player tells which it is.
    private void arrive() {
        if (track.equals(MusicWidget.track)) face = MusicWidget.soft;
        else face = MusicWidget.face;
        arriving = behind != null;
        moved = (arriving ? -gone : gone) * place.width();
        gone = 0;
        slide(0, 240, this::changed);
    }

    // The widget has been redrawn, or the face is back in its place: fades to what the widget shows now.
    void changed() {
        if (!drawing || down || motion != null || fading != null) return;  // called again at the end
        if (waiting && track.equals(MusicWidget.track)) return;  // see late
        waiting = false;
        removeCallbacks(late);
        if (face != MusicWidget.face) {
            from = face;
            face = MusicWidget.face;
            info = MusicWidget.info(touch);
            ValueAnimator a = fading = ValueAnimator.ofFloat(0, 1).setDuration(220);
            a.addUpdateListener(x -> { mix = (float) x.getAnimatedValue(); invalidate(); });
            a.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator x) {
                    if (fading != a) return;
                    fading = null;
                    from = null;
                    invalidate();
                    if (face != MusicWidget.face) changed();
                }
            });
            mix = 0;
            a.start();
        }
        stay(Face.loading ? Face.WAIT + 500 : 450);
    }

    // The player kept its track.
    private void late() {
        waiting = false;
        changed();
    }

    // The launcher takes a moment to show the new picture: stays over it until then.
    private void stay(int ms) {
        removeCallbacks(leave);
        postDelayed(leave, ms);
    }

    private void finish() {
        rest();
        removeCallbacks(late);
        waiting = drawing = false;
        face = behind = other = from = null;
        beats = null;
        dots.stop();
    }

    private void slide(float to, long ms, Runnable then) {
        ValueAnimator a = motion = ValueAnimator.ofFloat(moved, to).setDuration(ms);
        a.setInterpolator(new DecelerateInterpolator(to == 0 ? 2 : 1));
        a.addUpdateListener(x -> { if (!down) move((float) x.getAnimatedValue()); });
        a.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(Animator x) { cancelled = true; }
            @Override public void onAnimationEnd(Animator x) {
                if (motion == a) motion = null;
                if (!cancelled) then.run();
            }
        });
        a.start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (!drawing || face == null) return;
        float w = getWidth(), h = getHeight(), far = Math.min(1, Math.abs(moved) / (w * 0.3f));
        canvas.clipPath(round);
        if (axis == UPWARDS) {
            picture(canvas, face, 0, moved);
            float rest = moved < 0 ? moved + h : moved - h;
            picture(canvas, other, 0, rest);
            beats(canvas, 0, info ? rest : moved);
            return;
        }
        boolean next = gone != 0 ? gone < 0 : moved < 0;
        Paint ink = Face.paint(behind == null || "glass".equals(MusicWidget.style(touch)) ? 0xFFFFFFFF : touch.getColor(R.color.ink));
        ink.setAlpha(arriving ? 0 : Math.round(255 * far));
        if (behind == null) {  // a see-through glass: the widget below shows anyway
            Face.skip(canvas, w / 2, h / 2, w * 0.2f, next, ink);
            return;
        }
        picture(canvas, behind, 0, 0);
        Face.skip(canvas, next ? w + moved / 2 : moved / 2, h / 2, w * 0.133f, next, ink);
        if (from != null) picture(canvas, from, moved, 0);
        if (from != null) smooth.setAlpha(Math.round(255 * mix));
        picture(canvas, face, moved, 0);
        smooth.setAlpha(255);
        if (!info) beats(canvas, moved, 0);
    }

    @Override
    protected boolean verifyDrawable(Drawable d) {
        return d == beats || super.verifyDrawable(d);
    }

    private void beats(Canvas canvas, float x, float y) {
        if (beats == null) return;
        canvas.save();
        canvas.translate(x, y);
        beats.draw(canvas);
        canvas.restore();
    }

    private void picture(Canvas canvas, Bitmap b, float x, float y) {
        canvas.drawBitmap(b, null, new RectF(x, y, x + getWidth(), y + getHeight()), smooth);
    }
}
