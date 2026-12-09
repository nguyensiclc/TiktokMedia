package com.mediastudio.render;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One sound effect of a scene: a few seconds of {@code key}, starting where the narration says {@code at}.
 * Old projects stored plain keys ("war_drums"); those read as a cue at the start of the scene.
 */
@JsonDeserialize(using = SfxCue.Reader.class)
public class SfxCue {
    /** Kind in the library (SfxLibrary.KINDS). */
    public String key;
    /** A few words copied from the scene's narration where the sound starts; null = the start of the scene. */
    public String at;
    /** Seconds it plays (MIN..MAX_LENGTH); null = the file's own length, at most DEFAULT_MAX. */
    public Double length;

    public static final double MIN_LENGTH = 1.0, MAX_LENGTH = 8.0, DEFAULT_MAX = 4.0;

    public SfxCue() { }

    public SfxCue(String key, String at, Double length) {
        this.key = key;
        this.at = at;
        this.length = length;
    }

    /** Accepts "war_drums" or {"key": "war_drums", "at": "...", "length": 3}. */
    public static class Reader extends JsonDeserializer<SfxCue> {
        @Override
        public SfxCue deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
            return of(p.readValueAsTree());
        }
    }

    /** A cue from a JSON string or object (null when it holds no key). */
    public static SfxCue of(JsonNode n) {
        if (n == null || n.isNull()) return null;
        if (n.isTextual()) return new SfxCue(n.asText(), null, null);
        if (!n.isObject()) return null;
        String at = n.path("at").asText("").trim();
        JsonNode len = n.get("length");
        return new SfxCue(n.path("key").asText(""), at.isEmpty() ? null : at,
                len != null && len.isNumber() ? len.asDouble() : null);
    }

    /**
     * Second of the scene where the sound starts: the share of the narration's words before {@code at}, times the
     * voice length (the voice reads at an even pace). 0 when there is no cue or its words are not in the narration.
     */
    public static double start(String narration, String at, double voiceSeconds) {
        List<String> words = words(narration), cue = words(at);
        if (words.isEmpty() || cue.isEmpty() || voiceSeconds <= 0) return 0;
        int idx = find(words, cue);
        if (idx < 0) idx = find(words, cue.subList(0, 1));
        if (idx < 0) return 0;
        return voiceSeconds * idx / words.size();
    }

    private static int find(List<String> words, List<String> cue) {
        outer:
        for (int i = 0; i + cue.size() <= words.size(); i++) {
            for (int j = 0; j < cue.size(); j++) if (!words.get(i + j).equals(cue.get(j))) continue outer;
            return i;
        }
        return -1;
    }

    /** Lower-case words without punctuation (Vietnamese letters kept, NFC). */
    static List<String> words(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        String t = Normalizer.normalize(text, Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
        for (String w : t.split("[^\\p{L}\\p{N}]+")) if (!w.isEmpty()) out.add(w);
        return out;
    }
}
