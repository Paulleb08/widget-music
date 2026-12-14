package local.musicwidget;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

// Settings, opened from the app icon, the widget's gear and when the widget is added:
// notification access, style and Liquid Glass transparency. Every change shows on the widget at once.
public class SettingsActivity extends Activity {
    private Button access;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        SharedPreferences p = MusicWidget.prefs(this);
        int pad = (int) (24 * getResources().getDisplayMetrics().density);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        access = new Button(this);
        access.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        root.addView(access);

        TextView styleTitle = new TextView(this);
        styleTitle.setText("Style");
        styleTitle.setPadding(0, pad, 0, 0);
        root.addView(styleTitle);
        RadioGroup style = new RadioGroup(this);
        RadioButton glass = new RadioButton(this), color = new RadioButton(this);
        glass.setText("Liquid Glass");
        color.setText("Coloré");
        style.addView(glass);
        style.addView(color);
        (("color".equals(p.getString("style", "glass"))) ? color : glass).setChecked(true);
        root.addView(style);

        TextView label = new TextView(this);
        label.setPadding(0, pad, 0, 0);
        root.addView(label);
        SeekBar transparency = new SeekBar(this);
        transparency.setMax(100);
        transparency.setProgress(p.getInt("transparency", 50));
        transparency.setContentDescription("Transparence");
        label.setText("Transparence " + transparency.getProgress() + " %");
        transparency.setEnabled(glass.isChecked());
        root.addView(transparency);

        style.setOnCheckedChangeListener((group, id) -> {
            p.edit().putString("style", color.isChecked() ? "color" : "glass").apply();
            transparency.setEnabled(glass.isChecked());
            MusicWidget.refresh(this);
        });
        transparency.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                label.setText("Transparence " + value + " %");
                p.edit().putInt("transparency", value).apply();
                MusicWidget.refresh(SettingsActivity.this);
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });

        Button done = new Button(this);
        done.setText("OK");
        done.setOnClickListener(v -> finish());
        root.addView(done);
        ScrollView page = new ScrollView(this);  // takes the system bars' insets, so root keeps its margins
        page.setFitsSystemWindows(true);
        page.addView(root);
        setContentView(page);

        // Opened to place a new widget: accept it.
        int id = getIntent().getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        if (id != AppWidgetManager.INVALID_APPWIDGET_ID) {
            setResult(RESULT_OK, new Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();  // back from Android's settings: show whether access is now granted
        boolean granted = MediaListener.granted(this);
        access.setText(granted ? "Accès aux notifications : autorisé ✓"
                : "Autoriser l'accès aux notifications (pour lire Apple Music)");
        MusicWidget.refresh(this);
    }
}
