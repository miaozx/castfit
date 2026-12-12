package com.mz.castfit;

/** Main-thread command state, independent of ExoPlayer's buffering/ready transitions. */
final class PlaybackSession {
    enum Intent { PLAY, PAUSE, STOP, ENDED }

    private long generation;
    private Intent intent = Intent.STOP;
    private boolean pending;
    private boolean replay;

    long generation() { return generation; }
    boolean stopped() { return intent == Intent.STOP || intent == Intent.ENDED; }
    boolean wantsPlay() { return intent == Intent.PLAY; }
    boolean pending() { return pending; }
    boolean replay() { return replay; }

    void replace() {
        generation++;
        stop();
    }

    void play(boolean attached, boolean ended) {
        intent = Intent.PLAY;
        pending = !attached;
        replay = ended;
    }

    void ended() {
        if (wantsPlay()) intent = Intent.ENDED;
        pending = replay = false;
    }

    boolean canAdvance(long endedGeneration) {
        return generation == endedGeneration && intent == Intent.ENDED;
    }

    void pause() {
        intent = Intent.PAUSE;
        pending = replay = false;
    }

    void stop() {
        intent = Intent.STOP;
        pending = replay = false;
    }

    boolean shouldClear(long leavingGeneration, boolean changingConfiguration) {
        return !changingConfiguration && generation == leavingGeneration;
    }
}
