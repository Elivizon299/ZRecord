package dev.zrecord.uidprobe;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

public final class ProbeActivity extends Activity {
    private SharedPreferences settings;
    private EditText first, second;
    private TextView status;
    private Button launch, stop;
    private int requestedFirst, requestedSecond;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener =
            (prefs, key) -> { if ("status".equals(key)) updateStatus(); };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        settings = getSharedPreferences("capture", MODE_PRIVATE);
        if (state != null) {
            requestedFirst = state.getInt("first");
            requestedSecond = state.getInt("second");
        }
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(24), dp(24), dp(24), dp(24));
        form.setBackgroundColor(Color.rgb(19, 23, 32));
        scroll.addView(form);
        TextView title = label(form, "ZRecord", 30);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        label(form, "Раздельный захват звука", 17);
        first = uid(form, "Первый источник · Mobile Legends по умолчанию",
                getIntent().getIntExtra("first", settings.getInt("first", 10518)));
        slider(form, "Первый источник", "gain_first");
        second = uid(form, "Второй источник · VK Музыка по умолчанию",
                getIntent().getIntExtra("second", settings.getInt("second", 10550)));
        slider(form, "Второй источник", "gain_second");
        slider(form, "Общая громкость", "gain_master");
        launch = new Button(this);
        launch.setText("Начать захват · до 20 с");
        launch.setOnClickListener(this::request);
        form.addView(launch);
        stop = new Button(this);
        stop.setText("Остановить захват");
        stop.setOnClickListener(view -> stopService(new Intent(this, ProbeService.class)));
        form.addView(stop);
        status = label(form, "", 15);
        setContentView(scroll);
    }

    @Override protected void onStart() {
        super.onStart();
        settings.registerOnSharedPreferenceChangeListener(listener);
        updateStatus();
    }

    @Override protected void onStop() {
        settings.unregisterOnSharedPreferenceChangeListener(listener);
        super.onStop();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putInt("first", requestedFirst);
        out.putInt("second", requestedSecond);
        super.onSaveInstanceState(out);
    }

    private void updateStatus() {
        boolean running = ProbeService.running;
        first.setEnabled(!running);
        second.setEnabled(!running);
        launch.setEnabled(!running);
        stop.setEnabled(running);
        status.setText(settings.getString("status", "Готов к записи"));
    }

    private TextView label(LinearLayout layout, String text, int size) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(Color.rgb(235, 241, 250));
        view.setPadding(0, dp(8), 0, dp(6));
        layout.addView(view);
        return view;
    }

    private EditText uid(LinearLayout layout, String caption, int value) {
        TextView label = label(layout, caption, 14);
        EditText entry = new EditText(this);
        entry.setId(View.generateViewId());
        label.setLabelFor(entry.getId());
        entry.setInputType(InputType.TYPE_CLASS_NUMBER);
        entry.setSingleLine();
        entry.setTextColor(Color.WHITE);
        entry.setText(Integer.toString(value));
        layout.addView(entry);
        return entry;
    }

    private void slider(LinearLayout layout, String name, String key) {
        TextView caption = label(layout, "", 15);
        SeekBar control = new SeekBar(this);
        control.setMax(100);
        control.setContentDescription(name);
        int initial = settings.getInt(key, 100);
        control.setProgress(initial);
        caption.setText(name + " · " + initial + "%");
        control.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int value, boolean user) {
                caption.setText(name + " · " + value + "%");
                if (user) settings.edit().putInt(key, value).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        layout.addView(control);
    }

    private void request(View view) {
        try {
            requestedFirst = Integer.parseInt(first.getText().toString());
            requestedSecond = Integer.parseInt(second.getText().toString());
            if (requestedFirst <= 0 || requestedSecond <= 0 || requestedFirst == requestedSecond)
                throw new NumberFormatException();
        } catch (NumberFormatException invalid) {
            status.setText("Укажите два разных положительных UID.");
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 2);
            return;
        }
        startActivityForResult(getSystemService(MediaProjectionManager.class)
                .createScreenCaptureIntent(), 1);
    }

    @Override public void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != 1 || result != RESULT_OK || data == null) return;
        settings.edit().putInt("first", requestedFirst).putInt("second", requestedSecond).apply();
        startForegroundService(new Intent(this, ProbeService.class)
                .putExtra("first", requestedFirst).putExtra("second", requestedSecond)
                .putExtra("consent", data));
        moveTaskToBack(true);
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
