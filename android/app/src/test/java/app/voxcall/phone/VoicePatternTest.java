package app.voxcall.phone;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class VoicePatternTest {
    private static short[] phrase(int pad, int step, int gain, int... notes) {
        short[] s = new short[pad + step * notes.length + 4000];
        for (int i = 0; i < step * notes.length; i++) {
            double theta = 2 * Math.PI * notes[i / step] * i / 16000;
            s[pad + i] = (short) (gain * Math.sin(Math.PI * (i % step) / step)
                    * (Math.sin(theta) + .25 * Math.cos(2 * theta)));
        }
        return s;
    }

    @Test public void rejectsSilenceWeakInputNoiseAndInvalidLengths() {
        assertNull(VoicePattern.extract(null));
        assertNull(VoicePattern.extract(new short[3999]));
        assertNull(VoicePattern.extract(new short[64001]));
        short[] data = new short[16000];
        assertNull(VoicePattern.extract(data));
        Arrays.fill(data, (short) 4300);
        assertNull(VoicePattern.extract(data));
        Random rng = new Random(7);
        for (int i = 0; i < data.length; i++) data[i] = (short)rng.nextInt(4096);
        assertNull(VoicePattern.extract(data));
        assertNull(VoicePattern.extract(phrase(200, 3200, 45, 320, 1680)));
    }

    @Test public void toleratesPaceGainAndSilenceButRequiresDistinctWinner() {
        byte[] first = VoicePattern.extract(phrase(0, 3200, 6000, 320, 960, 1920));
        byte[] second = VoicePattern.extract(phrase(8000, 3800, 12000, 320, 960, 1920));
        byte[] query = VoicePattern.extract(phrase(2100, 3000, 4500, 320, 960, 1920));
        byte[] other = VoicePattern.extract(phrase(400, 3200, 6400, 1920, 960, 320));
        assertNotNull(other);
        assertTrue(VoicePattern.similar(first, second));
        assertFalse(VoicePattern.similar(first, other));
        EnumMap<Command,byte[][]> map = new EnumMap<>(Command.class);
        map.put(Command.ANSWER, new byte[][]{first, second});
        assertEquals(Command.ANSWER, VoicePattern.match(query, map));
        assertNull(VoicePattern.match(other, map));
        map.put(Command.DECLINE, new byte[][]{second, first});
        assertNull(VoicePattern.match(query, map));
    }

    @Test public void damagedOrIncompleteSamplesCannotTriggerCommand() {
        byte[] first = VoicePattern.extract(phrase(0, 3200, 6000, 320, 960, 1920));
        byte[] corrupt = first.clone();
        corrupt[7] ^= 4;
        assertFalse(VoicePattern.similar(first, corrupt));
        EnumMap<Command,byte[][]> map = new EnumMap<>(Command.class);
        map.put(Command.ANSWER, new byte[][]{first, corrupt});
        map.put(Command.DECLINE, new byte[][]{first});
        map.put(Command.QUIET, new byte[][]{null, new byte[10]});
        assertNull(VoicePattern.match(first, map));
        assertNull(VoicePattern.match(corrupt, map));
        assertNull(VoicePattern.match(null, null));
    }
}
