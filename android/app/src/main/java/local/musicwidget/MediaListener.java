package local.musicwidget;

import android.app.NotificationManager;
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
import java.util.List;

// Android only shares the players' sessions with an app that has notification access:
// this service gets it, follows Apple Music's session and redraws the widget when it changes.
public class MediaListener extends NotificationListenerService
        implements MediaSessionManager.OnActiveSessionsChangedListener {
    private static boolean connected;
    private static long asked;
    private MediaController followed;
    private boolean playing;

    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata metadata) { MusicWidget.refresh(MediaListener.this); }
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
            if (MusicWidget.info(MediaListener.this) && getSystemService(PowerManager.class).isInteractive()) MusicWidget.refresh(MediaListener.this);
            clock.postDelayed(this, 5000);
        }
    };

    private final WallpaperManager.OnColorsChangedListener wallpaper = (colors, which) -> {
        if (!"glass".equals(MusicWidget.style(this))) return;
        MusicWidget.refresh(this);
        clock.postDelayed(() -> MusicWidget.refresh(this), 4000);  // Android may still be saving the new one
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

    // Asks Android to start this service again if it was killed, or the widget would stop following the music.
    static void wake(Context c) {
        if (connected || !granted(c) || asked != 0 && SystemClock.elapsedRealtime() - asked < 30000) return;
        asked = SystemClock.elapsedRealtime();
        requestRebind(new ComponentName(c, MediaListener.class));
    }

    @Override
    public void onListenerConnected() {
        connected = true;
        MediaSessionManager sessions = getSystemService(MediaSessionManager.class);
        ComponentName me = new ComponentName(this, MediaListener.class);
        sessions.addOnActiveSessionsChangedListener(this, me);
        getSystemService(WallpaperManager.class).addOnColorsChangedListener(wallpaper, clock);
        follow(player(this));
    }

    @Override
    public void onListenerDisconnected() {
        connected = false;
        getSystemService(WallpaperManager.class).removeOnColorsChangedListener(wallpaper);
        getSystemService(MediaSessionManager.class).removeOnActiveSessionsChangedListener(this);
        follow(null);
    }

    @Override
    public void onConfigurationChanged(Configuration now) {
        MusicWidget.refresh(this);  // dark mode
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
        MusicWidget.refresh(this);
        clock.removeCallbacks(tick);
        clock.postDelayed(tick, 5000);
    }
}
