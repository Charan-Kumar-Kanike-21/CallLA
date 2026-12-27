package app.voxcall.phone;

import java.util.Arrays;
import java.util.Map;
import java.util.zip.CRC32;

/** Small, speaker-dependent phrase matcher. Not a speaker authentication mechanism. */
final class VoicePattern {
    private static final int WINDOW = 400, STEP = 200, FFT = 512, BANDS = 20;
    private static final int MIN_FRAMES = 13, MAX_FRAMES = 319;
    private static final int HEADER = 5; // version and checksum
    private static final double[] HANN = new double[WINDOW];
    private static final double[] SIN = new double[FFT / 2], COS = new double[FFT / 2];
    private static final int[] EDGE = new int[BANDS + 2];

    static {
        for (int i = 0; i < WINDOW; i++) HANN[i] = .5 - .5 * Math.cos(2 * Math.PI * i / (WINDOW - 1));
        for (int i = 0; i < FFT / 2; i++) {
            SIN[i] = Math.sin(2 * Math.PI * i / FFT);
            COS[i] = Math.cos(2 * Math.PI * i / FFT);
        }
        // Triangular filters on a mel scale from 100 to 7400 Hz.
        for (int i = 0; i < EDGE.length; i++) {
            double hz = 800 * Math.pow(8100.0 / 800, (double) i / (BANDS + 1)) - 700;
            EDGE[i] = (int) Math.round(hz * FFT / 16000);
        }
    }

    static byte[] extract(short[] samples) {
        if (samples == null || samples.length < 4000 || samples.length > 64000) return null;
        int frames = 1 + (samples.length - WINDOW) / STEP;
        double[] power = new double[frames];
        double peak = 0;
        for (int f = 0; f < frames; f++) {
            double sum = 0, squares = 0;
            for (int i = f * STEP; i < f * STEP + WINDOW; i++) {
                double x = samples[i];
                sum += x;
                squares += x * x;
            }
            power[f] = (squares - sum * sum / WINDOW) / WINDOW;
            peak = Math.max(peak, power[f]);
        }
        if (peak < 120 * 120) return null;
        double gate = Math.max(45 * 45, peak * .002);
        int first = frames, last = 0, voiced = 0;
        for (int i = 0; i < frames; i++) {
            if (power[i] < gate) continue;
            first = Math.min(first, i);
            last = i;
            voiced++;
        }
        if (voiced < MIN_FRAMES) return null;
        int count = last - first + 1;
        double[] re = new double[FFT], im = new double[FFT];
        double[] bands = new double[BANDS], mean = new double[BANDS];
        byte[] pattern = new byte[HEADER + count * BANDS];
        double variation = 0;
        for (int f = first; f <= last; f++) {
            Arrays.fill(re, 0);
            Arrays.fill(im, 0);
            for (int i = 0; i < WINDOW; i++) {
                int j = f * STEP + i;
                re[i] = HANN[i] * (samples[j] - (j == 0 ? 0 : .97 * samples[j - 1]));
            }
            spectrum(re, im);
            double avg = 0;
            for (int b = 0; b < BANDS; b++) {
                int lo = EDGE[b], mid = EDGE[b + 1], hi = EDGE[b + 2];
                double energy = 0;
                for (int k = lo; k < mid; k++) energy += re[k] * (k - lo) / (mid - lo);
                for (int k = mid; k < hi; k++) energy += re[k] * (hi - k) / (hi - mid);
                bands[b] = 10 * Math.log10(Math.max(peak * .02, energy / (hi - lo)));
                avg += bands[b] / BANDS;
            }
            double level = 3 * Math.log10(Math.max(.0001, power[f] / peak));
            for (int b = 0; b < BANDS; b++) {
                int index = HEADER + (f - first) * BANDS + b;
                int value = (int) Math.round(bands[b] - avg + level);
                pattern[index] = (byte) value;
                mean[b] += (double) value / count;
                variation += (double) value * value;
            }
        }
        for (double m : mean) variation -= count * m * m;
        if (variation < count * BANDS * 12) return null; // stationary noise or tone
        // Partial log-spectrum mean subtraction reduces microphone coloration.
        for (int i = HEADER; i < pattern.length; i++)
            pattern[i] -= (byte) Math.round(.4 * mean[(i - HEADER) % BANDS]);
        pattern[0] = 1;
        checksum(pattern, true);
        return pattern;
    }

    private static void spectrum(double[] re, double[] im) {
        for (int i = 1, j = 0; i < FFT; i++) {
            int bit = FFT / 2;
            while ((j & bit) != 0) {
                j ^= bit;
                bit >>= 1;
            }
            j ^= bit;
            if (i < j) {
                double temp = re[i];
                re[i] = re[j];
                re[j] = temp;
            }
        }
        for (int half = 1; half < FFT; half *= 2) {
            for (int start = 0; start < FFT; start += 2 * half) {
                for (int i = start; i < start + half; i++) {
                    int j = i + half, k = (i - start) * (FFT / (2 * half));
                    double r = re[j] * COS[k] + im[j] * SIN[k];
                    double v = im[j] * COS[k] - re[j] * SIN[k];
                    re[j] = re[i] - r;
                    im[j] = im[i] - v;
                    re[i] += r;
                    im[i] += v;
                }
            }
        }
        for (int i = 0; i < FFT / 2; i++) re[i] = re[i] * re[i] + im[i] * im[i];
    }

    private static boolean checksum(byte[] data, boolean write) {
        CRC32 crc = new CRC32();
        crc.update(data, HEADER, data.length - HEADER);
        for (int i = 1; i < HEADER; i++) {
            byte part = (byte) (crc.getValue() >>> (8 * (i - 1)));
            if (write) data[i] = part;
            else if (data[i] != part) return false;
        }
        return true;
    }

    private static boolean valid(byte[] p) {
        return p != null && p.length >= HEADER + MIN_FRAMES * BANDS
                && p.length <= HEADER + MAX_FRAMES * BANDS && (p.length - HEADER) % BANDS == 0
                && p[0] == 1 && checksum(p, false);
    }

    // Banded dynamic time warping. Charge both frames for a diagonal step so
    // every complete path has the same weight. Penalize stretches slightly.
    private static double distance(byte[] a, byte[] b) {
        int n = (a.length - HEADER) / BANDS, m = (b.length - HEADER) / BANDS;
        if (Math.max(n,m) > 1.65 * Math.min(n,m)) return Double.POSITIVE_INFINITY;
        double[] prev = new double[m + 1], row = new double[m + 1];
        Arrays.fill(prev, Double.POSITIVE_INFINITY);
        prev[0] = 0;
        int radius = 3 + m / 5;
        for (int i = 1; i <= n; i++) {
            Arrays.fill(row, Double.POSITIVE_INFINITY);
            int center = i * m / n;
            for (int j = Math.max(1, center - radius); j <= Math.min(m, center + radius); j++) {
                int cost = 0;
                for (int k = HEADER; k < HEADER + BANDS; k++) {
                    int d = a[(i - 1) * BANDS + k] - b[(j - 1) * BANDS + k];
                    cost += d * d;
                }
                double rms = Math.sqrt((double) cost / BANDS);
                row[j] = rms + Math.min(prev[j - 1] + rms, Math.min(row[j - 1], prev[j]) + .7);
            }
            double[] swap = prev;
            prev = row;
            row = swap;
        }
        return prev[m] / (n + m);
    }

    static boolean similar(byte[] a, byte[] b) {
        return valid(a) && valid(b) && distance(a, b) <= 4.6;
    }

    static Command match(byte[] query, Map<Command,byte[][]> templates) {
        if (!valid(query) || templates == null) return null;
        Command result = null;
        double best = Double.POSITIVE_INFINITY, second = best;
        for (Map.Entry<Command,byte[][]> e : templates.entrySet()) {
            byte[][] p = e.getValue();
            if (p == null || p.length != 2 || !valid(p[0]) || !valid(p[1])) continue;
            double x = distance(query, p[0]), y = distance(query, p[1]);
            double score = (x + y) / 2;
            if (score < best) {
                second = best;
                best = score;
                result = e.getKey();
            } else second = Math.min(second, score);
        }
        if (result == null || best > 4.6 || second <= best * 1.10 + .1) return null;
        // Tighten the cutoff for consistent examples, especially if only
        // one command has been taught and no competing phrase is available.
        byte[][] pair = templates.get(result);
        double reference = distance(pair[0], pair[1]);
        return reference <= 4.6 && best <= Math.max(3.0, reference + .60) ? result : null;
    }
}
