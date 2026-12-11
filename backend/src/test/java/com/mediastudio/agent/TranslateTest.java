package com.mediastudio.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mediastudio.project.Project;
import com.mediastudio.project.Scene;
import com.mediastudio.render.SfxCue;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TranslateTest {
    private Project project() {
        Project p = new Project();
        p.topic = "Người xưa biết giờ";
        p.scenes.clear();
        Scene a = new Scene();
        a.id = "a1";
        a.narration = "Không đồng hồ. Gà gáy báo sáng.";
        a.sfx.add(new SfxCue("rooster", "Gà gáy", null));
        Scene b = new Scene();
        b.id = "b2";
        b.narration = "";
        p.scenes.add(a);
        p.scenes.add(b);
        return p;
    }

    @Test
    void promptListsNarratedScenesAndCues() throws Exception {
        String s = TranslateService.prompt(project());
        assertTrue(s.contains("- id: a1"));
        assertTrue(s.contains("sound \"rooster\" starts at: Gà gáy"));
        assertFalse(s.contains("- id: b2"));
    }

    @Test
    void applyPutsEnglishInPlace() throws Exception {
        Project p = project();
        var j = new ObjectMapper().readTree("""
                {"name":"Telling time","topic":"How people told time","scenes":[
                 {"id":"a1","narration":"No clocks. The rooster crowed at dawn.","sfx":[{"key":"rooster","at":"rooster crowed"}]}]}""");
        TranslateService.apply(p, j);
        assertEquals("No clocks. The rooster crowed at dawn.", p.scenes.get(0).narration);
        assertEquals("rooster crowed", p.scenes.get(0).sfx.get(0).at);
        assertEquals("[EN] Telling time", p.name);
        assertEquals("How people told time", p.topic);
    }

    @Test
    void missingSceneFails() throws Exception {
        var j = new ObjectMapper().readTree("{\"scenes\":[]}");
        assertThrows(IllegalStateException.class, () -> TranslateService.apply(project(), j));
    }
}
