package app.voxcall.phone;

import java.util.Locale;
import java.util.EnumMap;

/** One locale for speech input, the command editor, and caller announcements. */
enum VoiceLanguage {
    ENGLISH("en-US","English","English",
            "Incoming call from %s","Incoming call from a private number","Unknown caller, ending in %s",
            "zero one two three four five six seven eight nine", ""),
    TELUGU("te-IN","Telugu","తెలుగు",
            "%s నుంచి కాల్ వస్తోంది","ప్రైవేట్ నంబర్ నుంచి కాల్ వస్తోంది","తెలియని నంబర్ నుంచి కాల్ వస్తోంది. చివరి అంకెలు %s",
            "సున్నా ఒకటి రెండు మూడు నాలుగు ఐదు ఆరు ఏడు ఎనిమిది తొమ్మిది",
            "కాల్ ఎత్తు|వద్దు|రింగ్ ఆపు|స్పీకర్ ఆన్ చేయి|స్పీకర్ ఆఫ్ చేయి|మ్యూట్ చేయి|అన్‌మ్యూట్ చేయి|హోల్డ్ చేయి|కాల్ కొనసాగించు|కాల్ కట్ చేయి"),
    HINDI("hi-IN","Hindi","हिन्दी",
            "%s का फ़ोन आ रहा है","निजी नंबर से फ़ोन आ रहा है","अनजान नंबर से फ़ोन आ रहा है। आखिरी दो अंक हैं %s",
            "शून्य एक दो तीन चार पाँच छह सात आठ नौ",
            "फ़ोन उठाओ|मना करो|घंटी बंद करो|स्पीकर चालू करो|स्पीकर बंद करो|म्यूट करो|अनम्यूट करो|होल्ड करो|बात जारी रखो|फ़ोन काटो"),
    TAMIL("ta-IN","Tamil","தமிழ்",
            "%s அழைக்கிறார்","மறைக்கப்பட்ட எண்ணிலிருந்து அழைப்பு","தெரியாத எண்ணிலிருந்து அழைப்பு. கடைசி இரண்டு இலக்கங்கள் %s",
            "பூஜ்ஜியம் ஒன்று இரண்டு மூன்று நான்கு ஐந்து ஆறு ஏழு எட்டு ஒன்பது",
            "அழைப்பை எடு|வேண்டாம்|மணியை நிறுத்து|ஸ்பீக்கர் போடு|ஸ்பீக்கர் அணை|மியூட் செய்|அன்மியூட் செய்|காத்திருக்க வை|தொடர்ந்து பேசு|அழைப்பை முடி"),
    KANNADA("kn-IN","Kannada","ಕನ್ನಡ",
            "%s ಅವರಿಂದ ಕರೆ ಬರುತ್ತಿದೆ","ಖಾಸಗಿ ಸಂಖ್ಯೆಯಿಂದ ಕರೆ ಬರುತ್ತಿದೆ","ಅಪರಿಚಿತ ಸಂಖ್ಯೆಯಿಂದ ಕರೆ ಬರುತ್ತಿದೆ. ಕೊನೆಯ ಎರಡು ಅಂಕೆಗಳು %s",
            "ಸೊನ್ನೆ ಒಂದು ಎರಡು ಮೂರು ನಾಲ್ಕು ಐದು ಆರು ಏಳು ಎಂಟು ಒಂಬತ್ತು",
            "ಕರೆ ಸ್ವೀಕರಿಸು|ಬೇಡ|ರಿಂಗ್ ನಿಲ್ಲಿಸು|ಸ್ಪೀಕರ್ ಆನ್ ಮಾಡು|ಸ್ಪೀಕರ್ ಆಫ್ ಮಾಡು|ಮ್ಯೂಟ್ ಮಾಡು|ಅನ್‌ಮ್ಯೂಟ್ ಮಾಡು|ಹೋಲ್ಡ್ ಮಾಡು|ಕರೆ ಮುಂದುವರಿಸು|ಕರೆ ಮುಗಿಸು");

    final String tag, name, label;
    final Locale locale;
    final String[] digits;
    private final String known, hidden, unknown;
    private final EnumMap<Command,String> defaults = new EnumMap<>(Command.class);

    VoiceLanguage(String tag,String name,String nativeName,String known,String hidden,String unknown,
                  String digits,String phrases) {
        this.tag = tag;
        this.name = name;
        this.label = name.equals(nativeName) ? name : nativeName + "  ·  " + name;
        this.locale = Locale.forLanguageTag(tag);
        this.known = known;
        this.hidden = hidden;
        this.unknown = unknown;
        this.digits = digits.split(" ");
        String[] entries = phrases.split("\\|");
        for (Command c : Command.values()) defaults.put(c,phrases.isEmpty() ? c.phrase : entries[c.ordinal()]);
    }

    static VoiceLanguage from(String tag) {
        for (VoiceLanguage lang : values()) if (lang.tag.equalsIgnoreCase(tag)) return lang;
        return ENGLISH;
    }

    String phrase(Command cmd) { return defaults.get(cmd); }
    String key(String setting) { return this == ENGLISH ? setting : tag + "." + setting; }

    String announcement(String contact, String number) {
        if (!contact.isEmpty()) return String.format(locale,known,contact);
        String plain = number.replaceAll("[^0-9]","");
        int n = plain.length();
        if (n < 2) return hidden;
        String last = digits[plain.charAt(n-2)-'0'] + " " + digits[plain.charAt(n-1)-'0'];
        return String.format(locale,unknown,last);
    }
}
