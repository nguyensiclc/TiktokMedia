package com.mediastudio.youtube;

import com.mediastudio.project.Project;
import com.mediastudio.voice.KokoroService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EnglishVideoTest {
    @Test
    void projectLanguage() {
        Project p = new Project();
        assertEquals("vi", p.language);
        assertEquals("Vietnamese", p.languageName());
        p.applyLanguage("EN");
        assertTrue(p.english());
        assertEquals("English", p.languageName());
        p.applyLanguage(null);
        assertFalse(p.english());
        assertThrows(IllegalArgumentException.class, () -> p.applyLanguage("fr"));
    }

    @Test
    void uploadUsesTheVideoLanguage() {
        String en = YoutubeService.postPrompt("/v.mp4", null, "/v.srt", "T", "D", "a", "PRIVATE", null, false, true);
        assertTrue(en.contains("video language \"English\" / \"Tiếng Anh\""));
        assertTrue(en.contains("SUBTITLE FILE (.srt, English"));
        assertTrue(en.contains("pick English / Tiếng Anh"));
        assertFalse(en.contains("video language \"Vietnamese\""));
        String vi = YoutubeService.postPrompt("/v.mp4", null, "/v.srt", "T", "D", "a", "PRIVATE", null, false);
        assertTrue(vi.contains("video language \"Vietnamese\" / \"Tiếng Việt\""));
    }

    @Test
    void metaTextsInTheVideoLanguage() {
        Project p = new Project();
        p.applyLanguage("en");
        assertTrue(YoutubeService.metaPrompt(p, "", "1 [0:00] Hi", "1:00").contains("Language: English."));
    }

    @Test
    void kokoroVoices() {
        assertTrue(KokoroService.isVoice("am_michael"));
        assertFalse(KokoroService.isVoice("Hải Đăng"));
        assertFalse(KokoroService.isVoice(null));
        assertTrue(KokoroService.VOICES.stream().allMatch(v -> v.id().charAt(0) == 'a' || v.id().charAt(0) == 'b'));
    }

    @Test
    void englishDescriptionHeadings() {
        String d = YoutubeService.description("Intro", java.util.List.of("0:00 A", "0:30 B", "1:10 C"), "",
                java.util.List.of("Lascaux"), "", "", java.util.List.of(), true);
        assertTrue(d.contains("Chapters:"));
        assertTrue(d.contains("Mentioned in the video:"));
        assertFalse(d.contains("Nội dung"));
    }
}
