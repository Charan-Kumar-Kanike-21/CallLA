package app.voxcall.phone;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class UtteranceTest {
    private final Random noise = new Random(8);
    private final List<short[]> clips = new ArrayList<>();
    private final Utterance listener = new Utterance();

    // Irregular chunks exercise the 20 ms frame accumulator.
    private void play(int millis, int floor, int amplitude) {
        short[] chunk = new short[531];
        for (int i = 0; i < 16 * millis; i += chunk.length) {
            int n = Math.min(chunk.length, 16 * millis - i);
            for (int j = 0; j < n; j++) {
                double signal = amplitude * Math.sin(2 * Math.PI * (i + j) / 40);
                chunk[j] = (short) (signal + noise.nextGaussian() * floor);
            }
            listener.accept(chunk, n, clips::add);
        }
    }

    @Test public void steadyNoiseAtStartupDoesNotPermanentlyBlockCommands() {
        play(5000, 180, 0);
        assertTrue(clips.isEmpty());
        play(500, 180, 6400);
        play(560, 180, 0);
        assertEquals(1, clips.size());
        assertTrue(clips.get(0).length <= 16000);
        play(380, 180, 5000);
        play(640, 180, 0);
        assertEquals(2, clips.size());
    }

    @Test public void risingBackgroundStillAllowsOnePhraseWithShortPauses() {
        play(500, 20, 0);
        play(560, 20, 3000);
        play(260, 210, 0);
        play(720, 210, 6400);
        assertTrue(clips.isEmpty());
        play(700, 210, 0);
        assertEquals(1, clips.size());
        assertTrue(clips.get(0).length >= 16 * 1540);
    }

    @Test public void longSpeechHasNoTruncatedCommandAndRecoversAtNextPause() {
        play(2300, 150, 3500);
        play(340, 150, 0);
        play(2600, 150, 4000);
        play(700, 150, 0);
        assertTrue(clips.isEmpty());
        play(400, 150, 7200);
        play(620, 150, 0);
        assertEquals(1, clips.size());
    }

    @Test public void resetDiscardsPendingAudioAndNoiseEstimate() {
        play(600, 430, 0);
        play(340, 430, 4100);
        listener.reset();
        play(280, 0, 1200);
        play(500, 0, 0);
        assertEquals(1, clips.size());
        assertTrue(clips.get(0).length < 16000 / 2);
    }
}
