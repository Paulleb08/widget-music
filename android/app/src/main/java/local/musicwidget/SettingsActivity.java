package local.musicwidget;

import android.Manifest;
import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.SeekBar;
import android.widget.TextView;

// The app: a live preview of the widget, a button that puts it on the Home Screen, access to Apple Music,
// the other permissions the widget needs, style and transparency. Opened from the app icon and when a widget is added.
public class SettingsActivity extends Activity {
    // Xiaomi stops apps for good unless they are allowed here. Nothing tells whether it is done.
    private static final Intent AUTOSTART = new Intent().setClassName("com.miui.securitycenter",
            "com.miui.permcenter.autostart.AutoStartManagementActivity");

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_settings);
        SharedPreferences p = MusicWidget.prefs(this);

        RadioButton glass = findViewById(R.id.glass);
        View transparencyRow = findViewById(R.id.transparency_row);
        TextView percent = findViewById(R.id.percent);
        SeekBar transparency = findViewById(R.id.transparency);

        String style = MusicWidget.style(this);
        ((RadioGroup) findViewById(R.id.style)).check(
                style.equals("color") ? R.id.color : style.equals("glass") ? R.id.glass : R.id.nothing);
        transparencyRow.setVisibility(glass.isChecked() ? View.VISIBLE : View.GONE);
        transparency.setProgress(p.getInt("transparency", 50));
        percent.setText(transparency.getProgress() + " %");

        ((RadioGroup) findViewById(R.id.style)).setOnCheckedChangeListener((group, id) -> {
            p.edit().putString("look", id == R.id.color ? "color" : id == R.id.glass ? "glass" : "nothing").apply();
            transparencyRow.setVisibility(id == R.id.glass ? View.VISIBLE : View.GONE);
            changed();
        });
        transparency.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                percent.setText(value + " %");
                p.edit().putInt("transparency", value).apply();
                changed();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });

        findViewById(R.id.access).setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        findViewById(R.id.gestures).setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        findViewById(R.id.restricted).setOnClickListener(v -> open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS));
        findViewById(R.id.battery).setOnClickListener(v -> open(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS));
        findViewById(R.id.autostart).setOnClickListener(v -> {
            try {
                startActivity(AUTOSTART);
            } catch (ActivityNotFoundException | SecurityException e) {  // moved in another HyperOS version
                open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            }
        });

        findViewById(R.id.wallpaper).setOnClickListener(v -> {
            if (Environment.isExternalStorageManager()) requestPermissions(new String[] {Manifest.permission.READ_MEDIA_IMAGES}, 1);
            else open(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
        });

        RadioGroup page = findViewById(R.id.page);
        ((RadioButton) page.getChildAt(p.getInt("page", 0))).setChecked(true);
        page.setOnCheckedChangeListener((group, id) -> {
            p.edit().putInt("page", group.indexOfChild(findViewById(id))).apply();
            changed();
        });

        // The launcher shows its own "add this widget" sheet: no hunting through the widgets menu.
        AppWidgetManager widgets = getSystemService(AppWidgetManager.class);
        if (widgets.isRequestPinAppWidgetSupported()) {
            findViewById(R.id.add).setOnClickListener(v ->
                    widgets.requestPinAppWidget(new ComponentName(this, MusicWidget.class), null, null));
        } else {
            findViewById(R.id.add).setVisibility(View.GONE);
            findViewById(R.id.hint).setVisibility(View.VISIBLE);
        }

        // Opened to place a new widget: accept it.
        int id = getIntent().getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
            setResult(RESULT_OK, new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id));
        }
    }

    private void open(String settings) {
        startActivity(new Intent(settings, Uri.parse("package:" + getPackageName())));
    }

    // Refused for good, Android no longer asks: its own settings are the only way left.
    @Override
    public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        if (Wallpaper.needsPhotos(this) && !shouldShowRequestPermissionRationale(Manifest.permission.READ_MEDIA_IMAGES)) {
            open(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();  // back from Android's settings: show whether access is now granted
        MediaListener.wake(this);
        boolean granted = MediaListener.granted(this);
        ((TextView) findViewById(R.id.status)).setText(granted
                ? "Connecté à Apple Music" : "Autorise l'accès pour voir la cover en direct");
        findViewById(R.id.access).setVisibility(granted ? View.GONE : View.VISIBLE);
        boolean gestures = Touch.enabled(this);
        findViewById(R.id.gestures_row).setVisibility(gestures ? View.GONE : View.VISIBLE);
        findViewById(R.id.restricted).setVisibility(granted && gestures ? View.GONE : View.VISIBLE);
        boolean free = getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName());
        findViewById(R.id.battery).setVisibility(free ? View.GONE : View.VISIBLE);
        boolean xiaomi = getPackageManager().resolveActivity(AUTOSTART, 0) != null;
        findViewById(R.id.autostart).setVisibility(xiaomi ? View.VISIBLE : View.GONE);
        findViewById(R.id.wallpaper_row).setVisibility(Wallpaper.readable(this) ? View.GONE : View.VISIBLE);
        findViewById(R.id.page_row).setVisibility(Wallpaper.slides(this) ? View.VISIBLE : View.GONE);
        changed();
    }

    // Redraws the Home Screen widgets and the preview here.
    private void changed() {
        MusicWidget.refresh(this);
        FrameLayout preview = findViewById(R.id.preview);
        preview.removeAllViews();
        preview.addView(MusicWidget.render(this, 220).apply(this, preview));
    }
}
