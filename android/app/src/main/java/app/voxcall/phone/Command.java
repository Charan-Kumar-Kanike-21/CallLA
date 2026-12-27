package app.voxcall.phone;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Phase-specific exact matches. Never accept a substring such as "mute" inside "unmute". */
enum Command {
    ANSWER("Answer", "answer it", 1),
    DECLINE("Decline", "reject it", 1),
    QUIET("Silence ringing", "quiet", 1),
    SPEAKER("Speaker on", "on speaker", 2),
    PRIVATE("Speaker off", "off speaker", 2),
    MUTE("Mute", "mute", 2),
    UNMUTE("Unmute", "unmute", 2),
    HOLD("Hold", "hold call", 2),
    RESUME("Resume", "resume call", 4),
    END("Hang up", "end call", 6);

    static final int RINGING = 1, ACTIVE = 2, HELD = 4;
    static final String[] DIGITS = {"zero","one","two","three","four","five","six","seven","eight","nine"};
    final String label, phrase;
    final int phases;

    Command(String label, String phrase, int phases) {
        this.label = label;
        this.phrase = phrase;
        this.phases = phases;
    }

    static String normalize(String text) {
        StringBuilder b = new StringBuilder();
        for (char c : text.toLowerCase(Locale.US).toCharArray()) {
            if (c >= '0' && c <= '9') b.append(' ').append(DIGITS[c - '0']).append(' ');
            else if (c >= 'a' && c <= 'z' || c == '\'') b.append(c);
            else b.append(' ');
        }
        return b.toString().trim().replaceAll(" +", " ").replaceAll("\\bunmute\\b", "un mute");
    }

    static Map<String,Command> grammar(EnumMap<Command,String> phrases, String prefix, String code, int phase) {
        Map<String,Command> map = new LinkedHashMap<>();
        for (Command cmd : values()) {
            if ((cmd.phases & phase) == 0) continue;
            String text = phrases.getOrDefault(cmd, cmd.phrase);
            if (normalize(text).isEmpty()) throw new IllegalArgumentException("Enter a phrase for " + cmd.label);
            if (cmd == ANSWER) text += " " + code;
            if (phase != RINGING) text = prefix + " " + text;
            String key = normalize(text);
            Command previous = map.put(key,cmd);
            if (previous != null) throw new IllegalArgumentException(previous.label + " and " + cmd.label + " need different phrases.");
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
        if (!name.isEmpty()) return "Incoming call from " + name;
        String digits = number.replaceAll("[^0-9]", "");
        int n = digits.length();
        if (n < 2) return "Incoming call from a private number";
        return "Unknown caller, ending in " + DIGITS[digits.charAt(n-2)-'0'] + " " + DIGITS[digits.charAt(n-1)-'0'];
    }
}
