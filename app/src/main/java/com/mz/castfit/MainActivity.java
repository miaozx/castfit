package com.mz.castfit;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/**
 * UI + Surface only. The always-on DLNA receiver lives in CastService; this Activity
 * is attached to that player while visible and detached (with playback stopped) when
 * the user leaves.
 *
 *   OK          play / pause
 *   Left/Right  seek -5s / +5s
 *   Up/Down     picture size (85 80 75 70 65 60 55)
 *   Back twice  stop the cast and return to the Aerial home (service stays alive)
 */
public class MainActivity extends Activity implements PlayerController.Listener {

    private static final int[] TARGET_PRESETS = {85, 80, 75, 70, 65, 60, 55};
    private static final int[] CHIP_IDS = {
            R.id.chip_85, R.id.chip_80, R.id.chip_75, R.id.chip_70,
            R.id.chip_65, R.id.chip_60, R.id.chip_55
    };
    private static final long SEEK_STEP_MS = 5_000L;
    private static final long HIDE_DELAY_MS = 5_000L;
    private static final long DOUBLE_BACK_MS = 2_000L;

    private PlayerController player;
    private SizePrefs prefs;

    private FrameLayout rootView;
    private FrameLayout videoContainer;
    private SurfaceView videoSurface;

    private LinearLayout overlay;
    private TextView statusView;
    private SeekBar seekBar;
    private TextView timeCurrent;
    private TextView timeTotal;
    private ImageView stateBadge;
    private TextView[] chips;
    private long lastBackTime = 0;

    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    private final Runnable hideOverlay = new Runnable() {
        @Override
        public void run() {
            overlay.animate().cancel();
            overlay.animate().alpha(0f).setDuration(220)
                    .withEndAction(() -> {
                        if (overlay.getAlpha() == 0f) {
                            overlay.setVisibility(View.GONE);
                        }
                    })
                    .start();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_main);

        FrameLayout root = findViewById(R.id.root);
        FrameLayout container = findViewById(R.id.video_container);
        SurfaceView video = findViewById(R.id.video);
        rootView = root;
        videoContainer = container;
        videoSurface = video;
        overlay = findViewById(R.id.overlay);
        statusView = findViewById(R.id.status);
        seekBar = findViewById(R.id.seek);
        timeCurrent = findViewById(R.id.time_current);
        timeTotal = findViewById(R.id.time_total);
        stateBadge = findViewById(R.id.state_badge);

        prefs = new SizePrefs(this);

        // Make sure the always-on receiver is running, then attach this UI to it.
        CastService.start(this);
        restoreBootComponentIfNeeded();
        player = PlayerController.getOrCreate(this, prefs);

        // The TV's launcher restores the last app right after boot. If there is no cast
        // pending, don't show the UI: go back to Aerial and keep only CastService alive.
        if (SystemClock.elapsedRealtime() < 60_000L && !player.hasMedia()) {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(home);
            finish();
            return;
        }

        root.addOnLayoutChangeListener((v, left, top, right, bottom,
                                        oldLeft, oldTop, oldRight, oldBottom) -> player.requestResize());

        chips = new TextView[CHIP_IDS.length];
        for (int i = 0; i < CHIP_IDS.length; i++) {
            chips[i] = findViewById(CHIP_IDS[i]);
            chips[i].setTag(TARGET_PRESETS[i]);
        }

        if (!player.hasMedia()) maybePromptOverlayPermission();
    }

    // ------------------------------------------------------------ boot/permissions

    /**
     * Older builds pointed TCL's boot component at MainActivity, which would show the UI
     * at boot. If that was done, point it back at the original launcher; CastService is
     * started by BootReceiver instead, so boot stays UI-less.
     */
    private void restoreBootComponentIfNeeded() {
        if (Build.VERSION.SDK_INT < 23) return;
        try {
            if (!Settings.System.canWrite(this)) return;
            String current = Settings.System.getString(getContentResolver(), "boot_app_componentname");
            String ours = getPackageName() + "/.MainActivity";
            if (!ours.equals(current)) return;
            SharedPreferences sp = getSharedPreferences("castfit_boot", MODE_PRIVATE);
            String original = sp.getString("original_component", "");
            String restore = (original == null || original.isEmpty())
                    ? "app.orchard.tv/.MainActivity" : original;
            Settings.System.putString(getContentResolver(), "boot_app_componentname", restore);
            Log.i("CastFitBoot", "restored boot component to " + restore);
        } catch (Throwable t) {
            Log.w("CastFitBoot", "restore boot component failed", t);
        }
    }

    /** Needed so CastService can open this UI from the background when a cast arrives. */
    private void maybePromptOverlayPermission() {
        if (Build.VERSION.SDK_INT < 23) return;
        try {
            if (Settings.canDrawOverlays(this)) return;
            SharedPreferences sp = getSharedPreferences("castfit_boot", MODE_PRIVATE);
            if (sp.getBoolean("overlay_prompted", false)) return;
            sp.edit().putBoolean("overlay_prompted", true).apply();

            new AlertDialog.Builder(this)
                    .setTitle("投屏时自动弹出画面")
                    .setMessage("允许「显示在其他应用上层」，后台收到投屏时才能自动打开播放界面。")
                    .setPositiveButton("去设置", (d, w) -> {
                        try {
                            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:" + getPackageName())));
                        } catch (Throwable t) {
                            Toast.makeText(this, "请到系统设置里允许本应用「显示在其他应用上层」",
                                    Toast.LENGTH_LONG).show();
                        }
                    })
                    .setNegativeButton("稍后", null)
                    .show();
        } catch (Throwable t) {
            Log.w("CastFitBoot", "overlay permission prompt failed", t);
        }
    }

    // ---------------------------------------------------------------- overlay

    private void showOverlay() {
        uiHandler.removeCallbacks(hideOverlay);
        overlay.animate().cancel();
        overlay.setAlpha(1f);
        overlay.setVisibility(View.VISIBLE);
        uiHandler.postDelayed(hideOverlay, HIDE_DELAY_MS);
    }

    private void hideOverlayNow() {
        uiHandler.removeCallbacks(hideOverlay);
        overlay.animate().cancel();
        overlay.setAlpha(0f);
        overlay.setVisibility(View.GONE);
    }

    private void showBadge(boolean playing) {
        stateBadge.setImageResource(playing ? R.drawable.ic_play : R.drawable.ic_pause);
        stateBadge.animate().cancel();
        stateBadge.setAlpha(1f);
        stateBadge.setVisibility(View.VISIBLE);
        stateBadge.animate().alpha(0f).setStartDelay(600).setDuration(250)
                .withEndAction(() -> stateBadge.setVisibility(View.GONE))
                .start();
    }

    @Override
    public void onSnapshot(PlayerController.Snapshot s) {
        if (chips == null || statusView == null) return;

        statusView.setText(s.statusText);

        int progress = s.durationMs > 0
                ? (int) Math.max(0, Math.min(1000, s.positionMs * 1000L / s.durationMs))
                : 0;
        seekBar.setProgress(progress);
        timeCurrent.setText(formatClock(s.positionMs));
        timeTotal.setText(formatClock(s.durationMs));

        int accent = getResources().getColor(R.color.accent);
        int secondary = getResources().getColor(R.color.text_secondary);
        for (TextView chip : chips) {
            Object tag = chip.getTag();
            boolean selected = tag instanceof Integer && (Integer) tag == s.targetInches;
            chip.setTextColor(selected ? accent : secondary);
            chip.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        }

        if (!s.hasMedia) {
            showOverlay();
        }
    }

    // ---------------------------------------------------------------- keys

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN
                && event.getKeyCode() != KeyEvent.KEYCODE_BACK) {
            showOverlay();
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            showOverlay();
        }
        return super.dispatchTouchEvent(event);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                if (player.hasMedia()) {
                    boolean willPlay = !player.wantsPlay();
                    player.togglePlayPause();
                    showBadge(willPlay);
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                player.seekBy(-SEEK_STEP_MS);
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                player.seekBy(SEEK_STEP_MS);
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                cycleSize(+1);
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                cycleSize(-1);
                return true;
            case KeyEvent.KEYCODE_BACK:
                long now = SystemClock.elapsedRealtime();
                if (now - lastBackTime <= DOUBLE_BACK_MS) {
                    // Stop the cast and go back to the Aerial home screen; the service stays alive.
                    if (player != null) player.resetPlayback();
                    Intent home = new Intent(Intent.ACTION_MAIN);
                    home.addCategory(Intent.CATEGORY_HOME);
                    home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(home);
                } else {
                    lastBackTime = now;
                    hideOverlayNow();
                    Toast.makeText(this, R.string.back_again_to_home, Toast.LENGTH_SHORT).show();
                }
                return true;
            default:
                return super.onKeyDown(keyCode, event);
        }
    }

    private void cycleSize(int direction) {
        int current = prefs.getTargetInches();
        int index = 0;
        for (int i = 0; i < TARGET_PRESETS.length; i++) {
            if (TARGET_PRESETS[i] == current) {
                index = i;
                break;
            }
        }
        index = Math.max(0, Math.min(TARGET_PRESETS.length - 1, index - direction));
        prefs.setTargetInches(TARGET_PRESETS[index]);
        player.requestResize();
    }

    private static String formatClock(long ms) {
        long total = Math.max(0, ms) / 1000;
        long h = total / 3600;
        long m = (total % 3600) / 60;
        long s = total % 60;
        if (h > 0) {
            return String.format(Locale.US, "%d:%02d:%02d", h, m, s);
        }
        return String.format(Locale.US, "%02d:%02d", m, s);
    }

    @Override
    protected void onStart() {
        super.onStart();
        // Attach here, not in onCreate: when CastService brings an already-created
        // Activity back to the front, only onStart runs. This is what starts playback
        // once a real Surface exists.
        if (player != null) {
            player.attachUi(rootView, videoContainer, videoSurface, this);
            showOverlay();
        }
    }

    private long leavingGeneration;

    @Override
    protected void onPause() {
        if (player != null) leavingGeneration = player.generation();
        super.onPause();
    }

    @Override
    protected void onStop() {
        uiHandler.removeCallbacks(hideOverlay);
        // Leaving the UI stops the current cast but keeps CastService + DMR alive.
        if (player != null) {
            player.leaveUi(this, leavingGeneration, isChangingConfigurations());
        }
        // Screen off / standby: finish so TCL can't resume the player UI on wake.
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null && !pm.isInteractive()) {
            finish();
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        if (player != null) player.detachUi(this);
        super.onDestroy();
    }
}
