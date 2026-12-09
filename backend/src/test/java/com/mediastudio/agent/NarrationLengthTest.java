package com.mediastudio.agent;

import com.mediastudio.project.Scene;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NarrationLengthTest {

    private static List<Scene> scenes(int count, int words) {
        List<Scene> l = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Scene s = new Scene();
            s.narration = "chữ ".repeat(words).trim();
            l.add(s);
        }
        return l;
    }

    @Test
    void shortLinesPassAndLongOnesAreNamed() {
        assertNull(AgentService.longNarrationWarning(scenes(18, 32)));
        List<Scene> l = scenes(18, 32);
        l.get(4).narration = "chữ ".repeat(40).trim();
        String w = AgentService.longNarrationWarning(l);
        assertTrue(w != null && w.contains("[5]"));
        String all = AgentService.longNarrationWarning(scenes(18, 36));
        assertTrue(all != null && all.contains("648 chữ"));
        String tooLong = AgentService.longNarrationWarning(scenes(20, 33));   // 660 words ≈ 171 s, no line over 35
        assertTrue(tooLong != null && tooLong.contains("660 chữ") && !tooLong.contains("cảnh quá"));
    }

    @Test
    void historyPromptHasAHardWordLimit() {
        String h = AgentPrompts.storyboard("Bạch Đằng 938", 18, "Vietnamese", "", "9:16", List.of(), false, "history");
        assertTrue(h.contains("HARD LIMIT: at most 32 words per scene") && h.contains("about 4 words per second"));
    }
}
