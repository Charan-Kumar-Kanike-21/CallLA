package app.voxcall.phone;

import org.junit.Test;
import java.util.EnumMap;
import java.util.Map;
import static app.voxcall.phone.Command.*;
import static org.junit.Assert.*;

public final class CommandTest {
    private final EnumMap<Command,String> words = new EnumMap<>(Command.class);

    @Test public void defaultsByPhase() {
        for (Command command : values()) {
            for (int phase : new int[]{ RINGING, ACTIVE, HELD }) {
                Map<String,Command> map = grammar(words,"","",phase);
                assertEquals((command.phases & phase) == 0 ? null : command,match(map,command.phrase));
            }
        }
    }
    @Test public void negativesAndPartialSpeechAreNotActions() {
        Map<String,Command> map = grammar(words,"","",ACTIVE);
        assertEquals(UNMUTE,match(map,"un mute"));
        assertEquals(UNMUTE,match(map,"Unmute!"));
        assertEquals(MUTE,match(map,"Mute"));
        assertNull(match(map,"please do not mute"));
        assertNull(match(map,"[unk] mute"));
        assertNull(match(map,"off"));
        assertNull(match(map,"answer it"));
        assertNull(match(map,null));
    }
    @Test public void usersCanRenameEveryCommand() {
        for (Command c : values()) words.put(c,"custom " + c.ordinal());
        for (Command c : values()) {
            int phase = Integer.lowestOneBit(c.phases);
            Map<String,Command> map = grammar(words,"","",phase);
            assertEquals(c,match(map,words.get(c)));
            assertNull(match(map,c.phrase));
        }
        words.put(PRIVATE,"off");
        assertEquals(PRIVATE,match(grammar(words,"","",ACTIVE),"off"));
    }
    @Test public void prefixAndCode() {
        Map<String,Command> ring = grammar(words,"phone","07",RINGING);
        assertNull(match(ring,"answer it"));
        assertNull(match(ring,"answer it zero seven one"));
        assertEquals(ANSWER,match(ring,"Answer it zero seven"));
        Map<String,Command> talk = grammar(words,"phone","07",ACTIVE);
        assertNull(match(talk,"mute"));
        assertEquals(MUTE,match(talk,"phone mute"));
    }
    @Test public void conflicts() {
        words.put(PRIVATE,"on speaker!");
        assertThrows(IllegalArgumentException.class,()->grammar(words,"","",ACTIVE));
        words.put(PRIVATE," ");
        assertThrows(IllegalArgumentException.class,()->grammar(words,"","",ACTIVE));
    }
    @Test public void routeAndMuteStayIndependent() {
        for (boolean on : new boolean[]{true,false}) {
            Map<String,Command> map = grammar(words,"","",ACTIVE);
            filterRoute(map,on);
            assertEquals(on ? PRIVATE : null,match(map,"off speaker"));
            assertEquals(on ? null : SPEAKER,match(map,"on speaker"));
            assertEquals(UNMUTE,match(map,"un mute"));
            assertEquals(MUTE,match(map,"mute"));
            assertNull(match(map,"on mute"));
        }
    }
    @Test public void announcements() {
        assertEquals("Incoming call from Sam",announcement("Sam","+1 555 333 4567"));
        assertEquals("Unknown caller, ending in zero two",announcement("","+1 555 333 4502"));
        assertEquals("Incoming call from a private number",announcement("",""));
    }

    @Test public void declineWorksBeforeAndAfterPickup() {
        for (int phase : new int[]{RINGING,ACTIVE,HELD}) {
            String prefix = phase == RINGING ? "" : "phone ";
            Map<String,Command> map = grammar(words,"phone","27",phase);
            assertEquals(DECLINE,match(map,prefix+"decline"));
            assertEquals(DECLINE,match(map,prefix+"reject it"));
            if (phase != RINGING) {
                assertNull(match(map,"decline"));
                assertNull(match(map,"answer it two seven"));
            }
        }
        words.put(DECLINE,"stop now");
        assertEquals(DECLINE,match(grammar(words,"","",ACTIVE),"stop now"));
        assertNull(match(grammar(words,"","",ACTIVE),"decline"));
        words.put(END,"stop now");
        assertThrows(IllegalArgumentException.class,()->grammar(words,"","",ACTIVE));
    }

    @Test public void allLocalScriptsAndDigits() {
        for (VoiceLanguage lang : VoiceLanguage.values()) {
            assertEquals(lang,VoiceLanguage.from(lang.tag));
            for (Command c : values()) {
                assertTrue(lang + " " + c,valid(lang.phrase(c),lang));
                for (int phase : new int[]{RINGING,ACTIVE,HELD}) {
                    Map<String,Command> map = grammar(words,"","",phase,lang);
                    assertEquals((c.phases & phase) == 0 ? null : c,
                            map.get(normalize(lang.phrase(c) + "!",lang)));
                }
            }
            assertTrue(lang.announcement("Sam","").contains("Sam"));
            assertTrue(lang.announcement("","12307").endsWith(lang.digits[0] + " " + lang.digits[7]));
            assertFalse(lang.announcement("","").isEmpty());
            assertEquals(ANSWER,grammar(words,"","07",RINGING,lang)
                    .get(normalize(lang.phrase(ANSWER) + " " + lang.digits[0]+" "+lang.digits[7],lang)));
        }
        assertEquals("సున్నా ఏడు",normalize("౦౭",VoiceLanguage.TELUGU));
        assertEquals("शून्य सात",normalize("०७",VoiceLanguage.HINDI));
        assertEquals("பூஜ்ஜியம் ஏழு",normalize("௦௭",VoiceLanguage.TAMIL));
        assertEquals("ಸೊನ್ನೆ ಏಳು",normalize("೦೭",VoiceLanguage.KANNADA));
        assertEquals("फोन",normalize("फ़ोन",VoiceLanguage.HINDI));
        assertEquals("DECLINE",VoiceLanguage.ENGLISH.key("DECLINE"));
        assertNotEquals(VoiceLanguage.KANNADA.key("code"),VoiceLanguage.TELUGU.key("code"));
    }

    @Test public void customizedIndicCommandsRemainDistinct() {
        VoiceLanguage lang = VoiceLanguage.TELUGU;
        words.put(PRIVATE,"ఆపు");
        Map<String,Command> map = grammar(words,"ఫోన్","",ACTIVE,lang);
        assertEquals(PRIVATE,map.get(normalize("ఫోన్ ఆపు",lang)));
        assertNull(map.get(normalize("ఆపు",lang)));
        assertFalse(valid("!",lang));
        assertFalse(valid("ఆపు",VoiceLanguage.ENGLISH));
        words.put(SPEAKER,"ఆపు");
        assertThrows(IllegalArgumentException.class,()->grammar(words,"","",ACTIVE,lang));
    }
}
