package com.mz.castfit;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.SurfaceView;
import android.widget.FrameLayout;

import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.VideoSize;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;

import org.jupnp.support.model.TransportState;

import java.util.HashMap;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Owns ExoPlayer + playback state. It lives in CastService (background), and the
 * Activity only attaches/detaches the SurfaceView + control listener when visible.
 *
 * UPnP action handlers run on jUPnP threads, so all ExoPlayer access is posted to
 * the main thread and getters read volatile snapshots.
 */
public final class PlayerController {

    private static final String TAG = "CastFitPlayer";

    private static volatile PlayerController INSTANCE;

    public static PlayerController get() {
        return INSTANCE;
    }

    public static synchronized PlayerController getOrCreate(Context context, SizePrefs prefs) {
        if (INSTANCE == null) {
            INSTANCE = new PlayerController(context.getApplicationContext(), prefs);
        }
        return INSTANCE;
    }

    public interface Listener {
        void onSnapshot(Snapshot snapshot);
    }

    public static final class Snapshot {
        public final boolean playing;
        public final boolean hasMedia;
        public final long positionMs;
        public final long durationMs;
        public final TransportState transportState;
        public final String error;
        public final int targetInches;
        public final int panelInches;
        public final int videoWidth;
        public final int videoHeight;
        public final String statusText;

        Snapshot(boolean playing, boolean hasMedia, long positionMs, long durationMs,
                 TransportState transportState, String error, int targetInches, int panelInches,
                 int videoWidth, int videoHeight, String statusText) {
            this.playing = playing;
            this.hasMedia = hasMedia;
            this.positionMs = positionMs;
            this.durationMs = durationMs;
            this.transportState = transportState;
            this.error = error;
            this.targetInches = targetInches;
            this.panelInches = panelInches;
            this.videoWidth = videoWidth;
            this.videoHeight = videoHeight;
            this.statusText = statusText;
        }
    }

    private final Context context;
    private final SizePrefs prefs;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExoPlayer player;

    private volatile Listener listener;
    private volatile Runnable onCastStarted;

    // UI refs, only present while the Activity is visible.
    private volatile FrameLayout root;
    private volatile FrameLayout videoContainer;
    private volatile SurfaceView videoView;
    private volatile boolean surfaceAttached = false;
    private final PlaybackSession session = new PlaybackSession();

    private volatile String currentUri = "";
    private volatile String currentMeta = "";
    private volatile String nextUri = "";
    private volatile String nextMeta = "";
    private volatile boolean hasMedia = false;
    private volatile boolean playing = false;
    private volatile long durationMs = 0;
    private volatile long positionMs = 0;
    private volatile int videoWidth = 0;
    private volatile int videoHeight = 0;
    private volatile TransportState transportState = TransportState.NO_MEDIA_PRESENT;
    private volatile boolean muted = false;
    private volatile int volumePercent = 100;
    private volatile String lastError = null;

    private PlayerController(Context context, SizePrefs prefs) {
        this.context = context;
        this.prefs = prefs;

        player = new ExoPlayer.Builder(this.context).build();
        player.setVolume(volumePercent / 100f);
        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_ENDED) {
                    boolean advance = session.wantsPlay() && !nextUri.isEmpty();
                    session.ended();
                    transportState = TransportState.STOPPED;
                    playing = false;
                    if (advance) {
                        long ended = session.generation();
                        main.post(() -> {
                            if (session.canAdvance(ended)
                                    && player.getPlaybackState() == Player.STATE_ENDED) advanceNext();
                        });
                    }
                } else if (state == Player.STATE_READY) {
                    long d = player.getDuration();
                    if (d > 0) durationMs = d;
                }
                renderUi();
            }

            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                playing = isPlaying;
                transportState = computeState();
                renderUi();
            }

            @Override
            public void onVideoSizeChanged(VideoSize videoSize) {
                videoWidth = videoSize.width;
                videoHeight = videoSize.height;
                applySize();
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                session.stop();
                lastError = error.getErrorCodeName();
                Log.e(TAG, "player error: " + lastError);
                playing = false;
                transportState = TransportState.STOPPED;
                renderUi();
            }
        });

        main.post(ticker);
    }

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            try {
                positionMs = player.getCurrentPosition();
                long d = player.getDuration();
                if (d > 0) durationMs = d;
                playing = player.isPlaying();
                transportState = computeState();
            } catch (Throwable t) {
                Log.w(TAG, "tick failed", t);
            }
            renderUi();
            main.postDelayed(this, 500);
        }
    };

    // ------------------------------------------------------------- UI attach

    public void attachUi(FrameLayout root, FrameLayout container, SurfaceView surface,
                         Listener uiListener) {
        this.root = root;
        this.videoContainer = container;
        this.videoView = surface;
        this.listener = uiListener;
        this.surfaceAttached = true;
        if (surface != null) {
            player.setVideoSurfaceView(surface);
        }
        // Start only now that a real surface exists, otherwise ExoPlayer may play audio-only.
        if (hasMedia && session.pending()) startPlayback();
        main.post(() -> {
            applySize();
            renderUi();
        });
    }

    long generation() { return session.generation(); }

    void leaveUi(Listener owner, long generation, boolean changingConfiguration) {
        if (listener != owner) return;
        detachUi(owner);
        if (session.shouldClear(generation, changingConfiguration)) clearPlayback();
    }

    public void detachUi(Listener owner) {
        if (listener != owner) return;
        if (hasMedia && session.wantsPlay()) {
            session.play(false, false);
            player.pause();
        }
        this.surfaceAttached = false;
        try {
            player.clearVideoSurface();
        } catch (Throwable t) {
            Log.w(TAG, "clearVideoSurface failed", t);
        }
        this.root = null;
        this.videoContainer = null;
        this.videoView = null;
        this.listener = null;
    }

    public void setOnCastStarted(Runnable r) {
        this.onCastStarted = r;
    }

    // ---------------------------------------------------------------- UPnP side

    /** AVTransport.SetAVTransportURI */
    public void setMediaUri(String uri, String metadata) {
        main.post(() -> loadMedia(uri, metadata));
    }

    @androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
    private void loadMedia(String uri, String metadata) {
        String url = resolveUrl(uri, metadata);
        if (url.isEmpty()) {
            clearPlayback();
            return;
        }
        session.replace();
        nextUri = nextMeta = "";
        currentUri = url;
        currentMeta = metadata == null ? "" : metadata;
        lastError = null;
        positionMs = durationMs = 0;
        hasMedia = true;
        try {
            // A new item inherits playWhenReady unless explicitly paused.
            player.pause();
            if (isBaiduUrl(url)) player.setMediaSource(buildBaiduSource(url), true);
            else player.setMediaItem(MediaItem.fromUri(Uri.parse(url)));
            player.prepare();
            startPlayback();
            Runnable cast = onCastStarted;
            if (cast != null) cast.run();
        } catch (RuntimeException e) {
            clearPlayback();
            lastError = e.getClass().getSimpleName();
            Log.e(TAG, "setMediaUri failed: " + lastError);
            renderUi();
        }
    }

    public void setNextUri(String uri, String metadata) {
        main.post(() -> {
            nextUri = uri == null ? "" : uri.trim();
            nextMeta = nextUri.isEmpty() || metadata == null ? "" : metadata;
        });
    }

    public void next() { main.post(this::advanceNext); }

    private void advanceNext() {
        if (!nextUri.isEmpty()) loadMedia(nextUri, nextMeta);
    }

    public void play() { main.post(this::startPlayback); }

    private void startPlayback() {
        if (!hasMedia) return;
        int state = player.getPlaybackState();
        session.play(surfaceAttached, state == Player.STATE_ENDED);
        if (!session.pending()) {
            lastError = null;
            if (session.replay()) player.seekToDefaultPosition();
            if (state == Player.STATE_IDLE) player.prepare();
            player.play();
        }
        playing = player.isPlaying();
        transportState = computeState();
        renderUi();
    }

    public void pause() { main.post(this::pausePlayback); }

    private void pausePlayback() {
        session.pause();
        player.pause();
        playing = false;
        transportState = computeState();
        renderUi();
    }

    public void togglePlayPause() {
        main.post(() -> {
            if (session.wantsPlay()) pausePlayback();
            else startPlayback();
        });
    }

    public void stop() {
        main.post(() -> {
            session.stop();
            player.pause();
            player.seekTo(0);
            playing = false;
            positionMs = 0;
            transportState = computeState();
            renderUi();
        });
    }

    /** Called synchronously by the UI, before another cast can take ownership. */
    public void resetPlayback() { clearPlayback(); }

    private void clearPlayback() {
        session.replace();
        hasMedia = playing = false;
        currentUri = currentMeta = nextUri = nextMeta = "";
        durationMs = positionMs = 0;
        lastError = null;
        transportState = TransportState.NO_MEDIA_PRESENT;
        player.pause();
        player.stop();
        player.clearMediaItems();
        renderUi();
    }

    public void seekTo(long ms) {
        main.post(() -> {
            player.seekTo(Math.max(0, ms));
            positionMs = Math.max(0, ms);
            renderUi();
        });
    }

    public void seekBy(long deltaMs) {
        main.post(() -> {
            long target = player.getCurrentPosition() + deltaMs;
            long dur = player.getDuration();
            if (dur > 0) target = Math.min(target, dur);
            target = Math.max(0, target);
            player.seekTo(target);
            positionMs = target;
            renderUi();
        });
    }

    public void setMuted(boolean m) {
        main.post(() -> {
            muted = m;
            player.setVolume(m ? 0f : volumePercent / 100f);
            renderUi();
        });
    }

    public void setVolumePercent(long percent) {
        main.post(() -> {
            volumePercent = (int) Math.max(0, Math.min(100, percent));
            if (!muted) player.setVolume(volumePercent / 100f);
            renderUi();
        });
    }

    public String getCurrentUri() {
        return currentUri;
    }

    public String getCurrentMeta() {
        return currentMeta;
    }

    public String getNextUri() {
        return nextUri;
    }

    public String getNextMeta() {
        return nextMeta;
    }

    public TransportState getTransportState() {
        return transportState;
    }

    public String getDurationTime() {
        return formatTime(durationMs);
    }

    public String getPositionTime() {
        return formatTime(positionMs);
    }

    public boolean isMuted() {
        return muted;
    }

    public int getVolumePercent() {
        return volumePercent;
    }

    boolean wantsPlay() {
        return session.wantsPlay();
    }

    public boolean hasMedia() {
        return hasMedia;
    }

    public long getPositionMs() {
        return positionMs;
    }

    public long getDurationMs() {
        return durationMs;
    }

    public void requestResize() {
        main.post(this::applySize);
    }

    public void release() {
        main.removeCallbacksAndMessages(null);
        try {
            player.release();
        } catch (Throwable ignored) {
        }
        if (INSTANCE == this) INSTANCE = null;
    }

    // -------------------------------------------------------------- rendering

    private void applySize() {
        FrameLayout root = this.root;
        FrameLayout container = this.videoContainer;
        SurfaceView videoView = this.videoView;
        if (root == null || container == null || videoView == null) return;

        int cw = root.getWidth();
        int ch = root.getHeight();
        if (cw <= 0 || ch <= 0) return;

        float aspect = (videoWidth > 0 && videoHeight > 0)
                ? (float) videoWidth / (float) videoHeight
                : 16f / 9f;
        if (aspect < 0.2f || aspect > 8f) aspect = 16f / 9f;

        int fitW;
        int fitH;
        if (cw / (float) ch > aspect) {
            fitH = ch;
            fitW = Math.round(ch * aspect);
        } else {
            fitW = cw;
            fitH = Math.round(cw / aspect);
        }

        float scale = prefs.getScale();
        int w = Math.max(1, Math.round(fitW * scale));
        int h = Math.max(1, Math.round(fitH * scale));

        boolean fullSize = prefs.getTargetInches() >= prefs.getPanelInches();
        int bottomGap = fullSize ? 0 : Math.round(40 * context.getResources()
                .getDisplayMetrics().density);

        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) container.getLayoutParams();
        if (lp.width != w || lp.height != h || lp.bottomMargin != bottomGap) {
            lp.width = w;
            lp.height = h;
            // Picture sits on the bottom edge, not centred. Smaller sizes get a small gap;
            // full size (target == panel) goes flush to the bottom.
            lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            lp.bottomMargin = bottomGap;
            container.setLayoutParams(lp);
        }
        renderUi();
    }

    private void renderUi() {
        Listener l = listener;
        if (l == null) return;
        l.onSnapshot(new Snapshot(
                playing, hasMedia, positionMs, durationMs, transportState, lastError,
                prefs.getTargetInches(), prefs.getPanelInches(),
                videoWidth, videoHeight, statusText()));
    }

    private String statusText() {
        if (lastError != null) {
            String e = lastError.length() > 90 ? lastError.substring(0, 90) + "..." : lastError;
            return context.getString(R.string.error_prefix) + ": " + e;
        }
        switch (transportState) {
            case PLAYING:
                return context.getString(R.string.playing);
            case PAUSED_PLAYBACK:
                return context.getString(R.string.paused);
            case STOPPED:
                return context.getString(R.string.stopped);
            case NO_MEDIA_PRESENT:
            default:
                return context.getString(R.string.waiting);
        }
    }

    private TransportState computeState() {
        if (!hasMedia) return TransportState.NO_MEDIA_PRESENT;
        if (session.stopped()) return TransportState.STOPPED;
        if (player.isPlaying()) return TransportState.PLAYING;
        int ps = player.getPlaybackState();
        if (ps == Player.STATE_ENDED) return TransportState.STOPPED;
        if (ps == Player.STATE_READY || ps == Player.STATE_BUFFERING) {
            return player.getPlayWhenReady() ? TransportState.PLAYING : TransportState.PAUSED_PLAYBACK;
        }
        return TransportState.STOPPED;
    }

    // ---------------------------------------------------------------- helpers

    private static String formatTime(long ms) {
        long total = Math.max(0, ms) / 1000;
        long h = total / 3600;
        long m = (total % 3600) / 60;
        long s = total % 60;
        return String.format(Locale.US, "%02d:%02d:%02d", h, m, s);
    }

    private static boolean isBaiduUrl(String url) {
        return url.contains("pan.baidu.com") || url.contains("baidupcs.com");
    }

    /**
     * Baidu Netdisk's share endpoint needs User-Agent "pan.baidu.com" and is actually
     * an HLS playlist even though the URL has no .m3u8 suffix. Force HLS and add the
     * headers so ExoPlayer doesn't try a progressive MP4 extractor on the playlist.
     */
    @androidx.annotation.OptIn(markerClass = androidx.media3.common.util.UnstableApi.class)
    private MediaSource buildBaiduSource(String url) {
        HashMap<String, String> headers = new HashMap<>();
        headers.put("Referer", "https://pan.baidu.com/");
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                .setUserAgent("pan.baidu.com")
                .setDefaultRequestProperties(headers)
                .setAllowCrossProtocolRedirects(true);

        String lower = url.toLowerCase(Locale.US);
        boolean hls = url.contains("/share/streaming")
                || url.contains("/api/streaming")
                || lower.contains("m3u8")
                || lower.contains("type=m3u8")
                || lower.contains("casttype=m3u8");
        Log.i(TAG, "baidu source: " + (hls ? "hls" : "progressive"));
        if (hls) {
            return new HlsMediaSource.Factory(http).createMediaSource(MediaItem.fromUri(url));
        }
        return new ProgressiveMediaSource.Factory(http).createMediaSource(MediaItem.fromUri(url));
    }

    /**
     * Prefer a video <res> from DIDL-Lite metadata; some controllers put an audio-only
     * URL in CurrentURI, which would otherwise play sound with no picture.
     */
    private static String resolveUrl(String uri, String metadata) {
        String current = uri == null ? "" : uri.trim();
        String video = findRes(metadata, true);
        if (video != null) return video;
        if (current.startsWith("http://") || current.startsWith("https://")) return current;
        String any = findRes(metadata, false);
        return any != null ? any : current;
    }

    private static String findRes(String metadata, boolean videoOnly) {
        if (metadata == null || metadata.isEmpty()) return null;
        Matcher m = Pattern.compile("<res\\b([^>]*)>(.*?)</res>",
                Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(metadata);
        String firstMedia = null;
        while (m.find()) {
            String attrs = m.group(1).toLowerCase(Locale.US);
            String value = unescape(m.group(2).trim());
            if (!(value.startsWith("http://") || value.startsWith("https://"))) continue;

            boolean isImage = attrs.contains("image/");
            boolean isText = attrs.contains("text/");
            if (isImage || isText) continue;

            String v = value.toLowerCase(Locale.US);
            boolean isAudio = attrs.contains("audio/");
            boolean isVideo = attrs.contains("video/")
                    || (!isAudio && (attrs.contains("mpegurl")
                    || v.contains(".m3u8") || v.contains(".mp4") || v.contains(".mkv")
                    || v.contains(".ts") || v.contains(".m4v") || v.contains(".webm")));

            if (firstMedia == null) firstMedia = value;
            if (videoOnly) {
                if (isVideo) return value;
            } else if (!isAudio) {
                return value;
            }
        }
        return videoOnly ? null : firstMedia;
    }

    private static String unescape(String s) {
        return s.replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&#39;", "'");
    }
}
