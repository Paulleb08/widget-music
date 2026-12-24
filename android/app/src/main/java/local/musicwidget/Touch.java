package local.musicwidget;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// Android tells a widget about taps only, and launchers keep the swipes. So this puts a Pad over each widget on the
// Home Screen, which feels the finger. It looks at the Home Screen only, for our own widget only.
public class Touch extends AccessibilityService {
    private static Touch on;

    private final Handler main = new Handler(Looper.getMainLooper());
    private HandlerThread thread;
    private Handler handler;  // on that thread
    private final Runnable look = this::look;
    private final List<Pad> pads = new ArrayList<>();
    private final Set<String> homes = new HashSet<>();
    private final List<AccessibilityNodeInfo> cards = new ArrayList<>();  // our widgets on the Home Screen
    private List<Rect> before = new ArrayList<>();
    private boolean home;
    private int rest;       // the widget's usual width: smaller, the launcher is arranging its pages
    private volatile long next;  // when look runs again
    private long off;  // no pads before this time

    private final BroadcastReceiver wake = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { soon(200); }
    };

    static boolean enabled(Context c) {
        String all = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (all == null) return false;
        ComponentName me = new ComponentName(c, Touch.class);
        for (String one : all.split(":")) if (me.equals(ComponentName.unflattenFromString(one))) return true;
        return false;
    }

    static void changed() {
        if (on != null) for (Pad p : on.pads) p.changed();
    }

    static void resized() {
        if (on == null) return;
        on.rest = 0;
        on.handler.post(on.cards::clear);
        if (SystemClock.uptimeMillis() < on.off) on.off = SystemClock.uptimeMillis() + 6000;  // still arranging
        on.soon(300);
    }

    @Override
    protected void onServiceConnected() {
        on = this;
        thread = new HandlerThread("look");
        thread.start();
        handler = new Handler(thread.getLooper());
        for (ResolveInfo r : getPackageManager().queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)) homes.add(r.activityInfo.packageName);
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        registerReceiver(wake, f);
        soon(0);
    }

    @Override
    public boolean onUnbind(Intent intent) {
        on = null;
        thread.quit();
        main.removeCallbacksAndMessages(null);
        show(new ArrayList<>());
        unregisterReceiver(wake);
        return false;
    }

    @Override public void onInterrupt() {}

    @Override
    public void onConfigurationChanged(Configuration now) {
        show(new ArrayList<>());
        resized();
        MusicWidget.refresh(this);  // also when dark mode comes or goes
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        int type = e.getEventType();
        boolean window = type == AccessibilityEvent.TYPE_WINDOWS_CHANGED || type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;
        if (window || e.getPackageName() != null && homes.contains(e.getPackageName().toString())) {
            soon(type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ? 250 : 100);  // the equalizer alone changes 4 times a second
        }
    }

    private void soon(int ms) {
        long at = SystemClock.uptimeMillis() + ms;
        if (next > SystemClock.uptimeMillis() && next <= at) return;  // already planned
        next = at;
        handler.removeCallbacks(look);
        handler.postAtTime(look, at);
    }

    // On its own thread: a busy launcher answers late, and the finger must not wait for it.
    private void look() {
        next = 0;
        List<Rect> seen = new ArrayList<>();
        boolean front = getSystemService(PowerManager.class).isInteractive() && find(seen);
        main.post(() -> { if (on == this) looked(front, seen); });
    }

    private void looked(boolean front, List<Rect> seen) {
        if (front && !home) {  // back on the Home Screen: catch up, whatever the phone stopped meanwhile
            MediaListener.wake(this);
            MusicWidget.refresh(this);
        }
        home = front;
        List<Rect> still = new ArrayList<>(seen);
        still.retainAll(before);
        for (Rect r : still) rest = Math.max(rest, r.width());
        still.removeIf(r -> r.width() < rest * 0.97f);
        // Gone only when missing twice in a row: between two windows, Android sometimes tells of none.
        boolean unsure = false;
        for (Pad p : pads) if (!seen.contains(p.place) && before.contains(p.place)) {
            still.add(p.place);
            unsure = true;
        }
        before = seen;
        if (SystemClock.uptimeMillis() < off) still.clear();
        show(still);
        if (!still.isEmpty()) MusicWidget.placed(this, still.get(0));
        if (unsure || still.size() < seen.size()) soon(150);
        else if (home) soon(1000);  // some launchers tell nothing when they move
    }

    // Whether the Home Screen is in front, and our widgets fully visible on it.
    private boolean find(List<Rect> seen) {
        Point screen = Wallpaper.screen(this);
        boolean front = false;
        for (AccessibilityWindowInfo w : getWindows()) {
            if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION || !w.isFocused()) continue;
            AccessibilityNodeInfo root = w.getRoot();
            if (root == null || root.getPackageName() == null || !homes.contains(root.getPackageName().toString())) continue;
            front = true;
            cards.removeIf(card -> !card.refresh());
            if (cards.isEmpty()) walk(root);
            for (AccessibilityNodeInfo card : cards) {
                Rect r = new Rect();
                card.getBoundsInScreen(r);
                if (card.isVisibleToUser() && !r.isEmpty() && Math.abs(r.width() - r.height()) <= 0.04f * r.width()
                        && new Rect(0, 0, screen.x, screen.y).contains(r)) seen.add(r);
            }
        }
        if (!front) cards.clear();
        return front;
    }

    // Android's own searches by name or by text never look inside a widget.
    private void walk(AccessibilityNodeInfo node) {
        if ("local.musicwidget:id/card".equals(node.getViewIdResourceName())) {
            cards.add(node);
            return;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) walk(child);
        }
    }

    private void show(List<Rect> places) {
        for (Pad p : new ArrayList<>(pads)) {
            if (!places.contains(p.place) && !p.busy()) {
                Log.i("MusicWidget", "touch area off " + p.place);
                p.remove();
                pads.remove(p);
            }
        }
        for (Rect r : places) {
            if (pads.stream().anyMatch(p -> Rect.intersects(p.place, r))) continue;
            Log.i("MusicWidget", "touch area on " + r);
            pads.add(new Pad(this, r));
        }
    }

    // A long press is for the launcher, to move or remove the widget: steps aside and presses again in its place.
    void press(float x, float y) {
        off = SystemClock.uptimeMillis() + 10000;
        show(new ArrayList<>());
        Path at = new Path();
        at.moveTo(x, y);
        main.postDelayed(() -> dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(at, 0, 900)).build(), null, null), 150);
        soon(10100);
    }
}
