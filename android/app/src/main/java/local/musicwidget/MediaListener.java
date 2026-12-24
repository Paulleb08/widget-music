package local.musicwidget;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.WallpaperManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.res.Configuration;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import java.util.Arrays;
import java.util.List;

// Android only shares the players' sessions with an app that has notification access:
// this service gets it, follows Apple Music's session and redraws the widget when it changes.
public class MediaListener extends NotificationListenerService
        implements MediaSessionManager.OnActiveSessionsChangedListener {
    static final int PREVIOUS = 0, TOGGLE = 1, NEXT = 2;
    private static final String[] NAMES = {"(?i).*(prev|préc).*", "(?i)(pause|play|lire|lecture|reprendre|mettre en pause)\\b.*", "(?i).*(next|suivant).*"};
    private static MediaListener on;
    private static int waiting = -1;  // pressed while this service was not running, or the notification not up to date
    private static long toggled;      // when, until the notification follows
    private static long asked;
    private static StatusBarNotification buttons;  // Apple Music's notification: asking Android for it takes a while
    private MediaController followed;
    private boolean playing;

    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata metadata) { MusicWidget.later(MediaListener.this); }
        // Also called for every position update: only play and pause change the widget.
        @Override public void onPlaybackStateChanged(PlaybackState state) {
            if (MusicWidget.playing(followed) == playing) return;
            follow(followed);
        }
        @Override public void onSessionDestroyed() { follow(null); }
    };

    // While the music plays, the progress bar of Nothing's second page moves.
    private final Handler clock = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!playing) return;
            if (MusicWidget.info(MediaListener.this) && getSystemService(PowerManager.class).isInteractive()) MusicWidget.later(MediaListener.this);
            clock.postDelayed(this, 5000);
        }
    };

    private final WallpaperManager.OnColorsChangedListener wallpaper = (colors, which) -> {
        if (!"glass".equals(MusicWidget.style(this))) return;
        MusicWidget.later(this);
        clock.postDelayed(() -> MusicWidget.later(this), 4000);  // Android may still be saving the new one
    };

    static boolean granted(Context c) {
        return c.getSystemService(NotificationManager.class)
                .isNotificationListenerAccessGranted(new ComponentName(c, MediaListener.class));
    }

    // Apple Music's session, asked from Android each time: phones often kill this app in the background,
    // and a session kept in memory would be lost with it.
    static MediaController player(Context c) {
        if (!granted(c)) return null;
        for (MediaController m : c.getSystemService(MediaSessionManager.class)
                .getActiveSessions(new ComponentName(c, MediaListener.class))) {
            if (MusicWidget.APPLE_MUSIC.equals(m.getPackageName())) return m;
        }
        return null;
    }

    // Apple Music ignores the commands other apps give its session, but not its own notification's buttons.
    static void press(Context c, int what) {
        wake(c);
        if (on != null) {
            send(c, what);
            return;
        }
        waiting = what;  // sent when Android has started this service again
        new Handler(Looper.getMainLooper()).postDelayed(() -> { if (waiting >= 0) send(c, waiting); }, 3000);
    }

    private static void send(Context c, int what) {
        long since = SystemClock.elapsedRealtime() - toggled;
        if (what == TOGGLE && toggled != 0 && since < 1000) {  // its button still says "pause" after a pause
            waiting = waiting == TOGGLE ? -1 : TOGGLE;  // twice more changes nothing
            new Handler(Looper.getMainLooper()).postDelayed(MediaListener::late, 1000 - since);
            return;
        }
        waiting = -1;
        StatusBarNotification[] all = on == null ? null : buttons != null ? new StatusBarNotification[] {buttons} : on.getActiveNotifications();
        if (all != null) for (StatusBarNotification n : all) {
            Notification.Action[] actions = n.getNotification().actions;
            if (!MusicWidget.APPLE_MUSIC.equals(n.getPackageName()) || actions == null) continue;
            String[] titles = new String[actions.length];
            for (int i = 0; i < titles.length; i++) titles[i] = String.valueOf(actions[i].title);
            int button = button(titles, n.getNotification().extras.getIntArray(Notification.EXTRA_COMPACT_ACTIONS), what);
            Log.i("MusicWidget", "button " + button + " of " + Arrays.toString(titles));
            if (button < 0 || actions[button].actionIntent == null) continue;
            try {
                actions[button].actionIntent.send();
                if (what == TOGGLE) toggled = SystemClock.elapsedRealtime();
                return;
            } catch (PendingIntent.CanceledException e) {
                Log.w("MusicWidget", "button gone", e);
                if (n == buttons) {
                    buttons = null;
                    send(c, what);
                    return;
                }
            }
        }
        // No such button: a session that does listen, or else Apple Music itself.
        MediaController player = player(c);
        if (player == null) return;
        MediaController.TransportControls to = player.getTransportControls();
        if (what == NEXT) to.skipToNext();
        else if (what == PREVIOUS) to.skipToPrevious();
        else if (MusicWidget.playing(player)) to.pause();
        else {
            to.play();
            new Handler(Looper.getMainLooper()).postDelayed(() -> { if (!MusicWidget.playing(player(c))) Tap.open(c); }, 1500);
        }
    }

    // Which of the notification's buttons, by its name, or else by its place: previous, pause, next. -1: none.
    static int button(String[] titles, int[] compact, int what) {
        for (int i = 0; i < titles.length; i++) if (titles[i].matches(NAMES[what])) return i;
        if (compact != null && compact.length == 3 && compact[what] < titles.length) return compact[what];
        return titles.length == 3 ? what : -1;
    }

    // Asks Android to start this service again if it was killed, or the widget would stop following the music.
    static void wake(Context c) {
        if (on != null || !granted(c) || asked != 0 && SystemClock.elapsedRealtime() - asked < 30000) return;
        asked = SystemClock.elapsedRealtime();
        requestRebind(new ComponentName(c, MediaListener.class));
    }

    @Override
    public void onListenerConnected() {
        on = this;
        MediaSessionManager sessions = getSystemService(MediaSessionManager.class);
        ComponentName me = new ComponentName(this, MediaListener.class);
        sessions.addOnActiveSessionsChangedListener(this, me);
        getSystemService(WallpaperManager.class).addOnColorsChangedListener(wallpaper, clock);
        follow(player(this));
        late();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification n) {
        if (!MusicWidget.APPLE_MUSIC.equals(n.getPackageName())) return;
        if (n.getNotification().extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) buttons = n;
        toggled = 0;
        late();
        // A second way to know: the session may have been missing when this service started.
        if (followed == null) follow(player(this));
        else MusicWidget.later(this);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification n) {
        if (buttons != null && buttons.getKey().equals(n.getKey())) buttons = null;
    }

    private static void late() {
        if (on == null || waiting < 0) return;
        int what = waiting;
        waiting = -1;
        send(on, what);
    }

    @Override
    public void onListenerDisconnected() {
        on = null;
        buttons = null;
        getSystemService(WallpaperManager.class).removeOnColorsChangedListener(wallpaper);
        getSystemService(MediaSessionManager.class).removeOnActiveSessionsChangedListener(this);
        follow(null);
    }

    @Override
    public void onConfigurationChanged(Configuration now) {
        MusicWidget.later(this);  // dark mode
    }

    @Override
    public void onActiveSessionsChanged(List<MediaController> controllers) {
        follow(player(this));
    }

    private void follow(MediaController next) {
        if (followed != null) followed.unregisterCallback(callback);
        followed = next;
        playing = MusicWidget.playing(next);
        if (next != null) next.registerCallback(callback);
        MusicWidget.later(this);
        clock.removeCallbacks(tick);
        clock.postDelayed(tick, 5000);
    }
}
