package app.voxcall.phone;

import android.content.Intent;
import android.media.AudioFormat;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Main-thread adapter for completed, mono 16 kHz utterances. No network fallback. */
final class AndroidSpeech implements AutoCloseable {
    private final VoiceLanguage lang;
    private final Map<String,Command> grammar;
    private final Consumer<Command> command;
    private final Consumer<String> permanentError;
    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    private Session active;
    private short[] pending;
    private long pendingAt;
    private int failures;
    private boolean closed;

    static boolean available() {
        if (Build.VERSION.SDK_INT < 33) return false;
        try { return SpeechRecognizer.isOnDeviceRecognitionAvailable(Vox.app); }
        catch (RuntimeException unavailable) { return false; }
    }

    static Intent request(VoiceLanguage lang) {
        return new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE,lang.tag)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,false)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,1);
    }

    AndroidSpeech(VoiceLanguage lang, Map<String,Command> grammar, Consumer<Command> command,
                  Consumer<String> permanentError) {
        this.lang = lang;
        this.grammar = new LinkedHashMap<>(grammar);
        this.command = command;
        this.permanentError = permanentError;
    }

    void submit(short[] samples) {
        if (closed || samples == null || samples.length == 0) return;
        // Bound the backlog during conversation. Never replay an old utterance.
        if (active != null) {
            pending = samples.clone();
            pendingAt = SystemClock.elapsedRealtime();
            return;
        }
        if (!available()) { unavailable(); return; }
        active = new Session();
        active.start(samples.clone());
    }

    private void unavailable() {
        close();
        permanentError.accept(lang.name + " voice unavailable. Teach phrases in Settings.");
    }

    @Override public void close() {
        closed = true;
        pending = null;
        if (active != null) active.release();
        writer.shutdownNow();
    }

    // A separate listener per request prevents a delayed callback from being
    // interpreted as a command for a different utterance or call phase.
    private final class Session implements RecognitionListener {
        private SpeechRecognizer recognizer;
        private ParcelFileDescriptor.AutoCloseInputStream reader;
        private ParcelFileDescriptor output;
        private volatile boolean cancelled, sent;
        private final Runnable timeout = () -> finish(null,true);

        void start(short[] samples) {
            try {
                recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(Vox.app);
                recognizer.setRecognitionListener(this);
                ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
                output = pipe[1];
                reader = new ParcelFileDescriptor.AutoCloseInputStream(pipe[0]);
                Intent intent = request(lang)
                        .putStringArrayListExtra(RecognizerIntent.EXTRA_BIASING_STRINGS,new ArrayList<>(grammar.keySet()))
                        .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE,pipe[0])
                        .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING,AudioFormat.ENCODING_PCM_16BIT)
                        .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT,1)
                        .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE,16000);
                Vox.app.main.postDelayed(timeout,7000);
                recognizer.startListening(intent);
                writer.execute(() -> send(samples));
            } catch (IOException | RuntimeException error) {
                finish(null,true);
            }
        }

        private void send(short[] samples) {
            // A provider may ignore EXTRA_AUDIO_SOURCE. Avoid a blocked worker
            // if its end of the pipe never drains. Closing the writer sends EOF.
            try (ParcelFileDescriptor out = output) {
                byte[] pcm = new byte[samples.length * 2];
                ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(samples);
                StructPollfd fd = new StructPollfd();
                fd.fd = out.getFileDescriptor();
                fd.events = (short) OsConstants.POLLOUT;
                StructPollfd[] writable = {fd};
                Os.fcntlInt(fd.fd,OsConstants.F_SETFL,OsConstants.O_NONBLOCK);
                int offset = 0;
                while (!cancelled && offset < pcm.length) {
                    try {
                        offset += Os.write(fd.fd,pcm,offset,pcm.length-offset);
                    } catch (ErrnoException e) {
                        if (e.errno != OsConstants.EAGAIN) throw e;
                        Os.poll(writable,250);
                    }
                }
                sent = !cancelled;
            } catch (IOException | ErrnoException | RuntimeException error) {
                if (!cancelled) Vox.app.main.post(() -> finish(null,true));
            }
        }

        // Some providers ignore the supplied audio and open their own mic.
        // Treat an untouched pipe as a provider error, even on "no match".
        private boolean consumed() {
            try { return sent && reader.available() == 0; }
            catch (IOException error) { return false; }
        }

        @Override public void onResults(Bundle results) {
            if (active != this) return;
            if (!consumed()) { finish(null,true); return; }
            ArrayList<String> texts = results == null ? null :
                    results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            String text = texts == null || texts.isEmpty() ? null : texts.get(0);
            finish(text == null ? null : grammar.get(Command.normalize(text,lang)),false);
        }

        @Override public void onError(int error) {
            if (active != this) return;
            switch (error) {
                case SpeechRecognizer.ERROR_NO_MATCH:
                case SpeechRecognizer.ERROR_SPEECH_TIMEOUT:
                    finish(null,!consumed());
                    break;
                case SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED:
                case SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE:
                case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                case SpeechRecognizer.ERROR_NETWORK:
                case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                    unavailable();
                    break;
                default:
                    finish(null,true);
            }
        }

        private void finish(Command match, boolean failed) {
            if (active != this) return;
            release();
            failures = failed ? failures + 1 : 0;
            if (failures >= 3) { unavailable(); return; }
            if (match != null) command.accept(match);
            short[] next = pending;
            pending = null;
            if (!closed && next != null && SystemClock.elapsedRealtime() - pendingAt < 1500)
                submit(next);
        }

        void release() {
            active = null;
            cancelled = true;
            Vox.app.main.removeCallbacks(timeout);
            if (reader != null) try { reader.close(); } catch (IOException ignored) {}
            if (output != null) try { output.close(); } catch (IOException ignored) {}
            if (recognizer != null) {
                try { recognizer.destroy(); } catch (RuntimeException ignored) {}
            }
        }

        @Override public void onReadyForSpeech(Bundle params) {}
        @Override public void onBeginningOfSpeech() {}
        @Override public void onRmsChanged(float rms) {}
        @Override public void onBufferReceived(byte[] buffer) {}
        @Override public void onEndOfSpeech() {}
        @Override public void onPartialResults(Bundle partial) {}
        @Override public void onEvent(int type, Bundle params) {}
    }
}
