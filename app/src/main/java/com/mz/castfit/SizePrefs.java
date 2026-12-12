package com.mz.castfit;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Stores the physical panel diagonal (inches) and the target picture diagonal (inches).
 * The rendered video area is scaled by target / panel, so a 85" panel showing a 55"
 * target lights up the middle ~65% of the panel and leaves the rest black.
 */
public final class SizePrefs {

    private static final String PREF = "castfit_size";
    private static final String KEY_PANEL = "panel_inches";
    // v2: default changed to 60", so ignore the old target_inches value.
    private static final String KEY_TARGET = "target_inches_v2";

    public static final int DEFAULT_PANEL_INCHES = 85;
    public static final int DEFAULT_TARGET_INCHES = 60;
    public static final int MIN_TARGET_INCHES = 30;
    public static final int STEP_INCHES = 5;

    private final SharedPreferences sp;

    public SizePrefs(Context context) {
        sp = context.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public int getPanelInches() {
        return clampPanel(sp.getInt(KEY_PANEL, DEFAULT_PANEL_INCHES));
    }

    public void setPanelInches(int v) {
        sp.edit().putInt(KEY_PANEL, clampPanel(v)).apply();
    }

    public int getTargetInches() {
        return clampTarget(sp.getInt(KEY_TARGET, DEFAULT_TARGET_INCHES));
    }

    public void setTargetInches(int v) {
        sp.edit().putInt(KEY_TARGET, clampTarget(v)).apply();
    }

    public int clampTarget(int v) {
        return Math.max(MIN_TARGET_INCHES, Math.min(getPanelInches(), v));
    }

    public int clampPanel(int v) {
        return Math.max(20, Math.min(200, v));
    }

    /** 0.15 .. 1.0 */
    public float getScale() {
        float s = getTargetInches() / (float) getPanelInches();
        return Math.max(0.15f, Math.min(1f, s));
    }
}
