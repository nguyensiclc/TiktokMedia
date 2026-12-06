package com.mediastudio.render;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SfxTest {

    @Test
    void cleanKeepsKnownKeysOnceAndAtMostTwo() {
        assertEquals(List.of("horse_gallop", "war_drums"),
                SfxLibrary.clean(Arrays.asList(" Horse_Gallop", "laser", "horse_gallop", "war_drums", "arrows", null)));
        assertEquals(List.of(), SfxLibrary.clean(null));
    }

    @Test
    void graphDucksEffectsUnderTheVoiceAndFadesAtTheSceneEnd() {
        String one = RenderService.sfxGraph(List.of(2), 0.4, 6.0);
        assertTrue(one.contains("[2:a]") && one.contains("volume=0.400") && one.contains("afade=t=out:st=5.400"));
        assertTrue(one.contains("sidechaincompress") && one.endsWith("[a]") && one.contains("[x0]anull[sx]"));
        String two = RenderService.sfxGraph(List.of(3, 4), 0.4, 6.0);
        assertTrue(two.contains("[3:a]") && two.contains("[4:a]") && two.contains("amix=inputs=2") && two.contains("volume=0.300"));
    }
}
