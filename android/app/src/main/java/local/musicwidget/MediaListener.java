package local.musicwidget;

import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.service.notification.NotificationListenerService;
import java.util.List;

// Android only shares the players' sessions with an app that has notification access:
// this service gets it, follows Apple Music's session and redraws the widget when it changes.
public class MediaListener extends NotificationListenerService
        implements MediaSessionManager.OnActiveSessionsChangedListener {
    static volatile MediaController player;  // Apple Music's session, while it has one

    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata metadata) { MusicWidget.refresh(MediaListener.this); }
        @Override public void onPlaybackStateChanged(PlaybackState state) { MusicWidget.refresh(MediaListener.this); }
        @Override public void onSessionDestroyed() { follow(null); }
    };

    static boolean granted(Context c) {
        return c.getSystemService(NotificationManager.class)
                .isNotificationListenerAccessGranted(new ComponentName(c, MediaListener.class));
    }

    @Override
    public void onListenerConnected() {
        MediaSessionManager sessions = getSystemService(MediaSessionManager.class);
        ComponentName me = new ComponentName(this, MediaListener.class);
        sessions.addOnActiveSessionsChangedListener(this, me);
        onActiveSessionsChanged(sessions.getActiveSessions(me));
    }

    @Override
    public void onListenerDisconnected() {
        getSystemService(MediaSessionManager.class).removeOnActiveSessionsChangedListener(this);
        follow(null);
    }

    @Override
    public void onActiveSessionsChanged(List<MediaController> controllers) {
        MediaController found = null;
        if (controllers != null) {
            for (MediaController c : controllers) {
                if (MusicWidget.APPLE_MUSIC.equals(c.getPackageName())) { found = c; break; }
            }
        }
        follow(found);
    }

    private void follow(MediaController next) {
        if (player != null) player.unregisterCallback(callback);
        player = next;
        if (next != null) next.registerCallback(callback);
        MusicWidget.refresh(this);
    }
}
