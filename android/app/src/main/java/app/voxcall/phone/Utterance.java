package app.voxcall.phone;

import java.util.Arrays;
import java.util.function.Consumer;

/** Split short commands at a pause. Never classify the tail of a long conversation as a command. */
final class Utterance {
    private static final int FRAME = 320, PRE = FRAME * 7;
    private final short[] frame = new short[FRAME], pcm = new short[64000];
    private int fill, used, quiet, speech;
    private boolean overrun;
    private double background = 45;
    private double minRms = Double.POSITIVE_INFINITY, maxRms;
    private int nRms;

    void reset() {
        fill = used = quiet = speech = 0;
        background = 45;
        minRms = Double.POSITIVE_INFINITY;
        maxRms = nRms = 0;
        overrun = false;
    }

    void accept(short[] input,int count,Consumer<short[]> finished) {
        int pos = 0;
        while (pos < count) {
            int n = Math.min(FRAME - fill,count - pos);
            System.arraycopy(input,pos,frame,fill,n);
            fill += n;
            pos += n;
            if (fill < FRAME) continue;
            fill = 0;
            double energy = 0, sum = 0;
            for (short x : frame) { energy += x * x; sum += x; }
            double rms = Math.sqrt(Math.max(0,energy / FRAME - sum*sum/(FRAME*FRAME)));
            // A near-constant 120 ms block probably represents background.
            // Re-estimate even while loud to recover from a noisy startup.
            minRms = Math.min(minRms, rms);
            maxRms = Math.max(maxRms, rms);
            if (++nRms == 6) {
                if (maxRms <= 750 && maxRms <= minRms * 1.25) {
                    background = minRms;
                    if (speech < 6) speech = quiet = 0;
                }
                minRms = Double.POSITIVE_INFINITY;
                maxRms = nRms = 0;
            }
            boolean loud = rms > Math.max(130,background * 2.7);
            if (speech == 0 && !loud) {
                background = .94 * background + .06 * rms;
                if (used >= PRE) {
                    System.arraycopy(pcm,used-(PRE-FRAME),pcm,0,PRE-FRAME);
                    used = PRE-FRAME;
                }
            }
            if (used + FRAME <= pcm.length) {
                System.arraycopy(frame,0,pcm,used,FRAME);
                used += FRAME;
            } else overrun = true;
            if (loud) { speech++; quiet = 0; }
            else if (speech > 0 && ++quiet >= 22) {
                if (speech >= 7 && !overrun) finished.accept(Arrays.copyOf(pcm,used - 16*FRAME));
                speech = quiet = used = 0;
                overrun = false;
            }
        }
    }
}
