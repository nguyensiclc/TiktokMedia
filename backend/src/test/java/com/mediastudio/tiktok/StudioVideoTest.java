package com.mediastudio.tiktok;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StudioVideoTest {

    @Test
    void captionPutsTheTitleFirst() {
        assertEquals("Tấm Cám\n\nCâu chuyện… #tamcam", StudioPoster.videoCaption("Tấm Cám", "Câu chuyện… #tamcam"));
        assertEquals("Câu chuyện #x", StudioPoster.videoCaption("", "Câu chuyện #x"));
        assertEquals("Tấm Cám", StudioPoster.videoCaption("Tấm Cám", ""));
        assertEquals("Tấm Cám kể lại #x", StudioPoster.videoCaption("Tấm Cám", "Tấm Cám kể lại #x"));
    }

    @Test
    void videoPromptUploadsTheVideoAndDraftDoesNotPublish() {
        String post = StudioPoster.videoPrompt("/p/output/video.mp4", "Hi #x", "Only me (Chỉ mình tôi)", true);
        assertTrue(post.contains("Publish a VIDEO post"));
        assertTrue(post.contains("/p/output/video.mp4"));
        assertTrue(post.contains("turn it ON"));
        assertTrue(post.contains("100%"));
        String draft = StudioPoster.videoDraftPrompt(post);
        assertTrue(draft.contains("SAVE IT AS A DRAFT"));
        assertTrue(draft.contains("DO NOT click Post"));
        assertFalse(draft.contains("Click the red Post button"));
        assertTrue(draft.contains("\"DRAFTED\""));
    }
}
