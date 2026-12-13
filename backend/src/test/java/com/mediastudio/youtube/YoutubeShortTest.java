package com.mediastudio.youtube;

import com.mediastudio.agent.AgentPromptsAccess;
import com.mediastudio.project.Project;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class YoutubeShortTest {

    @Test
    void shortIsAQuickStickFigureExplainerForYoutube() {
        Project p = new Project();
        p.applyKind("youtube-short");
        assertEquals("9:16", p.aspect);
        assertEquals("explainer", p.niche);
        assertFalse(p.slides);
        assertFalse(p.crossfade);
        assertTrue(p.boldText(), "Shorts get the bold caption style");
        assertTrue(p.youtube());
        assertTrue(p.short_());
        assertTrue(Project.youtubeKind("youtube-short"));
        assertFalse(Project.youtubeKind("tiktok-video"));
    }

    @Test
    void shortScriptIsAboutThirtySeconds() {
        String vi = AgentPromptsAccess.shortRules(7, false);
        assertTrue(vi.contains("about 30 seconds"));
        assertTrue(vi.contains("about 85 words"));
        assertTrue(vi.contains("ONE IDEA ONLY"));
        assertTrue(vi.contains("No list"));
        assertTrue(vi.contains("No wordless scenes"));
        assertTrue(vi.contains("At most 2 sounds in the whole Short"), "sounds are rare in a Short");
        assertTrue(vi.contains("KNOWLEDGE FIRST"), "every scene teaches a fact");
        assertTrue(vi.contains("\"emphasis\""), "each scene names its key words");
        assertTrue(AgentPromptsAccess.shortRules(7, true).contains("about 70 words"));
    }

    @Test
    void shortTextsHaveShortsHashtagAndNoThumbnail() {
        Project p = new Project();
        p.applyKind("youtube-short");
        String s = YoutubeService.shortMetaPrompt(p, "Xuyên Không Cùng Que", "1. [0:00] Hỏi?", "0:31");
        assertTrue(s.contains("YouTube SHORT"));
        assertTrue(s.contains("\"#Shorts\""));
        assertFalse(s.contains("chapters"));
        assertFalse(s.contains("thumbnail"));
    }

    @Test
    void englishShortsAreWrittenForUsViewers() {
        assertTrue(AgentPromptsAccess.shortRules(7, true).contains("viewers in the United States"));
        assertFalse(AgentPromptsAccess.shortRules(7, false).contains("United States"));
        Project p = new Project();
        p.applyKind("youtube-short");
        p.applyLanguage("en");
        assertTrue(YoutubeService.shortMetaPrompt(p, "Time Travel with Que", "1. [0:00] Why?", "0:30")
                .contains("Audience: viewers in the United States"));
    }

    @Test
    void keyWordsAreReadAsAStringOrAList() throws Exception {
        var m = new com.fasterxml.jackson.databind.ObjectMapper();
        assertEquals("4 cows, manure", com.mediastudio.agent.AgentServiceAccess.emphasis(m.readTree("[\"4 cows\", \" manure \"]")));
        assertEquals("ammonia", com.mediastudio.agent.AgentServiceAccess.emphasis(m.readTree("\"ammonia\"")));
        assertNull(com.mediastudio.agent.AgentServiceAccess.emphasis(m.readTree("[]")));
    }
}
