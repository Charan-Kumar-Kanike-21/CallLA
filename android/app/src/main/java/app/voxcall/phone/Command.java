package app.voxcall.phone;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Phase-specific exact matches. Never accept a substring such as "mute" inside "unmute". */
enum Command {
    ANSWER("Answer", "answer it", 1),
    DECLINE("Decline", "reject it", 7),
    QUIET("Silence ringing", "quiet", 1),
    SPEAKER("Speaker on", "on speaker", 2),
    PRIVATE("Speaker off", "off speaker", 2),
    MUTE("Mute", "mute", 2),
    UNMUTE("Unmute", "unmute", 2),
    HOLD("Hold", "hold call", 2),
    RESUME("Resume", "resume call", 4),
    END("Hang up", "end call", 6);

    static final int RINGING = 1, ACTIVE = 2, HELD = 4;
    final String label, phrase;
    final int phases;

    Command(String label, String phrase, int phases) {
        this.label = label;
        this.phrase = phrase;
        this.phases = phases;
    }

    static String normalize(String text) {
        return normalize(text,VoiceLanguage.ENGLISH);
    }

    static String normalize(String text, VoiceLanguage lang) {
        StringBuilder b = new StringBuilder();
        String n = java.text.Normalizer.normalize(text.toLowerCase(Locale.ROOT),java.text.Normalizer.Form.NFC);
        for (int i=0; i<n.length();) {
            int c = n.codePointAt(i);
            i += Character.charCount(c);
            int digit = Character.digit(c,10);
            int type = Character.getType(c);
            if (digit >= 0) b.append(' ').append(lang.digits[digit]).append(' ');
            else if (Character.isLetter(c) || type == Character.NON_SPACING_MARK
                    || type == Character.COMBINING_SPACING_MARK || c == '\'') b.appendCodePoint(c);
            else if (c != 0x200c && c != 0x200d) b.append(' ');
        }
        String result = b.toString().trim().replaceAll(" +", " ").replaceAll("\\bunmute\\b", "un mute");
        // Hindi dictation commonly omits nukta in loanwords, e.g. फोन and फ़ोन.
        return lang == VoiceLanguage.HINDI ? result.replace("\u093c","") : result;
    }

    static boolean valid(String value, VoiceLanguage lang) {
        if (value.isEmpty()) return true; // Optional fields. grammar() rejects empty commands.
        String allowed = lang == VoiceLanguage.ENGLISH ? "[a-zA-Z0-9' -]+" : "[\\p{L}\\p{M}\\p{Nd}\\u200C\\u200D' -]+";
        return value.matches(allowed) && value.matches(".*[\\p{L}\\p{Nd}].*");
    }

    static Map<String,Command> grammar(EnumMap<Command,String> phrases, String prefix, String code, int phase) {
        return grammar(phrases,prefix,code,phase,VoiceLanguage.ENGLISH);
    }

    static Map<String,Command> grammar(EnumMap<Command,String> phrases, String prefix, String code, int phase,
                                       VoiceLanguage lang) {
        Map<String,Command> map = new LinkedHashMap<>();
        for (Command cmd : values()) {
            if ((cmd.phases & phase) == 0) continue;
            String text = phrases.getOrDefault(cmd, lang.phrase(cmd));
            if (normalize(text,lang).isEmpty()) throw new IllegalArgumentException("Enter a phrase for " + cmd.label);
            if (cmd == ANSWER) text += " " + code;
            if (phase != RINGING) text = prefix + " " + text;
            String key = normalize(text,lang);
            Command previous = map.put(key,cmd);
            if (previous != null) throw new IllegalArgumentException(previous.label + " and " + cmd.label + " need different phrases.");
        }
        if (lang == VoiceLanguage.ENGLISH && DECLINE.phrase.equals(phrases.getOrDefault(DECLINE,DECLINE.phrase))) {
            map.putIfAbsent(normalize((phase == RINGING ? "" : prefix + " ") + "decline"),DECLINE);
        }
        return map;
    }

    static Command match(Map<String,Command> map, String heard) {
        if (heard == null || heard.contains("[unk]")) return null;
        return map.get(normalize(heard));
    }

    // Removing an impossible "on speaker" helps the decoder distinguish "un mute".
    // Keep both mute forms as acoustic alternatives even when one is a no-op.
    static void filterRoute(Map<String,Command> map, boolean speaker) {
        map.values().remove(speaker ? SPEAKER : PRIVATE);
    }

    static String announcement(String name, String number) {
        return VoiceLanguage.ENGLISH.announcement(name,number);
    }
}
