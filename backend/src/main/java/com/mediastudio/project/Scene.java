package com.mediastudio.project;

import java.util.UUID;

public class Scene {
    public String id = UUID.randomUUID().toString().substring(0, 8);
    /** Voice-over text, sent to VieNeu-TTS and used for subtitles. */
    public String narration = "";
    /** Prompt used to generate the visual on Google Flow / Canva. */
    public String imagePrompt = "";
    /**
     * Modern history: a real photo of this moment found on the web (file inside assets/), sent to the image
     * generator as a reference so the new picture keeps real details (uniforms, weapons, vehicles, places).
     */
    public String refPhoto;
    /** Web page the reference photo came from (credit / check). */
    public String refPhotoSource;
    /** File name inside assets/ (image or video). */
    public String mediaFile;
    /** Where the media came from: flow, canva, upload, teardown. */
    public String mediaSource;
    /**
     * Structure video: where this scene's picture comes from — a 3D shot id of the project's template, "patent-page",
     * "patent-figure" or "flow" (drawn with Google Flow); null in other videos.
     */
    public String teardownShot;

    /** A 3D / patent clip of a structure video: it holds its last frame instead of looping when the voice runs longer. */
    public boolean holdsLastFrame() {
        return teardownShot != null && !"flow".equals(teardownShot);
    }
    /**
     * Sound effects of this scene (at most 2): each plays a few seconds from a word of the narration, e.g.
     * [{"key": "shout_charge", "at": "xông thẳng vào", "length": 3}]. Old plain keys read as cues at the start.
     */
    public java.util.List<com.mediastudio.render.SfxCue> sfx = new java.util.ArrayList<>();
    /** Words of the narration drawn highlighted in the "bold" text style (the key fact); numbers always are. */
    public String emphasis;
    /** How loud this scene's effects are: soft, normal (null) or loud — see SfxLibrary.gain. */
    public String sfxLevel;
    /** File name inside assets/ (wav). */
    public String audioFile;
    /** Seconds, measured with ffprobe. */
    public Double audioDuration;
    /** Duration used when there is no audio. */
    public Double duration = 4.0;
    /** Length set by hand in the editor (seconds); null = automatic (audio length, or words / 3 in script mode). */
    public Double customDuration;
    /**
     * Seconds of picture and sound effects alone before the words appear / the voice starts (null = 0), so a scene
     * can open on its sound (a charge, a storm) instead of always starting with the narration.
     */
    public Double lead;
    /** Seconds the picture stays after the words / voice end (null = 0), to let a strong line sink in. */
    public Double hold;
    /** Longest lead or hold. */
    public static final double MAX_PAUSE = 5.0;

    /** A lead / hold value made safe: 0..{@link #MAX_PAUSE}, rounded to 0.1 s; null or 0 become null. */
    public static Double pause(Double v) {
        if (v == null || v.isNaN() || v <= 0.05) return null;
        return Math.round(Math.min(MAX_PAUSE, v) * 10) / 10.0;
    }

    /** A scene with no words: only the picture and its sound effects (no voice, no text). */
    public boolean silent() {
        return narration == null || narration.isBlank();
    }

    /** Seconds before the words start (0 for a silent scene). */
    public double leadSeconds() {
        Double v = silent() ? null : pause(lead);
        return v == null ? 0 : v;
    }

    /** Seconds after the words end (0 for a silent scene). */
    public double holdSeconds() {
        Double v = silent() ? null : pause(hold);
        return v == null ? 0 : v;
    }
    /** Reading pace in script mode: 3 words per second. */
    public static final double WORDS_PER_SECOND = 3.0;
    /** Shortest scene in script mode, so the text can fade in and out. */
    public static final double MIN_SCRIPT_SECONDS = 2.0;

    /** Seconds a scene is shown in script mode: words / 3, at least 2 s. Empty text uses {@code fallback}. */
    public static double scriptSeconds(String narration, double fallback) {
        String t = narration == null ? "" : narration.trim();
        if (t.isEmpty()) return fallback;
        return Math.max(MIN_SCRIPT_SECONDS, t.split("\\s+").length / WORDS_PER_SECOND);
    }

    /** Canva ids of the generated image (media) and its design, when the visual came from Canva. */
    public String canvaMediaId;
    public String canvaDesignId;
    /** Page of the project's Canva storyboard design that holds this scene. */
    public String canvaPageId;
}
