package app.voxcall.phone;

import java.util.Map;
import java.util.function.Consumer;

/** Audio stays with the same mic owner across ringing, active and held call phases. */
final class IndicEar extends MicInput {
    private AndroidSpeech engine;
    private boolean blocked;

    void start(Map<String,Command> grammar, Consumer<String> status, Consumer<Command> onCommand,
               Runnable onFailure) {
        stop();
        boolean trained = VoiceSamples.taughtOnly();
        Map<Command,byte[][]> samples = trained ? VoiceSamples.load(grammar) : null;
        VoiceLanguage language = app.language();
        if (trained && samples.isEmpty()) {
            status.accept("Teach commands for this stage in Settings");
            return;
        }
        final int id = generation;
        if (!trained) {
            if (!AndroidSpeech.available()) {
                status.accept("Teach " + language.name + " phrases in Settings");
                return;
            }
            try {
                engine = new AndroidSpeech(language,grammar,
                        c -> { if (!blocked && id == generation) onCommand.accept(c); },
                        problem -> { if (id == generation) { stop(); status.accept(problem); } });
            } catch (RuntimeException unavailable) {
                status.accept("Teach " + language.name + " phrases in Settings");
                return;
            }
        }
        capture(id,message -> {
            blocked = BLOCKED.equals(message);
            status.accept(message);
        },pcm -> {
            if (trained) {
                Command match = VoicePattern.match(VoicePattern.extract(pcm),samples);
                if (match != null) deliver(id,() -> { if (!blocked) onCommand.accept(match); });
            } else deliver(id,() -> { if (engine != null && !blocked) engine.submit(pcm); });
        },onFailure);
    }

    void learn(Consumer<String> status, Consumer<byte[]> result, Runnable onFailure) {
        stop();
        final int id = generation;
        capture(id,status,pcm -> {
            byte[] pattern = VoicePattern.extract(pcm);
            deliver(id,() -> { stop(); result.accept(pattern); });
        },onFailure);
    }

    private void capture(int id,Consumer<String> status,Consumer<short[]> submit,Runnable onFailure) {
        worker.execute(() -> {
            Utterance detector = new Utterance();
            try {
                read(id,status,detector::reset,(data,n) -> detector.accept(data,n,submit));
            } catch (Exception | LinkageError failure) { deliver(id,onFailure); }
        });
    }

    @Override void stop() {
        super.stop();
        blocked = false;
        if (engine != null) { engine.close(); engine = null; }
    }

    void close() { stop(); worker.shutdown(); }
}
