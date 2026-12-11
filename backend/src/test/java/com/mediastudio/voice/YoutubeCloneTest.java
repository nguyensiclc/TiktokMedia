package com.mediastudio.voice;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class YoutubeCloneTest {

    @Test
    void everyKindOfYoutubeLinkGivesTheVideoId() {
        assertEquals("jNQXAC9IVRw", YoutubeAudio.videoId("https://www.youtube.com/watch?v=jNQXAC9IVRw"));
        assertEquals("jNQXAC9IVRw", YoutubeAudio.videoId("https://www.youtube.com/watch?list=PL1&v=jNQXAC9IVRw&t=42s"));
        assertEquals("jNQXAC9IVRw", YoutubeAudio.videoId("https://youtu.be/jNQXAC9IVRw?si=abc"));
        assertEquals("jNQXAC9IVRw", YoutubeAudio.videoId("https://m.youtube.com/shorts/jNQXAC9IVRw"));
        assertEquals("jNQXAC9IVRw", YoutubeAudio.videoId("https://www.youtube.com/live/jNQXAC9IVRw?feature=share"));
    }

    @Test
    void otherLinksAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> YoutubeAudio.videoId("https://vimeo.com/123456"));
        assertThrows(IllegalArgumentException.class, () -> YoutubeAudio.videoId("https://evil.com/watch?v=jNQXAC9IVRw"));
        assertThrows(IllegalArgumentException.class, () -> YoutubeAudio.videoId("https://www.youtube.com/watch?v=a;rm -rf"));
        assertThrows(IllegalArgumentException.class, () -> YoutubeAudio.videoId("file:///etc/passwd"));
        assertThrows(IllegalArgumentException.class, () -> YoutubeAudio.videoId(""));
    }

    @Test
    void startTimeAcceptsSecondsOrMinutesColonSeconds() {
        assertNull(VoiceLibraryController.time(""));
        assertEquals(75.0, VoiceLibraryController.time("75"));
        assertEquals(75.0, VoiceLibraryController.time("1:15"));
        assertEquals(3675.0, VoiceLibraryController.time("1:01:15"));
        assertThrows(IllegalArgumentException.class, () -> VoiceLibraryController.time("1:xx"));
    }

    @Test
    void autoStartSkipsAJingleAndFindsTheSpeech() {
        int rate = 8000;
        short[] pcm = new short[rate * 20];
        java.util.Random r = new java.util.Random(1);
        // 0-2 s: a steady loud jingle; 2-3.2 s: silence; 3.2-20 s: syllables (180 ms sound, 90 ms dip)
        for (int i = 0; i < pcm.length; i++) {
            double t = (double) i / rate;
            double amp;
            if (t < 2) amp = 12000;
            else if (t < 3.2) amp = 0;
            else amp = ((t - 3.2) % 0.27) < 0.18 ? 9000 : 600;
            pcm[i] = (short) (amp * Math.sin(2 * Math.PI * 220 * t) + r.nextGaussian() * 50);
        }
        double start = VoiceLibrary.speechStart(pcm, rate, 8);
        assertTrue(start >= 3.0, "starts in the speech, not on the jingle: " + start);
    }

    @Test
    void autoStartOfAShortRecordingIsZero() {
        assertEquals(0, VoiceLibrary.speechStart(new short[8000 * 5], 8000, 8));
    }
}
