package com.mediastudio.render;

import com.mediastudio.project.Project;
import com.mediastudio.project.Scene;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SceneTimingRenderTest {

    @Test
    void voiceWaitsForTheLead() {
        assertEquals("", RenderService.voiceDelay(0));
        assertEquals("adelay=1500:all=1,", RenderService.voiceDelay(1.5));
        String g = RenderService.sfxGraph(List.of(new RenderService.SfxPart(2, 0.5, 0, 3.0)), 1.5);
        assertTrue(g.startsWith("[1:a]") && g.contains("adelay=1500:all=1,apad[vo]"), g);
        assertFalse(RenderService.sfxGraph(List.of(new RenderService.SfxPart(2, 0.5, 0, 3.0))).contains("adelay"));
    }

    @Test
    void subtitlesFollowTheWordsAndSkipSilentScenes() {
        Project p = new Project();
        p.scriptMode = true;
        Scene a = new Scene();
        a.narration = "Trận đánh bắt đầu";
        a.lead = 1.0;
        a.hold = 0.5;
        Scene b = new Scene();
        b.narration = "";
        Scene c = new Scene();
        c.narration = "Quân ta thắng lớn";
        p.scenes = List.of(a, b, c);
        String srt = RenderService.srt(p, List.of(new double[]{0, 4}, new double[]{4, 7}, new double[]{7, 10}));
        assertTrue(srt.contains("00:00:01,000 --> 00:00:03,500\nTrận đánh bắt đầu"), srt);
        assertTrue(srt.contains("2\n00:00:07,000 --> 00:00:10,000\nQuân ta thắng lớn"), srt);
        assertFalse(srt.contains("00:00:04,000"), srt);
    }
}
