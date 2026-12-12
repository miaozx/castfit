package com.mz.castfit;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;

/**
 * A minimal accessibility service. Its only job is to start MainActivity when a phone
 * casts. Accessibility services are bound by the system, which lets us open the player
 * UI from the background without the per-boot SYSTEM_ALERT_WINDOW grant.
 *
 * The user enables it once in TV settings; the setting persists across reboots.
 */
public class CastLaunchAccessibilityService extends AccessibilityService {

    private static final String TAG = "CastFitA11y";

    private static volatile CastLaunchAccessibilityService INSTANCE;

    public static boolean launchMainActivity() {
        CastLaunchAccessibilityService service = INSTANCE;
        if (service == null) return false;
        Intent intent = new Intent(service, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try {
            service.startActivity(intent);
            Log.i(TAG, "started MainActivity via accessibility service");
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "accessibility startActivity failed", t);
            return false;
        }
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        INSTANCE = this;
        Log.i(TAG, "accessibility service connected");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Not used.
    }

    @Override
    public void onInterrupt() {
        // Not used.
    }

    @Override
    public void onDestroy() {
        INSTANCE = null;
        super.onDestroy();
    }
}
