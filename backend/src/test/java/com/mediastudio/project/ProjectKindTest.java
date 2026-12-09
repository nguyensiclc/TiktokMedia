package com.mediastudio.project;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ProjectKindTest {

    @Test
    void eachKindSetsUpTheProject() {
        Project slides = new Project();
        slides.aspect = "16:9";
        slides.applyKind("tiktok-slides");
        assertTrue(slides.slides && slides.scriptMode);
        assertEquals("9:16", slides.aspect);
        assertEquals("3:4", slides.slideRatio);

        Project tt = new Project();
        tt.applyKind("tiktok-video");
        assertFalse(tt.slides || tt.scriptMode);
        assertEquals("9:16", tt.aspect);

        Project yt = new Project();
        yt.applyKind("youtube-video");
        assertEquals("explainer", yt.niche);
        assertEquals("bottom", yt.textStyle);
        assertTrue(yt.crossfade);
        assertEquals("9:16", yt.aspect);
        assertEquals("youtube-video", yt.kind);
    }

    @Test
    void anUnknownKindIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> new Project().applyKind("reel"));
    }
}
