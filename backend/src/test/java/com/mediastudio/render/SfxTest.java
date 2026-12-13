package com.mediastudio.render;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mediastudio.project.Scene;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

class SfxTest {

    @Test
    void builtInSoundsAreKnownKinds() {
        assertTrue(SfxLibrary.KEYS.containsAll(SfxLibrary.BUILTIN.keySet()));
        assertTrue(SfxLibrary.KEYS.containsAll(List.of("whoosh", "hit", "cow", "rain", "blizzard", "wolf_howl")));
    }

    @Test
    void everyKindBelongsToAKnownGroupAndEveryGroupHasKinds() {
        var groups = SfxLibrary.GROUPS.stream().map(SfxLibrary.Group::key).toList();
        for (SfxLibrary.Kind k : SfxLibrary.KINDS) assertTrue(groups.contains(k.group()), k.key());
        for (String g : groups) assertTrue(SfxLibrary.KINDS.stream().anyMatch(k -> k.group().equals(g)), g);
        assertEquals(SfxLibrary.KINDS.size(), SfxLibrary.KEYS.size(), "keys are unique");
        assertTrue(SfxLibrary.promptList().contains("Animals:"));
        assertTrue(SfxLibrary.ambient("cow") && SfxLibrary.ambient("rain") && SfxLibrary.ambient("night"));
        assertFalse(SfxLibrary.ambient("hit") || SfxLibrary.ambient("sword_clash") || SfxLibrary.ambient("shout_charge"));
        assertFalse(SfxLibrary.loops("cow"), "an animal call is never repeated");
        assertTrue(SfxLibrary.loops("rain") && SfxLibrary.loops("wind"));
        assertEquals("cow", SfxLibrary.keyOf(java.nio.file.Path.of("/x/sfx/cow.mp3")));
    }

    @Test
    void cleanKeepsKnownKeysOnceAndAtMostTwo() {
        assertEquals(List.of("horse_gallop", "war_drums"),
                SfxLibrary.clean(Arrays.asList(" Horse_Gallop", "laser", "horse_gallop", "war_drums", "arrows", null)));
        assertEquals(List.of(), SfxLibrary.clean(null));
        assertTrue(SfxLibrary.KEYS.containsAll(List.of("shout_charge", "shout_attack", "shout_slash", "shout_retreat", "shout_flee")));
    }

    @Test
    void cuesAreCleanedAndClamped() {
        List<SfxCue> c = SfxLibrary.cleanCues(Arrays.asList(new SfxCue("Shout_Charge", "  xông lên ", 30.0),
                new SfxCue("laser", null, null), new SfxCue("shout_charge", null, null), null,
                new SfxCue("arrows", " ", 0.2), new SfxCue("fire", null, null)));
        assertEquals(2, c.size());
        assertEquals("shout_charge", c.get(0).key);
        assertEquals("xông lên", c.get(0).at);
        assertEquals(SfxCue.MAX_LENGTH, c.get(0).length);
        assertNull(c.get(1).at);
        assertEquals(SfxCue.MIN_LENGTH, c.get(1).length);
    }

    @Test
    void oldPlainKeysAndNewCuesBothRead() throws Exception {
        Scene s = new ObjectMapper().readValue(
                "{\"sfx\": [\"war_drums\", {\"key\": \"shout_charge\", \"at\": \"xông thẳng\", \"length\": 3}]}", Scene.class);
        assertEquals("war_drums", s.sfx.get(0).key);
        assertNull(s.sfx.get(0).at);
        assertEquals("xông thẳng", s.sfx.get(1).at);
        assertEquals(3.0, s.sfx.get(1).length);
        String back = new ObjectMapper().writeValueAsString(s);
        assertTrue(back.contains("{\"key\":\"war_drums\",\"at\":null,\"length\":null}"));
    }

    @Test
    void aCueStartsAtItsWordsShareOfTheVoice() {
        String n = "Kỵ binh Mông Cổ ào tới, quân Trần hô lớn: Xông lên! rồi lao vào trận.";
        // 16 words; "xông lên" starts at word 10 (0-based), so 10/16 of an 8 s voice = 5 s.
        assertEquals(5.0, SfxCue.start(n, "xông lên", 8.0), 1e-9);
        assertEquals(5.0, SfxCue.start(n, "XÔNG LÊN!", 8.0), 1e-9);
        assertEquals(0, SfxCue.start(n, "không có trong lời", 7.0));
        assertEquals(0, SfxCue.start(n, null, 7.0));
        assertEquals(0, SfxCue.start(n, "kỵ binh", 7.0));
    }

    @Test
    void aSoundRunningOnIntoTheNextSceneIsCutWithoutFades() {
        String head = RenderService.sfxGraph(List.of(new RenderService.SfxPart(2, 0.5, 3.0, 2.0, 0, true, false)));
        assertTrue(head.contains("afade=t=in") && !head.contains("afade=t=out"), head);
        String tail = RenderService.sfxGraph(List.of(new RenderService.SfxPart(2, 0.5, 0, 4.0, 2.0, false, true)));
        assertTrue(tail.contains("atrim=2.000:6.000") && !tail.contains("afade=t=in") && tail.contains("afade=t=out"), tail);
    }

    @Test
    void graphPlaysEachEffectForItsLengthFromItsStart() {
        String one = RenderService.sfxGraph(List.of(new RenderService.SfxPart(2, 0.4, 2.5, 3.0)));
        assertTrue(one.contains("[2:a]") && one.contains("atrim=0:3.000") && one.contains("volume=0.400"));
        assertTrue(one.contains("afade=t=in:st=0") && one.contains("afade=t=out:st=2.200:d=0.80"));
        assertTrue(one.contains("adelay=2500:all=1"));
        assertTrue(one.contains("sidechaincompress") && one.endsWith("[a]") && one.contains("[x0]anull[sx]"));
        String two = RenderService.sfxGraph(List.of(new RenderService.SfxPart(3, 0.3, 0, 2.0),
                new RenderService.SfxPart(4, 0.3, 1.0, 4.0)));
        assertTrue(two.contains("[3:a]") && two.contains("[4:a]") && two.contains("amix=inputs=2"));
        assertTrue(!two.substring(0, two.indexOf("[x0]")).contains("adelay"));
    }

    @Test
    void sceneLevelsScaleTheEffects() {
        assertEquals("soft", SfxLibrary.cleanLevel(" Soft"));
        assertNull(SfxLibrary.cleanLevel("normal"));
        assertNull(SfxLibrary.cleanLevel("deafening"));
        assertTrue(SfxLibrary.gain("soft") < 1 && SfxLibrary.gain(null) == 1 && SfxLibrary.gain("loud") > 1);
    }
}
