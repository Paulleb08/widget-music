package local.fakemusic;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.WallpaperManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import java.io.IOException;

// A player with three tracks, each with a cover of one plain color: red, blue, green. Like Apple Music, it ignores what
// other apps ask of its session, only answers to its notification's buttons, and tells a new track late: its title, then its cover.
public class FakeMusic extends Service {
    private static final int[] COVERS = {0xFFE53935, 0xFF1E88E5, 0xFF43A047};
    private MediaSession session;
    private int track, slow = 1;
    private final Handler late = new Handler(Looper.getMainLooper());

    @Override
    public void onCreate() {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("music", "Music", NotificationManager.IMPORTANCE_LOW));
        session = new MediaSession(this, "fake");
        session.setActive(true);
        tell(0, true);
        state(PlaybackState.STATE_PLAYING);
    }

    // --es do play, pause, next or previous. --ei slow 3: takes 3 times longer to tell a new track. --es wallpaper 1080x2400 --ef x 0.3 --ef y 0.2: a wallpaper of that size, red right of x and green below y.
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null) slow = intent.getIntExtra("slow", slow);
        String to = intent == null ? null : intent.getStringExtra("do");
        if (to != null) switch (to) {
            case "next": play((track + 1) % 3); break;
            case "previous": play((track + 2) % 3); break;
            default: state(to.equals("play") ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED);
        }
        String size = intent == null ? null : intent.getStringExtra("wallpaper");
        if (size != null) {
            int w = Integer.parseInt(size.split("x")[0]), h = Integer.parseInt(size.split("x")[1]);
            float x = intent.getFloatExtra("x", 0), y = intent.getFloatExtra("y", 0);
            int[] px = new int[w * h];
            for (int i = 0; i < px.length; i++) px[i] = Color.rgb(i % w < x * w ? 40 : 220, i / w < y * h ? 40 : 220, 128);
            try {
                getSystemService(WallpaperManager.class).setBitmap(Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888));
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        }
        return START_STICKY;
    }

    private void play(int n) {
        track = n;
        late.removeCallbacksAndMessages(null);
        late.postDelayed(() -> tell(n, false), 500 * slow);
        late.postDelayed(() -> tell(n, true), 1100 * slow);
        state(PlaybackState.STATE_PLAYING);
    }

    private void tell(int n, boolean all) {
        Bitmap cover = Bitmap.createBitmap(900, 900, Bitmap.Config.ARGB_8888);
        cover.eraseColor(COVERS[n]);
        session.setMetadata(new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, "Track " + (n + 1))
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Artist")
                .putLong(MediaMetadata.METADATA_KEY_DURATION, 60000)
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, all ? cover : null).build());
    }

    private void state(int s) {
        session.setPlaybackState(new PlaybackState.Builder().setState(s, 20000, 1)
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
                        | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS).build());
        boolean playing = s == PlaybackState.STATE_PLAYING;
        startForeground(1, new Notification.Builder(this, "music")
                .setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("Fake Music")
                .addAction(button("Favori", "none"))
                .addAction(button("Titre précédent", "previous"))
                .addAction(button(playing ? "Pause" : "Lecture", playing ? "pause" : "play"))
                .addAction(button("Titre suivant", "next"))
                .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(1, 2, 3))
                .build());
    }

    private Notification.Action button(String title, String does) {
        return new Notification.Action.Builder(null, title, PendingIntent.getService(this, does.hashCode(),
                new Intent(this, FakeMusic.class).putExtra("do", does), PendingIntent.FLAG_IMMUTABLE)).build();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
