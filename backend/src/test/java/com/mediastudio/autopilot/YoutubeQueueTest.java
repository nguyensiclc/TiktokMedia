package com.mediastudio.autopilot;

import com.mediastudio.project.Project;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class YoutubeQueueTest {

    @Test
    void youtubePostsAreMarkedAndPrivateByDefault() {
        Project p = new Project();
        assertFalse(p.youtubeTarget());
        assertEquals("PRIVATE", p.queueYoutubeVisibility);
        p.queueTarget = "youtube";
        assertTrue(p.youtubeTarget());
    }

    @Test
    void sceneCountFollowsTheNiche() {
        assertEquals(60, AutopilotService.youtubeScenes("explainer"));
        assertEquals(12, AutopilotService.youtubeScenes("story"));
        assertEquals(Project.VIDEO_MAX_SCENES, AutopilotService.youtubeScenes("history"));
    }
}
