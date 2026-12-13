package com.mediastudio.teardown;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mediastudio.project.Project;
import com.mediastudio.project.Scene;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TeardownTest {
    private final TeardownLibrary library = new TeardownLibrary();

    @Test
    void everyTemplateIsComplete() throws Exception {
        List<TeardownTemplate> all = library.list();
        assertTrue(all.stream().anyMatch(t -> t.id.equals("yale-lock")));
        assertTrue(all.stream().anyMatch(t -> t.id.equals("mousetrap")));
        for (TeardownTemplate t : all) {
            String model = new String(library.file(t.id, "model.py"), java.nio.charset.StandardCharsets.UTF_8);
            assertFalse(model.isBlank(), t.id + " model.py");
            assertFalse(t.facts.isEmpty(), t.id + " facts");
            assertFalse(t.shots.isEmpty(), t.id + " shots");
            assertNotNull(t.name.get("vi"), t.id);
            assertNotNull(t.name.get("en"), t.id);
            for (TeardownTemplate.Shot s : t.shots) {
                assertTrue(s.seconds > 0, t.id + "/" + s.id);
                assertFalse(s.shows == null || s.shows.isBlank(), t.id + "/" + s.id);
                if (s.from != null) assertNotNull(t.shot(s.from), t.id + "/" + s.id + " from " + s.from);
                // a shot Blender renders must be one the model script knows
                else assertTrue(model.contains("SHOT == \"" + s.id + "\"") || model.contains("\"" + s.id + "\""),
                        t.id + "/" + s.id + " is not in model.py");
            }
            if (t.patent != null && t.patent.file != null) {
                assertTrue(library.file(t.id, t.patent.file).length > 1000, t.id + " patent image");
            }
        }
    }

    @Test
    void sourcesAreShotsPatentAndFlow() {
        TeardownTemplate t = library.get("yale-lock");
        assertEquals(List.of("explode", "nokey", "keyin", "turn", "wrong", "assemble",
                "patent-page", "patent-figure", "flow"), t.sources());
    }

    @Test
    void storyboardKeepsEachScenesSource() throws Exception {
        TeardownTemplate t = library.get("yale-lock");
        var root = new ObjectMapper().readTree("""
                {"scenes": [
                  {"narration": "A", "emphasis": ["key pin", "spring"], "shot": "KeyIn", "imagePrompt": "ignored"},
                  {"narration": "B", "shot": "patent-page"},
                  {"narration": "C", "shot": "flow", "imagePrompt": "an Egyptian wooden lock"},
                  {"narration": "D", "shot": "x-ray", "imagePrompt": "a locksmith"},
                  {"narration": "E", "shot": "x-ray"},
                  {"narration": "F", "shot": "turn", "sfx": [{"key": "hit", "at": "F", "length": 1.4}], "sfxLevel": "loud"}
                ]}""");
        List<String> warnings = new ArrayList<>();
        List<Scene> s = TeardownService.scenes(root, t, warnings);
        assertEquals("keyin", s.get(0).teardownShot);
        assertEquals("", s.get(0).imagePrompt, "a 3D scene has no picture description, so Flow skips it");
        assertEquals("key pin, spring", s.get(0).emphasis);
        assertTrue(s.get(0).holdsLastFrame());
        assertEquals("patent-page", s.get(1).teardownShot);
        assertEquals("flow", s.get(2).teardownShot);
        assertEquals("an Egyptian wooden lock", s.get(2).imagePrompt);
        assertFalse(s.get(2).holdsLastFrame());
        assertEquals("flow", s.get(3).teardownShot, "unknown source with a description → Flow");
        assertNull(s.get(4).teardownShot);
        assertEquals(1, s.get(5).sfx.size());
        assertEquals(2, warnings.size());
    }

    @Test
    void tooManyFlowScenesAreFlagged() throws Exception {
        TeardownTemplate t = library.get("yale-lock");
        StringBuilder json = new StringBuilder("{\"scenes\": [");
        for (int i = 0; i < 4; i++) json.append(i > 0 ? "," : "").append("{\"narration\": \"x\", \"shot\": \"flow\", \"imagePrompt\": \"p\"}");
        List<String> warnings = new ArrayList<>();
        TeardownService.scenes(new ObjectMapper().readTree(json + "]}"), t, warnings);
        assertEquals(1, warnings.size());
        assertTrue(warnings.get(0).contains("credit"));
    }

    @Test
    void patentZoomCutsOutTheFigure() {
        TeardownTemplate t = library.get("yale-lock");
        String page = TeardownService.patentFilter(null, t.patent.page, 2320, 3408);
        assertFalse(page.contains("crop="));
        assertTrue(page.contains("zoompan=z='1.12+0.380*on/300'"), page);
        String fig = TeardownService.patentFilter(t.patent.figure, t.patent.figure, 2320, 3408);
        assertTrue(fig.startsWith("[1]crop=640:480:850:935,transpose=1,scale=1080:-2[p];"), fig);
        // the figure (480 wide after turning, 1440 tall at 1080) is centred: focus y = 2 * (240 + 0.354 * 1440),
        // shown 36% down the screen
        assertTrue(fig.contains("1500-ih/zoom*0.36"), fig);
    }

    @Test
    void promptListsTheShotsInTheProjectsLanguage() {
        TeardownTemplate t = library.get("yale-lock");
        Project vi = new Project();
        vi.applyKind("tiktok-video");
        String p = TeardownPrompts.storyboard(t, vi, 10);
        assertTrue(p.contains("Narration language: Vietnamese"));
        assertTrue(p.contains("\"keyin\""));
        assertTrue(p.contains("\"patent-figure\""));
        assertTrue(p.contains("At most 3 flow scenes"));
        assertTrue(p.contains("at most 2 sounds"));
        assertFalse(p.contains("United States"));
        Project en = new Project();
        en.applyKind("youtube-short");
        en.applyLanguage("en");
        assertTrue(TeardownPrompts.storyboard(t, en, 8).contains("United States"));
        assertEquals(8, TeardownService.defaultScenes(en));
        assertEquals(10, TeardownService.defaultScenes(vi));
    }
}
