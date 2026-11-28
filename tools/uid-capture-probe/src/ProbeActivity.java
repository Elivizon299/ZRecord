package dev.zrecord.uidprobe;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;

public final class ProbeActivity extends Activity {
    private int first, second;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        first = getIntent().getIntExtra("first", -1);
        second = getIntent().getIntExtra("second", -1);
        Button launch = new Button(this);
        launch.setText("Записать два источника по UID · 20 секунд");
        launch.setEnabled(first > 0 && second > 0 && first != second);
        launch.setOnClickListener(this::request);
        setContentView(launch);
    }

    private void request(View view) {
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
        startForegroundService(new Intent(this, ProbeService.class)
                .putExtra("first", first).putExtra("second", second).putExtra("consent", data));
        finish();
    }
}
