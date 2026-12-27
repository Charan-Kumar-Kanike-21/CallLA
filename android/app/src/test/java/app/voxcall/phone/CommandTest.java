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
}
