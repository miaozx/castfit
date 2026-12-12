package com.mz.castfit;

import org.junit.Test;
import static org.junit.Assert.*;

public class PlaybackSessionTest {
    private final PlaybackSession session = new PlaybackSession();

    @Test public void stopBeforeSurfaceCancelsPlay() {
        session.play(false, false);
        assertTrue(session.pending());
        session.stop();
        assertFalse(session.pending());
        assertTrue(session.stopped());
        assertFalse(session.wantsPlay());
    }

    @Test public void pauseBeforeSurfaceCancelsPlayWithoutStopping() {
        session.play(false, false);
        session.pause();
        assertFalse(session.pending());
        assertFalse(session.stopped());
        assertFalse(session.wantsPlay());
    }

    @Test public void replayOnlyAfterEnd() {
        session.play(true, true);
        assertTrue(session.replay());
        session.play(true, false);
        assertFalse(session.replay());
    }

    @Test public void explicitStopOrReplacementCancelsQueuedNext() {
        session.play(true, false);
        long ended = session.generation();
        session.ended();
        assertTrue(session.canAdvance(ended));
        session.stop();
        assertFalse(session.canAdvance(ended));
        session.replace();
        session.play(true, false);
        session.ended();
        assertFalse(session.canAdvance(ended));
    }

    @Test public void oldActivityCannotClearNewCast() {
        long leaving = session.generation();
        assertTrue(session.shouldClear(leaving, false));
        assertFalse(session.shouldClear(leaving, true));
        session.replace();
        assertFalse(session.shouldClear(leaving, false));
    }
}
