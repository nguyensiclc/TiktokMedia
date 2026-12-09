package com.mediastudio.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mediastudio.project.Scene;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PacingTest {
    private final ObjectMapper json = new ObjectMapper();

    private Scene read(String node) throws Exception {
        var n = json.readTree(node);
        Scene s = new Scene();
        s.narration = n.path("narration").asText("");
        AgentService.readPacing(s, n);
        return s;
    }

    @Test
    void storyboardPausesAndWordlessScenesAreRead() throws Exception {
        Scene a = read("{\"narration\":\"Trống trận vang lên\",\"lead\":1.5,\"hold\":0.8}");
        assertEquals(1.5, a.lead);
        assertEquals(0.8, a.hold);
        Scene b = read("{\"narration\":\"Không chờ\"}");
        assertNull(b.lead);
        assertNull(b.hold);
        Scene c = read("{\"narration\":\"\",\"duration\":10,\"lead\":2}");
        assertTrue(c.silent());
        assertEquals(AgentService.SILENT_MAX, c.duration);
        assertNull(c.lead);
        assertEquals(AgentService.SILENT_MIN, read("{\"narration\":\"\",\"duration\":0.5}").duration);
    }

    @Test
    void lengthWarningCountsPausesAndWordlessScenes() {
        List<Scene> scenes = new ArrayList<>();
        for (int i = 0; i < 18; i++) {
            Scene s = new Scene();
            s.narration = "chữ ".repeat(32).trim();       // 576 words ≈ 149 s: fits alone
            scenes.add(s);
        }
        assertNull(AgentService.longNarrationWarning(scenes));
        for (int i = 0; i < 6; i++) {                      // 6 wordless 5 s scenes push it to about 179 s
            Scene s = new Scene();
            s.narration = "";
            s.duration = 5.0;
            scenes.add(s);
        }
        assertNotNull(AgentService.longNarrationWarning(scenes));
    }

    @Test
    void promptExplainsLeadHoldAndWordlessScenes() {
        String h = AgentPrompts.pacingRules("history", 18);
        assertTrue(h.contains("\"lead\"") && h.contains("\"hold\"") && h.contains("WORDLESS") && h.contains("15 seconds"));
        assertTrue(h.contains("MUST include 1 or 2 WORDLESS"));
        assertTrue(h.contains("WORDLESS SCENES ARE EXTRA") && h.contains("18 + 2 = 20"), h);
        String story = AgentPrompts.pacingRules("story", 12);
        assertFalse(story.contains("15 seconds"));
        assertFalse(story.contains("MUST include"));
        assertTrue(story.contains("may also add a few WORDLESS"));
    }
}
