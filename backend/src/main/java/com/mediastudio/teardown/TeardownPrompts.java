package com.mediastudio.teardown;

import com.mediastudio.project.Project;

import java.util.stream.Collectors;

/** What the script writer is told for a structure ("teardown") video. */
final class TeardownPrompts {
    private TeardownPrompts() {
    }

    /** Look of the few Flow pictures, so they sit well next to the 3D renders (warm light, navy shadows). */
    static final String FLOW_STYLE = "STYLE: photorealistic cinematic still, warm golden key light, deep navy-blue shadows "
            + "and background, shallow depth of field, rich detail, historically accurate, vertical 9:16 framing with the "
            + "subject in the upper two thirds, no text, no captions, no watermark.";

    /** Most scenes drawn with Flow: they cost credits, the 3D shots and the patent do not. */
    static final int MAX_FLOW = 3;

    static String system(Project p) {
        return """
                You write narration scripts for short "how it works inside" videos built from ready-made 3D shots.
                The current working directory is the project folder. Work autonomously: never ask questions.
                Write the result with the Write tool and keep your final message short.
                Project: "%s".""".formatted(p.name);
    }

    static String storyboard(TeardownTemplate t, Project p, int scenes) {
        boolean en = p.english();
        String shots = t.shots.stream()
                .map(s -> "  \"" + s.id + "\" (" + fmt(s.seconds) + " s): " + s.shows)
                .collect(Collectors.joining("\n"));
        String patent = "";
        if (t.patent != null && t.patent.file != null) {
            patent = "  \"" + TeardownTemplate.PATENT_PAGE + "\": the original patent drawing page (" + t.patent.number
                    + ", " + t.patent.inventor + ", " + t.patent.date + "), zooming from the title and date into the drawings\n";
            if (t.patent.figure != null && t.patent.figure.crop != null) {
                patent += "  \"" + TeardownTemplate.PATENT_FIGURE + "\": close-up of one hand-drawn figure of the patent "
                        + "(the inner parts in section)\n";
            }
        }
        String facts = t.facts.stream().map(f -> "  - " + f).collect(Collectors.joining("\n"));
        String ideas = t.flowIdeas.stream().map(f -> "  - " + f).collect(Collectors.joining("\n"));
        int seconds = p.short_() ? 45 : 60;
        String lang = en ? "English" : "Vietnamese";
        int perScene = en ? 14 : 20;
        return """
                Write the script of a vertical "how it works inside" video about: %s.
                Narration language: %s (every "narration" and "emphasis" in %s).%s
                Length: %d scenes, about %d seconds of speech in total, one or two short spoken sentences per scene
                (at most %d words a scene).

                PICTURES. Every scene shows exactly one source, given as "shot":
                %s
                %s  "flow": a still picture drawn by an image generator for people, places or history around the
                    object (not its inner parts: the 3D shots show those). Give it an English "imagePrompt"
                    (one sentence: subject, place, era, light). At most %d flow scenes. Ideas:
                %s

                RULES
                - KNOWLEDGE FIRST: every scene teaches one concrete, true fact (a name, a date, a number, how a part
                  works). No filler, no greeting, no "subscribe / follow", no "part 2".
                - The narration of a scene describes what its shot shows at that moment: a 3D scene explains the
                  mechanism the viewer sees, in the order it happens. Use every mechanism shot once, in a logical
                  order; a shot may be used at most once.
                - Shape: scene 1 HOOK (a surprising claim about the object, first 2 seconds), then the history
                  (patent scenes if there are any), then the mechanism step by step, then a TWIST (the detail nobody
                  expects), then a one-line PAYOFF that answers the hook.
                - Use these facts; check anything else you add with a web search and keep only what is true:
                %s
                - SOUND: at most 2 sounds in the whole video: the TWIST scene gets "hit" cued on its first words
                  ("sfx": [{"key": "hit", "at": "<first words>", "length": 1.4}], "sfxLevel": "loud"). Every other
                  scene gets "sfx": []. Never ambience, never "whoosh".
                - "emphasis": the 1-3 words of the scene's narration that carry the point, copied exactly (shown in
                  yellow). Numbers are highlighted anyway.

                Write storyboard.json in the current folder:
                {"scenes": [{"narration": "...", "emphasis": "...", "shot": "<one of the values above>",
                             "imagePrompt": "<flow scenes only, else empty>", "sfx": []}]}
                """.formatted(t.object, lang, lang, en ? US_AUDIENCE : "", scenes, seconds, perScene,
                shots, patent, MAX_FLOW, ideas, facts);
    }

    static final String US_AUDIENCE = """

            Audience: viewers in the United States: American English, casual and punchy, US units first.""";

    private static String fmt(double d) {
        return d == Math.rint(d) ? String.valueOf((int) d) : String.valueOf(d);
    }
}
