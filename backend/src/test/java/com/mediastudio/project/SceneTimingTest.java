package com.mediastudio.project;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SceneTimingTest {

    private static Scene voiced(double audio) {
        Scene s = new Scene();
        s.narration = "Quân Nguyên kéo đến bờ sông";
        s.audioFile = "v.wav";
        s.audioDuration = audio;
        return s;
    }

    @Test
    void leadAndHoldLengthenAVoicedSceneAndFrameItsWords() {
        Project p = new Project();
        p.scriptMode = false;
        Scene s = voiced(4.0);
        assertEquals(4.3, p.sceneDuration(s, true), 1e-9);
        s.lead = 1.5;
        s.hold = 0.7;
        assertEquals(6.5, p.sceneDuration(s, true), 1e-9);
        assertArrayEquals(new double[]{1.5, 5.8}, Project.wordsWindow(s, 6.5), 1e-9);
        // A hand-set length can only make it longer than lead + voice + hold.
        s.customDuration = 5.0;
        assertEquals(6.5, p.sceneDuration(s, true), 1e-9);
        s.customDuration = 9.0;
        assertEquals(9.0, p.sceneDuration(s, true), 1e-9);
    }

    @Test
    void scriptModeAddsPausesToTheReadingTime() {
        Project p = new Project();
        p.scriptMode = true;
        Scene s = new Scene();
        s.narration = "một hai ba bốn năm sáu bảy tám chín";   // 9 words = 3 s
        s.lead = 1.0;
        assertEquals(4.0, p.sceneDuration(s, false), 1e-9);
        assertArrayEquals(new double[]{1.0, 4.0}, Project.wordsWindow(s, 4.0), 1e-9);
    }

    @Test
    void silentSceneLastsItsSetLengthAndIgnoresPauses() {
        Project p = new Project();
        Scene s = new Scene();
        s.narration = "  ";
        s.duration = 3.0;
        s.lead = 2.0;
        s.hold = 2.0;
        assertTrue(s.silent());
        assertEquals(3.0, p.sceneDuration(s, false), 1e-9);
        assertEquals(0, s.leadSeconds());
    }

    @Test
    void pausesAreClampedAndRounded() {
        assertNull(Scene.pause(null));
        assertNull(Scene.pause(0.0));
        assertNull(Scene.pause(-2.0));
        assertNull(Scene.pause(Double.NaN));
        assertEquals(1.3, Scene.pause(1.26));
        assertEquals(Scene.MAX_PAUSE, Scene.pause(30.0));
    }

    @Test
    void wordsWindowNeverCollapses() {
        Scene s = voiced(1.0);
        s.lead = 5.0;
        s.hold = 5.0;
        double[] w = Project.wordsWindow(s, 3.0);
        assertTrue(w[1] - w[0] >= 0.5 - 1e-9 && w[0] >= 0 && w[1] <= 3.0);
    }
}
