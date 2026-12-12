package com.mz.castfit;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.widget.TextView;

/** Manual entry only. BootReceiver and BootActivity start CastService directly. */
public class LauncherActivity extends Activity {
    private TextView status;
    private TextView detail;
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            PlayerController player = PlayerController.get();
            if (player != null && player.hasMedia()) {
                startActivity(new Intent(LauncherActivity.this, MainActivity.class));
                finish();
                return;
            }
            UpnpManager manager = CastService.receiver;
            if (manager != null) {
                status.setText(manager.status());
                detail.setText(manager.detail());
            } else if (CastService.failure != null) {
                status.setText(R.string.receiver_failed);
                detail.setText(CastService.failure);
            }
            status.postDelayed(this, 1000);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_waiting);
        status = findViewById(R.id.receiver_status);
        detail = findViewById(R.id.receiver_detail);
        TextView footer = findViewById(R.id.receiver_footer);
        footer.setText(getString(R.string.receiver_footer, getString(R.string.tv_version), Build.VERSION.RELEASE));
        status.setText(R.string.receiver_starting);
        try {
            CastService.start(this);
        } catch (RuntimeException e) {
            CastService.failure = e.getClass().getSimpleName();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        status.post(refresh);
    }

    @Override protected void onPause() {
        status.removeCallbacks(refresh);
        super.onPause();
    }

    @Override public void onBackPressed() {
        finish();
    }
}
