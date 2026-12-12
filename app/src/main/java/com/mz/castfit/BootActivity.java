package com.mz.castfit;

import android.app.Activity;
import android.os.Bundle;

/**
 * Invisible boot trampoline. TCL's boot component (boot_app_componentname) points here;
 * the firmware starts it as a boot app, it starts CastService and immediately finishes.
 * No UI is shown, and the service gets the same boot-app treatment Aerial uses.
 */
public class BootActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CastService.start(this);
        finish();
    }
}
