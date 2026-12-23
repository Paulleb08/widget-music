package local.musicwidget;

import android.app.PendingIntent;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Rect;
import android.media.session.MediaController;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.View;
import android.widget.RemoteViews;
import java.io.FileNotFoundException;
import java.util.List;

// Left or right on the widget: the next or previous track, as on Nothing phones.
// Android tells a widget about taps only. So an invisible StackView, whose cards slide up and down, lies over the
// widget a quarter turn round: a sideways swipe turns a card. Each card has a picture to fetch from here, and the
// StackView keeps cards c-1 to c+3 loaded, c being the current one. Every update of the widget goes back to card 10,
// which loads 9 to 13, and a new StackView starts on card 0, which loads 19 to 3: only swipes load 14 to 17
// (forward) and 5 to 8 (back).
public class Swipe extends ContentProvider {
    private static final int CARDS = 20, FIRST = 10;
    // The StackView's size in widgets, which layout/swipe.xml scales by 1/4 and 5 to cover the widget: along its
    // length a finger moves four times as far for it as for the launcher, so it claims the swipe before the launcher
    // turns the page. Narrow, because Android draws pictures of the cards' full size.
    private static final float LENGTH = 5, WIDTH = 0.25f;
    private String last;  // the last card counted, and when
    private long lastTime;

    // Puts fresh cards on the widget, back on the first one. side: in dp. tap: what a tap on the widget does.
    static void attach(Context c, RemoteViews v, int id, int side, PendingIntent tap) {
        SharedPreferences p = MusicWidget.prefs(c);
        int stack = p.getInt("stack" + id, 0) + 1;
        p.edit().putInt("stack" + id, stack).apply();
        RemoteViews.RemoteCollectionItems.Builder cards = new RemoteViews.RemoteCollectionItems.Builder();
        for (int i = 0; i < CARDS; i++) {
            RemoteViews card = new RemoteViews(c.getPackageName(), R.layout.swipe_card);
            card.setImageViewUri(R.id.swipe_picture, Uri.parse("content://local.musicwidget.swipe/" + id + "/" + stack + "/" + i));
            card.setOnClickFillInIntent(R.id.swipe_card, new Intent().putExtra("card", true));
            cards.addItem(i, card);
        }
        v.setViewVisibility(R.id.swipe, View.VISIBLE);
        v.setViewLayoutWidth(R.id.swipe, side * WIDTH, TypedValue.COMPLEX_UNIT_DIP);
        v.setViewLayoutHeight(R.id.swipe, side * LENGTH, TypedValue.COMPLEX_UNIT_DIP);
        v.setRemoteAdapter(R.id.swipe, cards.build());
        v.setDisplayedChild(R.id.swipe, FIRST);
        v.setPendingIntentTemplate(R.id.swipe, tap);
    }

    // Where the widget is on the screen, from the place of its tapped card: 9/10 of the StackView in size, turned
    // and scaled with it, its length being given as it was before.
    static Rect widget(Rect card) {
        int side = Math.round(card.height() / 0.9f / LENGTH);
        int left = card.left - side, top = card.top + side / 8;
        return new Rect(left, top, left + side, top + side);
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        List<String> path = uri.getPathSegments();
        if (path.size() == 3 && path.get(2).matches("[0-9]{1,2}")) loaded(path.get(0), path.get(1), Integer.parseInt(path.get(2)));
        throw new FileNotFoundException("nothing to show");  // the card stays invisible
    }

    private synchronized void loaded(String id, String stack, int card) {
        int turn = card >= FIRST + 4 && card < FIRST + 8 ? 1 : card <= FIRST - 2 && card > FIRST - 6 ? -1 : 0;
        Context c = getContext();
        SharedPreferences p = MusicWidget.prefs(c);
        if (turn == 0 || !stack.equals(String.valueOf(p.getInt("stack" + id, 0)))) return;
        // Android may ask twice for one picture.
        String key = id + "/" + stack + "/" + card;
        long now = SystemClock.uptimeMillis();
        if (key.equals(last) && now - lastTime < 400) return;
        last = key;
        lastTime = now;
        MediaController player = MediaListener.player(c);
        if (player == null) return;
        if (turn == 1) player.getTransportControls().skipToNext(); else player.getTransportControls().skipToPrevious();
        // A new track redraws the widget with fresh cards; the same track started again would not.
        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            if (stack.equals(String.valueOf(p.getInt("stack" + id, 0)))) MusicWidget.refresh(c);
        }, 1500);
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Cursor query(Uri u, String[] a, String b, String[] d, String e) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
