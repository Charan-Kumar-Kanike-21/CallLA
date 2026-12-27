package app.voxcall.phone;

import android.content.SharedPreferences;
import android.util.Base64;
import java.util.EnumMap;
import java.util.Map;

/** Only two sets of acoustic features per taught phrase, in private storage excluded from backup. */
final class VoiceSamples {
    private static SharedPreferences data() {
        return Vox.app.getSharedPreferences("patterns-" + Vox.app.language().tag,0);
    }

    static boolean taughtOnly() {
        return Vox.app.language() != VoiceLanguage.ENGLISH && data().getBoolean("usePatterns",false);
    }

    static void usePatterns(boolean enabled) { data().edit().putBoolean("usePatterns",enabled).apply(); }

    private static String key(Command cmd, int phase) {
        return cmd == Command.DECLINE && phase != Command.RINGING && !Vox.app.prefix().isEmpty()
                ? "inCallDecline" : cmd.name();
    }
    static boolean has(Command cmd, int phase) { return data().contains(key(cmd,phase)); }

    static void remember(Command cmd,int phase,byte[] first,byte[] second) {
        data().edit().putString(key(cmd,phase),Base64.encodeToString(first,Base64.NO_WRAP)
                + "." + Base64.encodeToString(second,Base64.NO_WRAP)).putBoolean("usePatterns",true).apply();
    }

    static Map<Command,byte[][]> load(Map<String,Command> grammar) {
        EnumMap<Command,byte[][]> result = new EnumMap<>(Command.class);
        int phase = grammar.containsValue(Command.ANSWER) ? Command.RINGING : Command.ACTIVE;
        for (Command c : grammar.values()) {
            String value = data().getString(key(c,phase),"");
            String[] pair = value.split("\\.");
            if (pair.length != 2) continue;
            try {
                result.put(c,new byte[][]{Base64.decode(pair[0],Base64.NO_WRAP),Base64.decode(pair[1],Base64.NO_WRAP)});
            } catch (IllegalArgumentException malformed) { /* Teach this phrase again. */ }
        }
        return result;
    }

    static void invalidate(EnumMap<Command,String> next,String prefix,String code) {
        Vox app = Vox.app;
        if (app.language() == VoiceLanguage.ENGLISH) return;
        SharedPreferences.Editor edit = data().edit();
        boolean prefixChanged = !app.prefix().equals(prefix);
        EnumMap<Command,String> old = app.phrases();
        for (Command c : Command.values()) {
            if (!next.get(c).equals(old.get(c)) || (c == Command.ANSWER && !code.equals(app.code()))
                    || (prefixChanged && (c.phases & Command.RINGING) == 0)) edit.remove(c.name());
        }
        if (prefixChanged || !next.get(Command.DECLINE).equals(old.get(Command.DECLINE))) edit.remove("inCallDecline");
        edit.apply();
    }

    static void clear() { data().edit().clear().apply(); }
}
