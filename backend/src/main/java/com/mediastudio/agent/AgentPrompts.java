package com.mediastudio.agent;

import com.mediastudio.project.CharacterRef;
import com.mediastudio.project.Project;
import com.mediastudio.project.Scene;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Prompt templates handed to Claude CLI for each kind of task. */
final class AgentPrompts {
    private AgentPrompts() {}

    /** Result file the Canva task writes so the backend can read ids back reliably. */
    static final String CANVA_RESULT = ".canva-result.json";

    static String system(Project p) {
        return """
                You are the automation engine of "Media Studio", a desktop app that assembles narrated videos.
                The current working directory is the project folder:
                  assets/     final media for scenes (images, video clips, audio)
                  downloads/  where the Playwright browser saves downloads and screenshots
                  output/     rendered videos (do not touch)
                Project: "%s", aspect ratio %s (%dx%d).
                Work autonomously: never ask the user questions, there is no one to answer.
                The user already approved every action this task describes (creating folders, generating images,
                exporting, moving items into the project folder), so do not stop to ask for confirmation.
                If something blocks you (not signed in, quota reached, captcha), stop and explain clearly in your final message.
                Keep your final message short.
                """.formatted(p.name, p.aspect, p.width(), p.height());
    }

    /**
     * Full prompt for an image generator: the project's style bible (fixed character looks + art style)
     * followed by the scene. Every scene shares the same first block, which keeps them consistent.
     */
    static String imagePrompt(Project p, Scene s) {
        String bible = p.styleBible == null ? "" : p.styleBible.trim();
        String scene = s.imagePrompt == null ? "" : s.imagePrompt.trim();
        String tail = "\n\n" + composition(p.aspect) + "\n" + QUALITY;
        if (bible.isEmpty()) return scene + tail;
        return "STYLE AND CHARACTERS (keep exactly identical in every scene):\n" + bible
                + "\n\nTHIS SCENE (show ONLY the characters this scene names; any character described above but not"
                + " named here must NOT appear):\n" + scene + tail;
    }

    /** Generators sometimes put a landscape picture inside a blurred portrait frame for "wide shot": forbid it. */
    static String composition(String aspect) {
        String a = aspect == null ? "9:16" : aspect;
        String shape = "9:16".equals(a) ? "vertical portrait" : "1:1".equals(a) ? "square" : "horizontal landscape";
        return "COMPOSITION: ONE single full-bleed " + shape + " picture in " + a + " that fills the whole frame edge to edge."
                + " \"Wide shot\" means camera distance, not a wide image: compose the scene for the " + shape + " frame."
                + " No borders, letterboxing, blurred bands, frames, split panels or picture-in-picture."
                + " ABSOLUTELY NO TEXT anywhere in the image: no letters, words, captions, titles, speech bubbles, signs or"
                + " book-page text. Character names in this prompt are only labels for you: never write them in the picture."
                + " The picture is an illustration only, not a book page or poster.";
    }

    /** Added to every image prompt: the basic mistakes image generators make. */
    static final String QUALITY = "QUALITY RULES: correct anatomy for every person and animal: the right number of heads, arms, legs,"
            + " paws, wings and tails; hands with five fingers; no extra, missing, fused or twisted limbs; natural joints and proportions."
            + " Each character appears exactly once and looks exactly like their description (no swapped faces, outfits or colours,"
            + " no merged characters). Physically plausible: everything stands or rests on a surface (nothing floating unless the story"
            + " says so), consistent scale, perspective, light direction and shadows, objects do not pass through each other or melt"
            + " into the background, held objects are gripped by a hand or paw. No duplicated or cut-off characters at the frame edge."
            + "\n" + "SAFE CONTENT (follow the image service's content policy): no blood, gore, wounds, injuries, corpses, severed body"
            + " parts, torture or executions; battles are shown through charging troops, raised weapons, banners, smoke, dust, fire"
            + " on ships and soldiers retreating, never a weapon striking or piercing a person. Everyone fully and modestly clothed,"
            + " no nudity or sexualised poses. Children are never in danger or harmed. No real living people or celebrities, no"
            + " modern political, religious-hate or extremist symbols, no logos or brand names. Calm, respectful, suitable for all ages.";

    /** How the agent checks a generated picture before keeping it. */
    static final String QUALITY_CHECK = """
            QUALITY CHECK before keeping an image: look at it closely (zoom into the result, or open the saved file with the
            Read tool) and check: the right characters, each exactly once and looking like their reference; correct number of
            heads, arms, legs, paws, fingers; no fused, twisted or floating body parts; nothing physically impossible (floating
            objects, wrong scale, objects passing through each other, broken perspective); nobody cut off at the edge.
            """;


    static final String ANALYSIS_FILE = "analysis.json";

    /**
     * Reads every source image and writes analysis.json: transcribed text, what kind of content it is,
     * the characters (with a pixel box to crop a reference image), visual style and a scene count.
     *
     * @param images file name → [width, height]
     */
    static String analyze(java.util.Map<String, int[]> images, List<CharacterRef> existing, String note) {
        StringBuilder list = new StringBuilder();
        images.forEach((f, wh) -> list.append("  - ./assets/").append(f)
                .append(wh == null ? "" : "  (" + wh[0] + "x" + wh[1] + " px)").append('\n'));
        String known = existing == null || existing.isEmpty() ? "none"
                : String.join(", ", existing.stream().map(c -> c.name).toList());
        boolean hasNote = note != null && !note.isBlank();
        String intro = images.isEmpty()
                ? """
                The SOURCE MATERIAL for a short narrated video is the TEXT FROM THE USER below (there are no images):
                it may be a story, a poem, a lesson, an outline or a list of scenes, possibly with instructions.
                Treat it as the content: "sourceText" is that work copied verbatim when it is a poem / story / lesson to
                be read as-is, and "" when it is an outline, a scene list or loose notes (then narrationMode "free").
                No character is drawn anywhere: every character has image null and box null, with an invented look.
                """
                : """
                These images are the SOURCE MATERIAL for a short narrated video (e.g. textbook pages, a poem, a story,
                illustrations, product photos, screenshots). Open EVERY image with the Read tool and study them together.
                """ + list + (hasNote ? """
                The user also typed text (below). It can be instructions (audience, tone, length) and / or content
                itself (a story, an outline, a list of scenes): use both the images and that text as the material.
                """ : "");
        return """
                %s
                TEXT FROM THE USER:
                %s

                Characters already defined in the project (do not repeat them): %s

                Write ./analysis.json (overwrite) as ONE JSON object:
                {
                  "title": "<short title in the narration language>",
                  "contentType": "poem | story | lesson | product | news | other",
                  "language": "<narration language, normally the language of the text in the images; default Vietnamese>",
                  "sourceText": "<the content text from the images transcribed VERBATIM, in reading order, keeping line and
                                  stanza breaks (\\n); include the title and author if shown; leave out page furniture such
                                  as textbook section labels (e.g. \\"Tập đọc\\", \\"Kể chuyện\\"), lesson numbers, page
                                  numbers, exercise questions and captions that are not part of the work; \\"\\" if none>",
                  "narrationMode": "verbatim | free",
                  "brief": "<3-6 sentences in the narration language: what the video tells, its message, tone and audience>",
                  "style": "<English description of the visual style of the illustrations (medium, palette, line work,
                            mood) so new images match them; if the images are photos, a fitting style>",
                  "scenes": <suggested number of scenes, 4-12, e.g. one per stanza / paragraph / key moment; when the
                             user's text lists scenes ("Cảnh 1", "Cảnh 2"…) or asks for a number, use exactly that
                             number (up to 40)>,
                  "characters": [
                    {
                      "name": "<name exactly as used in the text, e.g. \\"Em bé\\", \\"Bố\\", \\"Bà cụ\\">",
                      "description": "<in the narration language: role in the story + precise look (age, hair, face, outfit
                                      and colours, accessories). If not drawn, invent a look that fits the style.>",
                      "image": "<file name (without ./assets/) where this character is drawn most clearly, or null>",
                      "box": [x, y, width, height]
                    }
                  ]
                }
                Rules:
                - narrationMode "verbatim" when the material is a poem, song, story or lesson text whose wording should be
                  read as-is; "free" for products, news, loose notes or images without much text.
                - Include every recurring character: those drawn AND those only mentioned in the text (image null, box null).
                  Include important animals or objects that recur. Skip crowds and background extras.
                - "box" is the pixel rectangle of the WHOLE character (head to feet if visible) in that image, using the
                  image sizes listed above, origin top-left. Be generous rather than cutting the character off.
                  Use null when image is null.
                - Do not include characters listed as already defined.
                Write only that file.
                """.formatted(intro, hasNote ? note : "(none)", known);
    }

    /** Topic text for the storyboard step, built from the analysis. */
    static String storyboardTopicFromAnalysis(String brief, String sourceText, boolean verbatim, String userText) {
        if (!verbatim || sourceText == null || sourceText.isBlank()) {
            if (userText == null || userText.isBlank()) return brief;
            return brief + """


                TEXT FROM THE USER (follow it; when it lists scenes, keep exactly those scenes, their order and their
                facts, names and quotes, one video scene per listed scene):
                """ + userText;
        }
        return brief + """


                IMPORTANT: the narration of the MIDDLE scenes (between the introduction scene and the closing lesson
                scene) must use the SOURCE TEXT below EXACTLY, word for word, in order, without adding or changing
                words. Split it across those scenes (e.g. one stanza or a few lines per scene). Every line of the body
                must be used once; the title and author are spoken only in the first (introduction) scene, and the last
                scene is the only one whose narration is your own words (the lesson).
                Keep each verse / line of the source on its own line inside the narration ("\\n" between lines) so the
                voice pauses and the subtitles break at the same places.""" + """

                SOURCE TEXT:
                """ + sourceText;
    }

    /**
     * Reference portrait of one character for the image generator: the project's style + the character's fixed look,
     * full figure on a plain background so later scenes can copy face, costume and colours from it.
     */
    static String portraitPrompt(Project p, CharacterRef c) {
        String bible = p.styleBible == null ? "" : p.styleBible.trim();
        String look = c.description == null || c.description.isBlank() ? "(see STYLE AND CHARACTERS)" : c.description.trim();
        return (bible.isEmpty() ? "" : "STYLE AND CHARACTERS (keep exactly):\n" + bible + "\n\n")
                + "CHARACTER REFERENCE SHEET of " + c.name.trim() + ": " + look + "\n"
                + "Only this one person, full body from head to feet, standing upright facing the viewer in a "
                + "confident pose, the whole costume, armour, headwear and weapon clearly visible, face clear and "
                + "detailed, centred, plain soft light neutral background with no scenery and no other people. "
                + "Same art style as described above.\n" + QUALITY;
    }

    /** Max reference images sent per scene (characters), besides the style anchor. */
    static final int MAX_CHARACTER_REFS = 3;

    /**
     * Characters whose reference images should be sent for this scene: the ones the scene prompt names,
     * minus any marked "&lt;name&gt; is NOT in this scene". A prompt with an explicit "Characters:" line that
     * names none of them gets none; an old-style prompt without that line falls back to the first ones.
     */
    static List<CharacterRef> sceneCharacters(Project p, Scene s) {
        if (p.characters == null || p.characters.isEmpty()) return List.of();
        String prompt = s.imagePrompt == null ? "" : s.imagePrompt;
        List<CharacterRef> hits = new java.util.ArrayList<>(namedCharacters(p, s));
        // Only characters with an actual reference image can be sent as image references.
        hits.removeIf(c -> c.file == null);
        if (hits.isEmpty() && !prompt.stripLeading().toLowerCase().startsWith("characters:")) {
            return p.characters.stream().filter(c -> c.file != null).limit(MAX_CHARACTER_REFS).toList();
        }
        return hits.stream().limit(MAX_CHARACTER_REFS).toList();
    }

    /**
     * Prompt that works with NO reference images: the shared block (style + every character's fixed look) comes
     * first and is word-for-word the same in every scene, so the generator draws the same people each time.
     * When the project has no style bible, the looks of the characters this scene names are written in instead.
     */
    static String textOnlyImagePrompt(Project p, Scene s) {
        String bible = p.styleBible == null ? "" : p.styleBible.trim();
        if (!bible.isEmpty()) {
            return imagePrompt(p, s) + "\nDraw every character exactly as described in STYLE AND CHARACTERS: same face, hair,"
                    + " age, body, outfit and colours as in every other scene of this story.";
        }
        StringBuilder looks = new StringBuilder();
        for (CharacterRef c : namedCharacters(p, s)) {
            if (c.description == null || c.description.isBlank()) continue;
            looks.append("- ").append(c.name.trim()).append(": ").append(c.description.trim()).append('\n');
        }
        String scene = s.imagePrompt == null ? "" : s.imagePrompt.trim();
        String head = looks.isEmpty() ? "" : "CHARACTERS (keep exactly identical in every scene):\n" + looks + "\nTHIS SCENE:\n";
        return head + scene + "\n\n" + composition(p.aspect) + "\n" + QUALITY;
    }

    /** Characters the scene prompt names (whether or not they have a reference image), minus "X is NOT in this scene". */
    static List<CharacterRef> namedCharacters(Project p, Scene s) {
        if (p.characters == null || p.characters.isEmpty()) return List.of();
        String prompt = s.imagePrompt == null ? "" : s.imagePrompt;
        List<CharacterRef> hits = new java.util.ArrayList<>();
        for (CharacterRef c : p.characters) {
            if (c.name == null || c.name.isBlank()) continue;
            String name = java.util.regex.Pattern.quote(c.name.trim());
            int flags = java.util.regex.Pattern.CASE_INSENSITIVE | java.util.regex.Pattern.UNICODE_CASE;
            String edge = "(?<![\\p{L}\\p{N}])" + name + "(?![\\p{L}\\p{N}])";
            boolean absent = java.util.regex.Pattern.compile(edge + "\\s+is\\s+NOT\\b", flags).matcher(prompt).find();
            boolean named = java.util.regex.Pattern.compile(edge, flags).matcher(prompt).find();
            if (named && !absent) hits.add(c);
        }
        return hits;
    }

    /** Extra storyboard instructions when the user supplied character reference images. */
    static String characterBrief(List<CharacterRef> chars) {
        if (chars == null || chars.isEmpty()) return "";
        StringBuilder sb = new StringBuilder("""

                The user supplied REFERENCE IMAGES for these characters. They are the main characters of the story.
                Open every image with the Read tool BEFORE writing anything, study it, and in styleBible describe each
                character exactly as the image shows (face, skin tone, hair, eyes, body, outfit and colours, accessories),
                using the given name. If the images are illustrations, match their art style in STYLE unless the
                Visual style above says otherwise. Do not invent a different look for them. Use the user's notes
                (role, age, personality, relationships) in the story. Write each name EXACTLY as given below (same
                spelling and accents) in styleBible and in every scene's "Characters:" line: the app uses those names
                to decide which reference images to send for each scene.
                """);
        for (CharacterRef c : chars) {
            sb.append("  - ").append(c.name).append(": ")
                    .append(c.file == null ? "(no image — use the notes)" : "./assets/" + c.file);
            if (c.description != null && !c.description.isBlank()) sb.append("  (notes: ").append(c.description).append(")");
            sb.append('\n');
        }
        return sb.toString();
    }

    static String storyboard(String topic, int scenes, String language, String style, String aspect,
                             List<CharacterRef> chars) {
        return storyboard(topic, scenes, language, style, aspect, chars, false);
    }

    /** @param append true when the new scenes are added after existing ones: no intro / closing-lesson scene. */
    static String storyboard(String topic, int scenes, String language, String style, String aspect,
                             List<CharacterRef> chars, boolean append) {
        return storyboard(topic, scenes, language, style, aspect, chars, append, "story");
    }

    /** Art style used when the user ticks "chibi". */
    public static final String CHIBI_STYLE = com.mediastudio.project.Project.CHIBI_STYLE;

    /** Appended to the script prompt when the visual style asks for chibi characters; it overrides other style hints. */
    static final String CHIBI_RULES = """

            CHIBI CHARACTERS (overrides any other art-style example above):
              - Every character is a cute chibi: super-deformed, about 2-3 heads tall, big round head, large expressive
                eyes, tiny rounded body and hands. Write this proportion into styleBible's STYLE and into each character's
                fixed look, so every picture keeps it.
              - Keep each character's identifying details (hair, clothes, colours, accessories, armour, weapons) exactly as
                for a normal look, only in chibi proportions. Settings and props stay detailed and true to the story's
                time and place (for Vietnamese history: still clearly feudal Vietnam), drawn in the same cute style.
              - Emotions are big and readable on the faces. Heroes look bright, kind and lovable, and the main heroes still
                look majestic: proud upright pose, determined eyes, cape or banner flowing. Villains or invaders are
                still chibi but grumpy, scowling and sly (frowning brows, smirks), never frightening or gory.
              - Battles and danger are shown in a playful, non-graphic way: no blood, no wounds, no corpses.
            """;

    /**
     * A narrated history video that is one part of a series: part {@code part} of {@code parts}, with the outline of
     * the whole series (may be blank: the script then splits the war itself).
     */
    record Series(int part, int parts, String plan) {
        /** null when the project is a single video. */
        static Series of(Integer part, Integer parts, String plan) {
            if (parts == null || parts <= 1) return null;
            int p = part == null ? 1 : Math.max(1, Math.min(parts, part));
            return new Series(p, parts, plan == null ? "" : plan.strip());
        }

        boolean first() { return part == 1; }

        boolean last() { return part == parts; }
    }

    /** @param niche "story" (tale with characters and a moral), "history" (wars) or "explainer" ("why / how" question). */
    static String storyboard(String topic, int scenes, String language, String style, String aspect,
                             List<CharacterRef> chars, boolean append, String niche) {
        return storyboard(topic, scenes, language, style, aspect, chars, append, niche, null);
    }

    /** @param series history series part, or null for a single video (ignored by the other niches). */
    static String storyboard(String topic, int scenes, String language, String style, String aspect,
                             List<CharacterRef> chars, boolean append, String niche, Series series) {
        String full = "history".equals(niche) ? storyboardHistory(topic, scenes, language, style, aspect, chars, series)
                : "explainer".equals(niche) ? storyboardExplainer(topic, scenes, language, style, aspect, chars)
                : storyboardFull(topic, scenes, language, style, aspect, chars);
        if (style != null && style.toLowerCase().contains("chibi")) full = full + CHIBI_RULES;
        full = full + soundRules(niche);
        if (!append) return full;
        int a = full.indexOf("FIXED STRUCTURE");
        int b = full.indexOf("Write ./storyboard.json");
        return full.substring(0, a) + "These scenes are appended to an existing video: do NOT add an introduction or a closing"
                + " lesson scene.\n\n" + full.substring(b);
    }

    /**
     * Every scene object also gets "sfx": short sound effects cued on a word of its narration, picked from the fixed
     * kinds of the sound library. Only a few scenes get any: the moments a sound makes hit hardest.
     */
    static String soundRules(String niche) {
        String when = "history".equals(niche)
                ? "Pick the moments of action: the clash, the charge, arrows flying, boats smashing, a fire, an order"
                  + " shouted (shout_charge, shout_attack, shout_slash, shout_retreat, shout_flee are soldiers yelling"
                  + " that order: put them exactly where the narration tells it), a victory. Calm, explaining, council"
                  + " and ending scenes get none."
                : "Pick the moments a sound makes vivid (rain, a crowd, horses, a fire); most scenes get none.";
        return "\n\nSOUND EFFECTS: only a FEW scenes get sounds, about 1 scene in 3 (for 18 scenes about 5 to 7);"
                + " every other scene has \"sfx\": []. " + when
                + " A sound does not fill its scene: it plays for a few seconds, starting at a chosen word of THAT"
                + " scene's narration. Give each scene object \"sfx\": a list of 0 to "
                + com.mediastudio.render.SfxLibrary.MAX_PER_SCENE + " cues {\"key\": one key from the list below,"
                + " \"at\": 2 to 4 words copied EXACTLY from this scene's narration where the sound starts,"
                + " \"length\": seconds it plays: 2 to 4 for a hit, a clash or a shout; 5 to 8 for an animal, the weather"
                + " or a place, which set the scene (it may run on into the next scene)}, and for a scene with sounds \"sfxLevel\": \"soft\" (calm,"
                + " distant), \"normal\" or \"loud\" (the fighting itself, a charge, the climax)."
                + " Match the era: no cannon, explosion, gunfire or aircraft before gunpowder weapons existed in that war."
                + " Example: \"sfx\": [{\"key\": \"shout_charge\", \"at\": \"xông thẳng vào\", \"length\": 3},"
                + " {\"key\": \"cavalry_charge\", \"at\": \"kỵ binh Mông Cổ\", \"length\": 4}], \"sfxLevel\": \"loud\"."
                + " Keys (exact spelling):\n"
                + com.mediastudio.render.SfxLibrary.promptList();
    }

    /**
     * Pacing of a video: optional pauses around the words ("lead" before, "hold" after) and a few wordless scenes
     * (picture + sound effects), so not every scene starts with the narration. Not used for slides.
     * Wordless scenes come on top of the {@code narrated} scenes asked for, so they never take the place of story.
     */
    static String pacingRules(String niche, int narrated) {
        String budget = "history".equals(niche)
                ? "All leads, holds and wordless scenes together stay under about 15 seconds, because the video must still"
                  + " end near " + com.mediastudio.project.Project.VIDEO_TARGET_SECONDS + " seconds."
                : "All leads, holds and wordless scenes together stay under about a tenth of the video's length.";
        String wordless = "history".equals(niche)
                ? " A history video MUST include 1 or 2 WORDLESS scenes (2 if it has 14 scenes or more):"
                  + " pick the most visual moments, e.g. a cavalry charge or an ambush springing just before the narration"
                  + " tells the battle, a fleet on the river, a fortress burning, troops pouring through a pass."
                  + " Each is \"narration\": \"\", \"duration\": 2.5 to 3.5 (seconds), with one or two fitting \"sfx\"."
                : " You may also add a few WORDLESS scenes: \"narration\": \"\" and \"duration\": 2 to 4 (seconds),"
                  + " a striking picture that shows the moment instead of telling it, almost always with one or two \"sfx\".";
        String moments = "history".equals(niche)
                ? "a battle breaking out, an army or fleet arriving, a fortress burning, the moment of victory"
                : "a change of place or time, a dramatic or beautiful moment, the result of an experiment";
        return "\n\nPACING: do not start every scene with words; let the video breathe in a few chosen places."
                + " A scene object may get two optional number fields, in seconds:"
                + " \"lead\" = the picture and its sound effects play alone before the words appear / the voice starts;"
                + " \"hold\" = the picture stays after the words end."
                + " Most scenes leave both out so the story keeps moving."
                + " Use \"lead\": 1 to 2 on a scene that opens a big moment (" + moments + "), so its sound is heard first;"
                + " use \"hold\": 0.5 to 1.5 after a strong line (a shocking fact, a loss, a triumph, the closing question)"
                + " so it sinks in."
                + wordless
                + " A wordless scene shows the moment instead of telling it; the scenes around it still tell the whole story,"
                + " so no fact is lost."
                + " WORDLESS SCENES ARE EXTRA: the number of scenes asked above (" + narrated + ") counts only scenes WITH"
                + " narration, and every scene number in the structure above refers to those narrated scenes. Write exactly "
                + narrated + " narrated scenes with their full narration, then insert the wordless scenes between them, so the"
                + " storyboard has " + narrated + " scene objects plus the wordless ones (e.g. " + narrated + " + 2 = "
                + (narrated + 2) + "). Never shorten or drop a narrated scene to make room for a wordless one."
                + " At most one wordless scene per six scenes, never two in a row, never the first or the last scene;"
                + " a wordless scene still needs a full imagePrompt."
                + " " + budget
                + " A sound cue with no \"at\" starts with the scene, so it is what plays during a lead and fills a wordless scene."
                + " Example: {\"narration\": \"\", \"duration\": 3, \"imagePrompt\": \"...\", \"sfx\": [{\"key\": \"cavalry_charge\"}]},"
                + " {\"narration\": \"...\", \"lead\": 1.5, \"imagePrompt\": \"...\", \"sfx\": [{\"key\": \"battle_clash\", \"length\": 3}]}.";
    }

    /**
     * How narration is written in every niche. Digits are shown as-is in subtitles and slides; the voice step spells
     * them out (SpokenNumbers). Goes inside a .formatted() text, so "%" is written "%%".
     */
    static final String WRITING_RULES = """
                    WRITING RULES for the narration (except text that must stay word for word from a source):
                      - Write EVERY number with digits, never with words: years ("năm 938", "thế kỷ 10"), quantities
                        ("10.000 quân", "hơn 1.000 chiến thuyền", "1,3 triệu", "40%%"), ages, distances, ordinals
                        ("lần thứ 3"). Use "." between thousands and "," for decimals, the Vietnamese way.
                      - DATES: always spell the parts out as "ngày X tháng Y năm Z" ("ngày 30 tháng 12 năm 1075",
                        "tháng 1 năm 1077", "mùa xuân năm 939"). NEVER write "/" in a date or anywhere else ("12/3/938" is
                        read aloud like a fraction). No other symbol that sounds like maths either: write a span as
                        "từ năm 1075 đến năm 1077" (never "1075-1077"), never "~", "+", "x", "=" or "→" in narration.
                        A date from the old chronicles is lunar: say "theo âm lịch" when it matters.
                      - Capitalise every proper name as a proper noun: people (Ngô Quyền, Lưu Hoằng Tháo), places, rivers,
                        mountains, countries, dynasties and states (sông Bạch Đằng, Cổ Loa, Đại Việt, nhà Nam Hán), battles,
                        titles used as names. Capitalise each syllable of Vietnamese names; keep common nouns before them
                        (sông, núi, nhà, trận) lowercase.
                """;


    /**
     * History niche, wars of the photography era: Claude finds a real, verified photo for the scenes that have one,
     * the app downloads it and sends it to the image generator as a reference. Scenes without a sure photo get none.
     * Older history skips all of this.
     * No '%' in here: it is part of a String.formatted() template.
     */
    static final String MODERN_PHOTOS = """

            REAL PHOTOS (MODERN history only):
              - First decide "modern": true when the events happened in the age of photography (from about the 1850s:
                e.g. the resistance against French colonial rule, the August Revolution, Điện Biên Phủ, the war against
                the US, the 1979 border war). Older history (Hai Bà Trưng, Bạch Đằng, the Mongol invasions, Tây Sơn…)
                -> "modern": false, leave photoUrl / photoPage out entirely and skip the rest of this section.
              - When modern, the look rules above that speak of FEUDAL Vietnam do not apply: ERA, VIETNAMESE LOOK and
                every imagePrompt use the real look of that period as photos show it (uniforms, helmets, insignia,
                weapons, vehicles, aircraft, ships, buildings, streets, civilian clothing). The rules about faces,
                heroes, mood and no gore still apply.
              - For scenes that show a real, photographed moment, person, place, weapon or vehicle, look for a REAL
                PHOTO on the web as a visual reference, so the picture keeps true details instead of guesses. You may
                spend up to 12 more WebSearch / WebFetch calls on this.
              - ONLY REPUTABLE SOURCES: Wikimedia Commons / Wikipedia, national archives and government sites, museums,
                universities, encyclopedias (Britannica), and major news agencies or newspapers (TTXVN / VNA, Nhân Dân,
                Quân đội nhân dân, VnExpress, Tuổi Trẻ, Thanh Niên, AP, Reuters, AFP, BBC). Never blogs, forums, social
                media, Pinterest, stock-photo or wallpaper sites, AI-image sites or unknown pages.
              - ONLY WHEN SURE: add a photo to a scene only if all of these are true:
                  * you fetched the page and its caption or text says the photo shows THIS exact event, person, place
                    or equipment (not just the same war or the same kind of thing);
                  * the photo shows the same ACTION as the scene: e.g. guns being hauled through the jungle are NOT a
                    reference for guns firing; generic "porters" are NOT a reference for bicycle porters unless the
                    caption or the photo shows bicycles; generic "soldiers at the battle" are NOT a reference for one
                    named attack or hill;
                  * it is a real photo of that time (no maps, posters, documents, charts, paintings, drawings,
                    re-enactments, film stills, modern tourist photos, AI images), at least 300 px on each side;
                  * you saw the direct image address in that page.
                FINAL CHECK before writing the file: for every photo you kept, ask "does the caption prove this photo
                shows what this scene's narration describes?" If you would call it a weak, partial, loose, generic or
                "probably" match, or would want to warn the user about it, REMOVE it: do not keep it with a warning.
                If anything is uncertain, the photo is not found, or the source is not reputable: leave photoUrl and
                photoPage OUT for that scene. Many scenes will have no photo and that is fine; a wrong photo is far
                worse than none. Never pick a "close enough" photo, never guess or build an address.
                  photoUrl: the DIRECT address of the image file (.jpg / .jpeg / .png, e.g.
                    https://upload.wikimedia.org/wikipedia/commons/...), exactly as it appears in the page.
                  photoPage: the reputable page where you found it (always required with photoUrl).
                One photo may serve several scenes if it truly shows each of them.
              - imagePrompt still describes the whole scene in words: the photo only supplies real details; the
                picture is drawn new, in the video's art style.
            """;

    /** Added to an image prompt when the scene's real photo is attached as a reference. */
    static final String PHOTO_RULE = "The PHOTO REFERENCE is a real historical photo of this moment: keep its true details"
            + " (uniforms, helmets, weapons, vehicles, buildings, landscape) and its general layout, but redraw it as a new"
            + " picture in this video's art style, following the scene description. Do not copy it as a photo; no text.";

    /** The scene's downloaded reference photo, or null when it has none (or the file is gone). */
    static Path scenePhoto(Path projectDir, Scene s) {
        if (s == null || s.refPhoto == null || s.refPhoto.isBlank()) return null;
        Path f = projectDir.resolve("assets").resolve(s.refPhoto);
        return Files.exists(f) ? f : null;
    }

    /** Default scene count of a history video (the 7-part structure below is laid out for 34). */
    static final int HISTORY_SCENES = 34;

    /**
     * History niche (resistance wars, invasions, civil wars): always the same 7 parts so viewers understand WHY it
     * happened, HOW it unfolded and WHAT came of it. Only documented history: no invented events, numbers or quotes.
     */
    static String storyboardHistory(String topic, int scenes, String language, String style, String aspect,
                                    List<CharacterRef> chars) {
        return storyboardHistory(topic, scenes, language, style, aspect, chars, null);
    }

    /**
     * How one part of a history series is told instead of the whole 7-part structure. Every part tells its share
     * of the war in full: what does not fit goes to another part, never into a one-line summary.
     */
    static String seriesRules(Series s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder("""

                SERIES (this overrides the scene shares of the FIXED STRUCTURE above): this video is PART %d OF %d of
                one history series about this war. Each part is a separate ~%d-second video; together the parts tell the
                WHOLE war in chronological order, so nothing has to be cut or rushed.
                """.formatted(s.part(), s.parts(), com.mediastudio.project.Project.VIDEO_TARGET_SECONDS));
        if (s.plan().isBlank()) {
            b.append("""
                  Series outline: none given. First split the whole war yourself into %d parts of about equal weight
                  (each part centred on one or two battles or phases), then write ONLY part %d of that split.
                """.formatted(s.parts(), s.part()));
        } else {
            b.append("  Series outline (what every part covers; write ONLY part ").append(s.part())
                    .append(", start and stop exactly where it says):\n");
            for (String line : s.plan().split("\\R")) {
                if (!line.isBlank()) b.append("    ").append(line.strip()).append('\n');
            }
        }
        b.append("""
                  - Tell THIS part's events completely and vividly, step by step, with the same detail as a long
                    video: never compress a battle into one line, never skip a step to save scenes. Anything that does
                    not fit belongs to another part of the series.
                  - Do NOT tell events that belong to earlier or later parts (beyond the short recap and teaser below).
                """);
        if (s.first()) {
            b.append("""
                  - PART 1: scene 1 is the HOOK of the whole war (Part 1 rules). Then the background, causes and the two
                    sides and commanders (Parts 2-3, about one scene each), then the first battles of the war blow by
                    blow. No result, meaning or ending yet.
                """);
        } else {
            b.append("""
                  - Scene 1: a short dramatic hook with ONE-sentence recap of the previous part ("Ở phần trước, …"),
                    ending on the question this part answers. No background or causes again.
                """);
        }
        if (s.last()) {
            b.append("""
                  - LAST PART: tell the decisive battle blow by blow, then the result, the meaning and a closing scene
                    (Parts 5-7, about one scene each). The closing line thanks viewers for following the whole series.
                """);
        } else {
            b.append("""
                  - The LAST scene is a CLIFFHANGER: stop at the most suspenseful moment that part %d will answer (an
                    army closing in, a trap about to spring, a decision about to be made), then one teaser line and a
                    call to follow ("Điều gì sẽ xảy ra? Hẹn anh em ở phần %d."). Never close the story here.
                  - The middle scenes are this part's battles and moves, with the two commanders' duel at the centre.
                """.formatted(s.part() + 1, s.part() + 1));
        }
        return b.toString();
    }

    /** @param series part of a history series, or null for a single video. */
    static String storyboardHistory(String topic, int scenes, String language, String style, String aspect,
                                    List<CharacterRef> chars, Series series) {
        // The caller applies the scene caps (34 for swipe photos, 18 for a narrated video).
        int n = Math.max(7, scenes);
        return characterBrief(chars) + ("""
                Create a storyboard for a short narrated HISTORY video (TikTok / Reels / Shorts) about a war: a resistance
                against invaders, an uprising or a civil war. Viewers must come away understanding three things: WHY the
                war happened, HOW it unfolded, and WHAT came of it.

                Topic / brief: %s
                Number of scenes: EXACTLY %d (never more, never fewer).
                Narration language: %s
                Visual style: %s
                Aspect ratio: %s

                HISTORICAL ACCURACY (most important rule, it overrides everything else):
                  - Tell ONLY what really happened according to recognised history (official chronicles such as Đại Việt
                    sử ký toàn thư, Khâm định Việt sử thông giám cương mục, school history textbooks, encyclopedias, the
                    consensus of historians). Real people, real places, real dates, real outcomes.
                  - NEVER invent the FACTS: no made-up events, battles, characters, dialogue, numbers, dates, places,
                    outcomes or quotes. No "giả sử", "nếu như", "có lẽ là", no alternate history, no speculation presented
                    as fact. Only quote words that history actually records (e.g. a famous proclamation or oath), and say
                    who said them. Background, causes, circumstances, events and people follow the sources strictly.
                  - BATTLE SCENES ARE THE ONE EXCEPTION, for the HOW of the fighting only: inside a battle that really
                    happened, you may infer and describe the vivid, plausible details of the combat that the sources do
                    not spell out but that fit the recorded course, the terrain, the weapons and the era: arrows raining
                    from the ramparts, spearmen holding the line, boats ramming in the current, cavalry charging across a
                    ford, war drums at dawn, a commander riding to the front to rally his men, a wall of shields giving
                    way. Write them as confident narration (no "có lẽ"). The frame stays factual: who fought, where, when,
                    the tactic, the order of events, the outcome and every number come from the sources; never add a
                    battle, a named person, a quote or a figure, and never change who won.
                  - When sources disagree or a number is uncertain, say so honestly with "theo sử cũ", "sử chép",
                    "khoảng", "ước tính", or leave the number out. Legends (e.g. a magic sword) are only told as legend,
                    with "tương truyền", never as fact.
                  - If the topic contains a mistake, follow the real history, not the mistake.
                  - Be fair and factual about every side: no insults, no hate, no glorifying violence or gore.

                FIXED STRUCTURE (always, for every history video, in this order). Laid out for 34 scenes; with a different
                scene count keep all 7 parts in the same order and scale each part's share (Part 1 is ALWAYS exactly one
                scene, Part 4 always about two thirds of the video). Spend few words on background and causes: viewers
                come for the FIGHTING, so most of the video is the battles themselves, told step by step. With FEWER
                scenes (a narrated video is at most 18 scenes, about 160 seconds), shrink Parts 2, 3, 5 and 6 to about
                one scene each, keep one closing scene, and give everything else to Part 4. Never skim: tell the battles
                you include fully and dramatically, step by step; if the whole war cannot be told that way in one video,
                tell its most decisive campaign completely rather than every battle in one line each (a long war is
                made as a SERIES of parts instead).
                  PART 1 - HOOK (scene 1 only, never more than one scene):
                    1. One short, striking opening: the most dramatic moment or number of the war ("10 vạn quân Tống bị
                       chặn đứng trước một dòng sông rộng chưa đầy 100 mét…"), with the year and who fought whom, ending
                       on the question the video answers ("Bằng cách nào…?"). At most 2 sentences. Never a greeting or
                       "Hôm nay chúng ta sẽ…". Its picture is the most dramatic moment of the decisive battle.
                  PART 2 - BACKGROUND AND CAUSES (scenes 2-3 only, ~6%%, keep it brief):
                    2. Who the enemy was and what they wanted, in one breath (no long description of the country).
                    3. The spark that started the war and the decision to fight (a recorded proclamation or council).
                  PART 3 - THE TWO SIDES (scenes 4-6, ~9%%), with real figures:
                    4. OUR commander: who he or she was, rank, a recorded deed or trait that matters for this war.
                    5. The ENEMY commander: who he was, rank, his record and why he was feared.
                    6. The forces in numbers (troops, cavalry, ships, labourers for EACH side), the plans and the
                       battlefield (river, pass, fortress), with distances when known.
                  PART 4 - THE BATTLES (scenes 7-28, ~65%%, the heart of the video), in strict chronological order, ONE
                  concrete military moment per scene, each with its date ("ngày X tháng Y năm Z" when recorded):
                    7-12. Opening moves: the first attacks, which forts or towns were taken or lost, how many troops took
                          part, how long a siege lasted, what each side lost.
                    13-18. Turning point: movements, ambushes, river or naval fights; scene 18 shows the real clever tactic,
                           terrain or weather that changed the war (a true "twist" that keeps people watching).
                    19-28. The decisive battle, blow by blow: the approach, the first assault, the defence holding, the
                           counter-attack, the climax, the moment of victory or defeat. Say which unit did what, where, how
                           many men were involved and how many fell or were captured.
                  PART 5 - RESULT (scenes 29-31, ~9%%), with numbers:
                    29. Losses of each side: killed, wounded, captured, ships and horses lost, as recorded.
                    30. How the war ended: retreat, treaty, territory, with the date.
                    31. What became of the main commanders afterwards.
                  PART 6 - MEANING (scenes 32-33, ~6%%):
                    32. Why one side won: 2-3 military reasons.
                    33. What it changed and what remains today (relics, temples, festivals, street names).
                  PART 7 - CLOSING (scene 34):
                    34. One moving closing line and a call to follow for the next episode of the history series.
                       Its picture is a calm, majestic wide shot (a monument, a river, a sunrise over the battlefield).
                %s
                KEEP THEM WATCHING (the story must grip, not read like a summary):
                  - Every scene moves the story forward with one concrete event, and most scenes end with a pull into the
                    next one: an open question, a threat, a turn ("Nhưng Quách Quỳ không ngờ rằng…", "Đúng lúc ấy…").
                  - Show the stakes and the tension: what each side risks, how close it came, the moment everything could
                    have gone the other way. Use vivid, concrete images (the river at dawn, the drums, the stakes under
                    the water) instead of abstract words like "quyết liệt", "anh dũng" on their own.

                THE TWO COMMANDERS (very important): the war is told as a duel between the commanders of the two sides.
                Make them stand out all through Part 4 and 5: at each turn say WHICH commander gave WHICH order or made
                WHICH move and how the other answered (e.g. "Quách Quỳ hạ lệnh bắc cầu phao… Lý Thường Kiệt cho quân phục
                sẵn bên bờ nam…"). The commanders appear in the picture of the key battle scenes (giving orders on a hill,
                leading a charge, watching from a ship) and in the climax and result scenes; their fate afterwards is in
                Part 5. Their deeds and decisions are recorded history; only the combat around them may be dramatised.

                NUMBERS (very important): history videos live on concrete figures. Almost every scene of Parts 3, 4 and 5
                gives at least one documented number: troops, cavalry, ships, labourers, killed, wounded, captured, days
                of a siege, kilometres marched, width of a river, height of a wall. Look them up during research and say
                where a figure comes from when sources differ ("theo Đại Việt sử ký toàn thư", "sử Tống chép", "theo
                sử cũ", "các nhà sử học ước tính"). Never invent a number: when none is recorded, give another concrete
                fact (a place, a date, a weapon) instead of a vague phrase.

                RESEARCH FIRST (3 to 8 WebSearch / WebFetch calls in total; both searches below are required):
                  - Check the key facts of this war on the web (dates, places, commanders, tactics) and collect the
                    NUMBERS: troops and ships of each side, losses, prisoners, siege lengths, dates of each battle. Fix
                    anything you are not sure of. Prefer Vietnamese encyclopedias and reputable history sources.
                  - REQUIRED second search (in Vietnamese, e.g. "tượng <name> đền thờ"): look up how each main figure is traditionally depicted in Vietnam (temple statues, worship portraits,
                    famous monuments: pose, beard, headwear, robe or armour colours, weapon, mount, emblem), and the real
                    clothing, armour, weapons, ships and buildings of that century for both sides.
                  - Use what you learn only as WORDS in styleBible and the prompts. Do not describe one specific modern
                    artwork or film still: create your own look from the facts. (Modern wars: see REAL PHOTOS below.)

                Write ./storyboard.json (overwrite it) as one JSON object:
                {
                  "modern": false,
                  "styleBible": "...",
                  "characters": [{"name": "...", "look": "..."}],
                  "scenes": [{"narration": "...", "imagePrompt": "...",
                              "photoUrl": "...", "photoPage": "..."}]
                }
                """ + MODERN_PHOTOS + """

                characters: the 1-4 most important recurring figures (main heroes first, then the main enemy commander if
                he appears often). name = exactly as written in styleBible and the "Characters:" lines (correct
                diacritics). look (English, 40-90 words) = that figure's complete fixed look, copied from styleBible: age,
                face, hair / beard, body, armour or robe with colours, headwear, weapon, one distinctive item, and for
                heroes their majestic bearing. The app draws a reference portrait of each one from this text.

                styleBible (English, 80-200 words) is prepended to every image prompt, so it must be self-contained:
                  - STYLE: one art style for the whole video (medium, rendering, line work, level of detail), e.g. "epic
                    cinematic historical painting, rich detail, volumetric light". Do NOT fix one colour mood here: the
                    palette and lighting change with each scene's mood (see MOOD BY SCENE); say so in styleBible
                    ("palette and lighting follow each scene's mood").
                  - ERA: the period's real clothing, armour, weapons, ships, architecture of each side (historically accurate
                    for that century and people; no anachronisms, no modern objects).
                  - CHARACTERS: each historical figure who appears in several scenes, with a fixed name (as written in the
                    narration, with correct diacritics) and a fixed look: age, face, hair / beard, body, armour or robe with
                    colours, one distinctive item. Never change these later.
                  - LOOK OF THE TWO SIDES (see VIETNAMESE LOOK below): write it into styleBible so every picture keeps it.
                  - Always end with: "No text, no captions, no numbers, no maps with labels, no watermarks in the image."

                VIETNAMESE LOOK (this channel tells Vietnamese history; every picture must feel unmistakably feudal Vietnam):
                  - People of Đại Việt (or Văn Lang / Âu Lạc / Giao Chỉ for earlier eras) have Vietnamese faces and wear the
                    real Vietnamese dress of that century: áo giao lĩnh / áo tứ thân / áo the, khăn vấn or khăn chít đầu,
                    nón lá, nón chóp for soldiers, áo bào and mũ cánh chuồn for mandarins, simple lacquered leather or scale
                    armour, red and yellow banners WITHOUT any writing; spears, crossbows (nỏ), long knives, wooden war boats
                    and stakes (cọc gỗ) as history records.
                  - Places look Vietnamese: rice paddies, bamboo hedges around villages, banyan trees, communal houses (đình)
                    and pagodas with curved roof corners (đầu đao), ironwood pillars, tam quan gates, citadel walls of
                    brick and laterite, wide rivers and estuaries, limestone karst mountains, misty jungle.
                  - Never draw Vietnamese people, buildings or armour in Chinese, Japanese or Korean style (no samurai armour,
                    no Forbidden-City palaces, no Qing queues on Vietnamese people). The enemy keeps its own real dress.
                  - OUR SIDE (Đại Việt leaders, soldiers, villagers): bright clear eyes, kind, gentle and honest faces,
                    warm calm resolve, brave and disciplined posture; heroes look noble and trustworthy.
                  - THE INVADERS: fierce scowling faces, heavy frowning brows, glaring narrowed eyes, harsh cruel sneers,
                    arrogant and menacing posture. Show this ONLY through expression, posture and lighting (darker,
                    colder light), never by exaggerating ethnic or racial features: no caricature.
                  - In a civil war between Vietnamese factions, both sides are Vietnamese and both look serious and
                    dignified, unless the topic / brief says otherwise.

                HEROES (the main Vietnamese figures of the story: kings, generals, heroines):
                  - Always majestic and awe-inspiring (oai phong, lẫm liệt): upright commanding stance, broad confident
                    shoulders, steady fearless gaze, chin raised, cape / robe / banner flowing in the wind, polished armour
                    or ceremonial robe, often framed from a slightly low angle against the sky. Write this into each hero's
                    fixed look in styleBible. Even in hard moments they look determined, never weak or frightened.

                MOOD BY SCENE (palette and lighting follow what happens; write it in every imagePrompt's "Mood:"):
                  - PEACE (villages, fields, daily life, festivals, court in calm times, victory and the closing): bright,
                    fresh, cheerful tones: warm sunlight, clear blue sky, lush green paddies, soft golden light, vivid
                    colours.
                  - THREAT / PLANNING (enemy massing, councils of war, night before battle): tense and serious: dusk or
                    torchlight, deeper shadows, cooler colours, the enemy side in cold harsh light.
                  - BATTLE: heroic and epic (hùng tráng): dramatic sky, fiery orange and red accents against deep tones,
                    smoke and dust lit by sunbeams, strong contrast, dynamic diagonal composition, flags and spears in
                    motion, sense of momentum and courage. Epic, never gory.

                For each scene:
                  - narration: 1-3 clear sentences in the narration language, written to be spoken: simple words, no
                    lists, no parentheses. HARD LIMIT: at most 32 words per scene (count them; aim for 29-32) and about
                    560 words for the whole video. The voice reads about 4 words per second, so 18 scenes of 32 words
                    make about 145 seconds of voice and, with the pauses and wordless scenes, about 160 seconds; longer
                    lines push the video past TikTok's 3-minute limit, much shorter ones leave it thin. Keep the drama
                    by choosing vivid words, not by adding sentences. Before writing the file, count the words of every
                    narration and shorten any line over 32.
                """ + WRITING_RULES + """
                    Link scenes so the story flows (cause → effect, "Nhưng…", "Ngay sau đó…").
                  - Image prompts use neutral, non-graphic words (the image service refuses violent wording): never "blood",
                    "kill", "slaughter", "massacre", "corpse", "dead bodies", "behead", "execute", "stab", "wound", "torture";
                    say "charge", "clash", "push back", "defeat", "retreat", "capture", "surrender", "fallen banners" instead.
                  - imagePrompt (English): "Characters: <historical figures from styleBible who appear, or none>. Setting:
                    <real place, Vietnamese era details, weather, time of day>. Action: <what happens, expressions: our side bright-eyed and
                    kind, heroes majestic and fearless, invaders scowling and menacing>. Mood: <peace: bright fresh tones |
                    threat: tense dusk / torchlight | battle: heroic epic, fiery dramatic light>. Framing: <shot
                    type, angle>." Add "<name> is NOT in this scene." when a recurring figure is absent. Vary framing (epic
                    wide battle, medium shot of a council, close-up of a commander's face). In battle scenes, show the commander
                    named in the narration in the frame (heroic pose for ours, menacing for the enemy). Show the event the
                    narration describes; no gore. Never ask for text, labelled maps, charts or numbers in the picture.
                Do not run shell commands or scripts. Create the file directly with your file-writing tool. Write only
                that file, nothing else.
                """).formatted(topic, n, language,
                blankTo(style, chars == null || chars.isEmpty()
                        ? "epic cinematic historical painting of feudal Vietnam, dramatic lighting, rich detail"
                        : "exactly the art style of the character reference images (same medium, rendering, palette)"),
                aspect, seriesRules(series));
    }

    /**
     * Default art style of an explainer when the user gives none: stick-figure people in a hand-drawn cartoon world,
     * the look of popular "how did people live back then" YouTube explainers.
     */
    static final String EXPLAINER_STYLE = "hand-drawn 2D stick-figure cartoon: people are simple stick figures with a big "
            + "round white head, small dot eyes, a simple expressive mouth, a few strokes of messy hair, and thin black "
            + "line arms and legs; they wear simple clothing of their era drawn over the stick body (furs, tunics, robes). "
            + "Each figure is one continuous stick body: a single straight torso line from the neck to the hips, the two "
            + "leg lines start exactly at the bottom end of that torso line, directly below the head, and the arms start at "
            + "the shoulders; clothing is drawn closed over the torso (never an open coat showing the stick torso inside) "
            + "and the legs come straight out of the bottom of the garment, in line with the body. Hands and feet are "
            + "simple bare line hands and feet unless the people of that era really made hand or foot coverings. "
            + "These simplified stick-figure proportions are intentional. Clean black ink outlines of even weight; "
            + "backgrounds and props drawn in the same cartoon line style with soft painted colour and gentle shading; "
            + "natural, slightly muted palette that follows the real place, season and light of each scene "
            + "(snowy blues and whites, desert ochres, forest greens, warm firelight); uncluttered compositions with "
            + "only the props that matter; friendly, curious, lightly humorous educational look; every object, garment and "
            + "building is strictly period-accurate for the era of the scene, nothing modern";

    /** Default scene count of an explainer video (about 7-9 minutes read aloud). */
    static final int EXPLAINER_SCENES = 60;

    /**
     * A YouTube Short: about {@link com.mediastudio.project.Project#SHORT_TARGET_SECONDS} seconds spoken, so it
     * replaces the long explainer's structure and lengths.
     */
    static String shortRules(int scenes, boolean english) {
        int words = english ? 70 : 85;
        return """

                YOUTUBE SHORT (overrides the FIXED STRUCTURE, lengths, PART 1-5 and closing above):
                  ONE IDEA ONLY. A Short that touches several aspects feels thin and loses viewers. Before writing,
                  pick the ONE most surprising, concrete answer inside the topic (one mechanism, one fact, one
                  object) and spend the whole video on it. Drop every other aspect, even if the topic lists them
                  (e.g. "how Vikings survived winter" → only: the cows lived inside the house and heated it; not the
                  walls, the clothes and the food as well). The idea must be stateable in one sentence.
                  - Length: about %d seconds of speech, about %d words of narration IN TOTAL across the %d scenes,
                    one short spoken sentence (6-14 words) per scene. Never longer.
                  - Shape = one open question, answered by going deeper, closed at the end:
                      scene 1 HOOK (first 2 seconds): the counter-intuitive claim or question about that one idea
                        ("Vikings slept next to their heater. It mooed."), never a general topic question, no greeting.
                      scene 2 STAKES: why it matters, with one concrete number (how cold, how long, how big).
                      middle scenes GO DEEPER into the SAME idea: how exactly it worked, one step per scene, with a
                        real number or a comparison the viewer feels; each scene builds on the one before.
                      second-to-last scene TWIST: the detail nobody expects about that same idea.
                      last scene PAYOFF: answers the hook in one line, phrased so it leads back into scene 1 (the
                        video loops). No "subscribe / follow".
                  - No list: never "first", "second", "also", "another trick", "plus", and never a new topic.
                  - One continuous mini-story: the host stays in the same place and situation across the scenes,
                    doing what the narration explains, so the pictures flow like one moment.
                  - KNOWLEDGE FIRST: the viewer must come away knowing something real. Every scene teaches one
                    concrete fact (a number, a name, a date, a place, how it works); no scene is only a joke, a
                    reaction or filler. Humor may flavor a fact, never replace it. The PAYOFF states the takeaway.
                  - Still TRUE FACTS (check the numbers in the research) and PERIOD ACCURACY.
                  - SOUND (overrides the "about 1 scene in 3" rule): sounds are rare, the voice carries the video.
                    At most 2 sounds in the whole Short: the TWIST scene gets "hit", cued on its first words; and at
                    most one more, only where the narration names the sound itself (an animal's call → cow,
                    horse_neigh, wolf_howl…; a storm → its weather sound). Every other scene gets "sfx": [].
                    Never crowd, market, river, waves or other background ambience, and never "whoosh".
                  - KEY WORDS: give every scene object "emphasis": the 1-3 words of ITS narration that carry the point
                    (copied exactly, e.g. "4 cows", "manure", "minus 22°F"). They are drawn in yellow on the video.
                  - No wordless scenes, no "lead" or "hold": every scene has narration and the video never pauses.
                """.formatted(com.mediastudio.project.Project.SHORT_TARGET_SECONDS, words, scenes)
                + (english ? US_AUDIENCE : "");
    }

    /** English Shorts are watched mostly in the United States. */
    static final String US_AUDIENCE = """
                  - AUDIENCE: viewers in the United States. American English and spelling, casual and punchy like a
                    popular US Shorts narrator. Give US units first (feet, miles, pounds, °F) with metric in brackets
                    only when it helps ("minus 40°F (-40°C)"). Explain any foreign place or term in 2-3 words. When it
                    fits naturally, compare with something every American knows (a football field, a school bus, the
                    Statue of Liberty), never forced.
                """;

    /** Name of the explainer's host figure, fixed per channel so every video of a channel has the same host. */
    static String hostRule(String host, boolean english) {
        if (host != null && !host.isBlank()) {
            return "\nHOST NAME: the host figure is always called \"" + host.strip() + "\" (same name in the narration,"
                    + " styleBible, characters and every \"Characters:\" line). Keep the era-correct look; only the name"
                    + " is fixed.\n";
        }
        if (!english) return "";
        return "\nHOST NAME: give the host figure a short English name that an English voice reads easily and that"
                + " English-speaking viewers remember (never \"Que\" or another Vietnamese word).\n";
    }

    /**
     * Explainer niche: a "why / how" question (how ancient people survived the cold, why castles had moats…)
     * answered step by step with real facts, told by a narrator with one recurring host figure in the pictures.
     */
    static String storyboardExplainer(String topic, int scenes, String language, String style, String aspect,
                                      List<CharacterRef> chars) {
        int n = Math.max(6, scenes);
        return characterBrief(chars) + ("""
                Create a storyboard for a narrated EXPLAINER video (YouTube / TikTok) that answers one curious question
                ("Tại sao…?", "Làm thế nào…?", "Điều gì xảy ra nếu…?"), e.g. how ancient people survived a -50°C blizzard.
                Viewers must come away understanding the answer, step by step, and feel they learned something surprising.

                Topic / question: %s
                Number of scenes: EXACTLY %d (never more, never fewer).
                Narration language: %s
                Visual style: %s
                Aspect ratio: %s

                TRUE FACTS (most important rule):
                  - Explain with what science, archaeology and history really know: real techniques, materials,
                    numbers, peoples, places and periods. Never invent a fact, a study, a number or a quote.
                  - When something is uncertain or debated, say so simply ("các nhà khoa học cho rằng", "có thể",
                    "theo các dấu vết khảo cổ"). Legends are told as legends.
                  - If the question contains a wrong idea, gently correct it with the real answer.

                FIXED STRUCTURE (always, in this order; scale each part with the scene count):
                  PART 1 - HOOK (first ~5%%): open on the most striking image or number of the topic and the question
                    itself ("Âm 50 độ C. Không điện, không lò sưởi. Vậy mà họ vẫn sống sót. Bằng cách nào?"). Short,
                    punchy sentences. Never a greeting or "Hôm nay chúng ta sẽ…".
                  PART 2 - THE PROBLEM (~10%%): make the danger or the puzzle concrete: what exactly would go wrong
                    (cold, hunger, darkness…), with real numbers, so the viewer feels why it is hard.
                  PART 3 - THE ANSWER, STEP BY STEP (~70%%, the heart of the video): one idea per scene, in a logical
                    order: each trick, tool, material, habit or natural law, HOW it works (the simple physics or
                    biology behind it) and WHY it was clever. Use comparisons from daily life ("ấm như trong tủ lạnh
                    so với ngoài trời"), small surprising details and concrete numbers. Every few scenes, a mini
                    question or twist that keeps people watching ("Nhưng còn một vấn đề lớn hơn…").
                  PART 4 - WHAT IT MEANS (~10%%): what we still use today or what this tells us about people then.
                  PART 5 - CLOSING (last scene): one memorable line that sums up the answer, and an invitation to
                    follow for the next question.

                NARRATOR AND HOST FIGURE:
                  - The narration is a friendly storyteller talking to the viewer ("bạn", "chúng ta"), curious and a
                    little playful, never academic. Simple words, short sentences, written to be spoken.
                  - Pictures follow ONE recurring host figure (e.g. an ancient person of that place and era) living
                    through what the narration explains: building, trying, failing, succeeding. Other people appear
                    when the story needs them. Give the host a fixed name or role and a fixed look in styleBible.

                PEOPLE AND PLACE (follow the topic, not this channel's country):
                  - Draw the real people, clothing, tools, dwellings, landscape and climate of the culture and era the
                    topic is about (e.g. Inuit in the Arctic, Stone Age hunters, ancient Egyptians, Vikings, medieval
                    European peasants, Mongol herders). Do NOT give them a Vietnamese look, Vietnamese clothing,
                    Vietnamese buildings or a red-and-yellow palette unless the topic is about Vietnam.
                  - When the topic names no people (e.g. "người cổ đại"), pick the real culture that best answers the
                    question and say which one in the narration.
                  - Colours come from the real place and season of each scene, not from any flag or national theme.

                PERIOD ACCURACY (absolute rule for ancient / old-time topics, never break it):
                  - Every object, garment, tool, weapon, building, vehicle, animal and landscape in every picture must
                    really exist in that people's place and era, made of the materials they really had (stone, bone,
                    wood, antler, hide, fur, sinew, clay, reed, and metal only once that culture worked metal).
                  - NOTHING MODERN, ever: no guns or firearms, no modern knives, swords or steel blades, no machines,
                    engines, vehicles, wheels where the culture had none, no electric lights, lamps with bulbs, phones
                    or screens, no plastic, rubber, glass bottles, cans, zippers, buttons, sneakers, jeans, T-shirts,
                    jackets, sunglasses or watches, no modern houses, roads, fences, poles, wires, signs or furniture.
                  - PREHISTORIC / STONE AGE people (cavemen, Ice Age hunters, early humans): clothing is only rough raw
                    animal hides and furs, draped or wrapped around the body and tied with cord or sinew; bare hands and
                    bare feet; NO gloves or mittens, NO boots or shoes, NO belts or buckles, NO buttons, NO sewn, tailored
                    or hooded coats and parkas, no hats. Later peoples get hand or foot coverings only if they really made
                    them (e.g. Inuit sealskin kamik boots and fur mittens), drawn in their own material and shape.
                  - Weapons only when the narration needs them, and only the era's own (a flint spear, a bone harpoon,
                    a bow); never as decoration, never anything that fires. A blade appears only as a working tool of
                    the era's material (a bone or slate snow knife, a flint scraper).
                  - In every imagePrompt name the era-correct materials of the props that appear ("a caribou-antler
                    snow knife", "a soapstone seal-oil lamp"), never a bare word like "knife", "lamp" or "jacket" that
                    the image model may draw as a modern object.

                RESEARCH FIRST (3 to 6 WebSearch / WebFetch calls): check the key facts and collect real numbers,
                techniques and examples (peoples, places, periods, temperatures, sizes, durations). Prefer
                encyclopedias, museums, universities and reputable science or history sites.

                Write ./storyboard.json (overwrite it) as one JSON object:
                {
                  "styleBible": "...",
                  "characters": [{"name": "...", "look": "..."}],
                  "scenes": [{"narration": "...", "imagePrompt": "..."}]
                }

                characters: the host figure (and at most 2 other recurring figures). name = exactly as written in
                styleBible and the "Characters:" lines. look (English, 40-90 words) = the complete fixed look copied
                from styleBible: age, face, hair, body, clothing with colours, one distinctive item. The app draws a
                reference portrait of each one from this text.

                styleBible (English, 80-200 words) is prepended to every image prompt, so it must be self-contained:
                  - STYLE: the one art style for the whole video, taken from "Visual style" above, copied in full (for
                    stick figures keep every detail: round head, dot eyes, thin line limbs, clothing drawn over the body).
                  - ERA AND PLACE: the real clothing, tools, dwellings and landscape of the people in the topic,
                    with their materials.
                  - CHARACTERS: the host figure and any recurring figure, each with a fixed name and look.
                  - Then: "Everything in the image belongs to <era and place>: only period-accurate clothing, tools,
                    buildings and landscape; no modern objects, no guns, no steel blades, no machines, no electric
                    lights, no plastic, no modern clothing." For prehistoric people add: "Raw hides tied with cord,
                    bare hands and bare feet: no gloves, no mittens, no boots, no shoes, no belts, no tailored coats."
                  - For stick figures also add: "Each stick figure is one continuous body: the legs start at the bottom
                    of the torso line, directly below the head; clothing closed over the torso."
                  - Always end with: "No text, no captions, no numbers, no labels, no watermarks in the image."

                For each scene:
                  - narration: 1-3 clear sentences in the narration language (about 6-10 seconds read aloud), one idea
                    per scene, linked to the previous one so the explanation flows ("Nhưng…", "Đó là lý do…",
                    "Và đây mới là điều thú vị…").
                """ + WRITING_RULES + """
                  - imagePrompt (English): "Characters: <who appears, or none>. Setting: <place, era details, weather,
                    time of day>. Action: <what happens, so the picture SHOWS the idea of this scene: the tool being
                    used, the shelter being built, the cold being felt>. Framing: <shot type, angle>." Add "<name> is
                    NOT in this scene." when the host is absent. Vary framing (wide view of the landscape, medium shot of
                    the work, close-up of a hand, a tool or a face). When the narration explains how something works,
                    show it plainly (e.g. a cut-away view of a snow house with the fire and the sleeping bench), but
                    never ask for text, labels, arrows or numbers in the picture.
                Write only that file, nothing else.
                """).formatted(topic, n, language, blankTo(style, chars == null || chars.isEmpty() ? EXPLAINER_STYLE
                        : "exactly the art style of the character reference images (same medium, rendering, palette)"),
                aspect);
    }

    private static String storyboardFull(String topic, int scenes, String language, String style, String aspect,
                                         List<CharacterRef> chars) {
        return characterBrief(chars) + ("""
                Create a storyboard for a short narrated video whose scenes must look like ONE consistent film:
                same characters (same face, hair, age, body, outfit) and the same art style in every scene.

                Topic / brief: %s
                Target number of scenes: %d (a minimum; see COMPLETE SCENES below, you may add more)
                Narration language: %s
                Visual style: %s
                Aspect ratio: %s

                FIXED STRUCTURE (always, whatever the topic):
                  - The FIRST scene is the introduction: the narration states the title of the story / poem / lesson
                    (plus the author if known) in one short sentence, e.g. "Câu chuyện: <title>". Its image is a fitting
                    title-style establishing shot of the main character(s) or setting, with no text in it.
                  - The LAST scene is the meaning: the narration gives the moral, lesson or message of the work in 1-2
                    warm, simple sentences (written by you, in the narration language, even when the middle scenes use
                    the source text word for word). Its image is a calm, emotional closing shot.
                  - The story itself fills the scenes in between. The scene count above INCLUDES these two scenes.

                Write ./storyboard.json (overwrite it) as one JSON object:
                {
                  "styleBible": "...",
                  "scenes": [{"narration": "...", "imagePrompt": "..."}]
                }

                styleBible (English, 80-200 words) is prepended to every image prompt, so it must be self-contained:
                  - STYLE: medium/art style, colour palette, lighting, camera/lens look, mood. One style only.
                  - CHARACTERS: for each recurring character a fixed name and a precise visual description:
                    gender, age, ethnicity, face shape, hair (colour, length, style), eye colour, body type,
                    a signature outfit with colours, and one distinctive accessory. Never change these later.
                  - SETTING: recurring locations described once if they appear in several scenes.
                  - Always end with: "No text, no captions, no watermarks in the image."

                For each scene:
                  - narration: the voice-over, 1-3 natural sentences in the narration language (about 6-9 seconds read aloud; a
                    narrated video must stay under 3 minutes in total).
                """ + WRITING_RULES + """
                  - imagePrompt (English): ONLY what is specific to this scene. Start with
                    "Characters: <names from the styleBible that appear>." and, when a styleBible character is
                    absent for story reasons (lost, not yet met, elsewhere), add "<name> is NOT in this scene."
                    Then their action and expression, the location, time of day, framing (wide / medium / close-up)
                    and camera angle. Do not re-describe the characters' looks or the art style and do not
                    introduce new looks; vary framing between scenes. Make the picture match the story beat
                    (e.g. a lost pet must not be visible before it is found).

                COMPLETE SCENES (very important): every scene's picture must show ALL the characters that its narration
                mentions or that take part in that moment, together in the same frame, AND the surroundings that the
                narration implies (place, background, objects, weather, time of day).
                  - Before writing a scene, list who is in it and what the surroundings are. Then write the imagePrompt as:
                    "Characters: <every one of them>. Setting: <the place and the main background elements, objects, weather,
                    light>. Action: <what each character does, expression>. Framing: <shot type, angle>." Name EVERY character
                    in the "Characters:" line and say where each stands in the frame (left / centre / right, foreground /
                    background) so nobody is cropped out or forgotten.
                  - Pick a framing that can hold everyone (wide or medium-wide shot). Never use a close-up that would cut a
                    character out.
                  - If one scene cannot show all its characters and its surroundings clearly (too many characters, or the
                    narration moves between places or in time), SPLIT it into two or more scenes instead of cramming.
                    Each new scene gets its own narration and imagePrompt. The Target number of scenes above is a minimum:
                    the final count may be larger. Keep the introduction first and the closing lesson last.
                  - When the narration must stay word for word (source text), split it at a natural line break and keep the
                    original order and wording; do not rewrite it to fit.
                Write only that file, nothing else.
                """).formatted(topic, scenes, language,
                blankTo(style, chars == null || chars.isEmpty() ? "cinematic, photorealistic"
                        : "exactly the art style of the character reference images (same medium, rendering, palette)"),
                aspect);
    }

    static String flow(Project p, Scene s, String flowUrl, String mediaType, String target, Path projectDir) {
        boolean video = "video".equals(mediaType);
        // One Media Studio project = one Flow project: reuse the stored address, otherwise create it once.
        String navStep = p.flowProjectUrl != null && !p.flowProjectUrl.isBlank()
                ? ("1. Navigate to " + p.flowProjectUrl + " . This is the Flow project that belongs to this video: work ONLY inside it"
                   + " and do NOT create a new project. The browser uses a persistent profile; if you see a Google sign-in page or a"
                   + " landing page asking to sign in, STOP and report \"NEED_LOGIN\". If the page says the project does not exist or"
                   + " cannot be opened, go to " + flowUrl + ", create a project named \"Media Studio - " + p.name + "\" and use that.\n"
                   + "2. Make sure you are inside that project's workspace (not the project list).\n")
                : ("1. Navigate to " + flowUrl + " . The browser uses a persistent profile; if you see a Google sign-in page"
                   + " or a landing page asking to sign in, STOP and report \"NEED_LOGIN\".\n"
                   + "2. Open the Flow project named \"Media Studio - " + p.name + "\" if it already exists, otherwise create it"
                   + " (keep all scenes of this video in that one project). Stay inside the project's workspace.\n");
        StringBuilder refs = new StringBuilder();
        // 1) STYLE ANCHOR: an already approved scene of this video, so the new image matches the existing ones.
        Path styleImg = styleAnchor(p, s, projectDir);
        boolean hasStyle = styleImg != null;
        if (hasStyle) {
            refs.append("     - STYLE ANCHOR (existing scene of this video; copy its art style): ")
                    .append(styleImg.toAbsolutePath()).append('\n');
        }
        // 2) Modern history: the real photo of this moment.
        Path photo = scenePhoto(projectDir, s);
        if (photo != null) {
            refs.append("     - PHOTO REFERENCE (real historical photo of this moment): ")
                    .append(photo.toAbsolutePath()).append('\n');
        }
        // 3) Characters that appear in this scene.
        for (CharacterRef c : sceneCharacters(p, s)) {
            refs.append("     - CHARACTER ").append(c.name).append(": ")
                    .append(projectDir.resolve("assets").resolve(c.file).toAbsolutePath()).append('\n');
        }
        String refStep = refs.isEmpty() ? "" : """
                2b. REFERENCE IMAGES. Before generating, attach ALL of these images, in this order, so the result matches
                   the rest of the video (in video mode use "Ingredients to Video"; in image mode use the add-image /
                   reference button next to the prompt box). When the file chooser opens, call browser_file_upload with the
                   absolute path(s) below. If the tool accepts only a few images, keep the STYLE ANCHOR first, then the
                   PHOTO REFERENCE, then the characters. If the current mode really has no way to attach images, continue
                   with text only and mention it in your final message.
                %s""".formatted(refs);
        String photoLine = photo == null ? "" : "\n" + PHOTO_RULE + "\n";
        String matchLine = photoLine + (refs.isEmpty() ? "" : hasStyle
                ? "\nSTYLE MATCH (important): the new image must look like it was drawn by the same artist as the style"
                  + " anchor image: same medium, same colour palette (do not introduce new colours), same line work,"
                  + " same paper/background and lighting. Keep each character's face, hair and outfit exactly as in their"
                  + " reference images, but compose a completely new scene as described.\n"
                : "\nKeep each character's face, hair and outfit exactly as in their reference images; compose a"
                  + " completely new scene as described.\n");
        return """
                Use the Playwright browser tools (mcp__playwright__*) to generate %s in Google Flow.

                %s%s3. Choose the %s mode, set the aspect ratio closest to %s, and generate with this exact prompt:
                   ---
                   %s%s
                   ---
                4. Wait for generation to finish (take snapshots periodically; %s).
                4b. %s
                   Flow usually returns several variants: pick the one with NO defect. If every variant has a clear defect,
                   generate ONE more time with the same prompt plus a short sentence naming the defect to avoid (e.g. "Exactly
                   two arms per character."). Never more than one extra generation; then keep the best one available.
                5. Save the chosen result to the file %s (relative to the current directory):
                   - Preferred: use the result's download button; downloaded files land in ./downloads/.
                     Then move/rename the downloaded file to %s with Bash (mv).
                   - Fallback for images only: take an element screenshot of the generated image with
                     browser_take_screenshot (filename "scene-%s-flow.png"), it is saved in ./downloads/,
                     then move it to %s.
                6. Confirm the file exists with ls. Then write the file ./%s (JSON) with exactly
                   {"projectUrl":"<the full address of the Flow project page you worked in, as shown by the browser>"}
                   and close the browser (browser_close).
                Finish with one line: SAVED <path> or FAILED <reason>.
                """.formatted(
                video ? "a short video clip" : "an image",
                navStep,
                refStep,
                video ? (refs.isEmpty() ? "video (text-to-video)" : "video (Ingredients to Video)") : "image",
                p.aspect,
                imagePrompt(p, s), matchLine,
                video ? "video can take a few minutes" : "usually under a minute",
                QUALITY_CHECK.strip().replace("\n", "\n                   "),
                target, target, s.id, target, FLOW_RESULT);
    }

    /**
     * One Claude run that makes SEVERAL scenes in ONE browser session: Flow is opened once, the reference images are
     * uploaded once (they stay in the Flow project's library) and each scene only picks the ones it needs.
     *
     * @param targets scene id → file to save (relative to the project folder), in scene order
     */
    static String flowBatch(Project p, List<Scene> scenes, java.util.Map<String, String> targets, String flowUrl,
                            Path projectDir) {
        // Style anchor: the ⭐ scene, else the first scene that already has a picture; never a scene made in this batch.
        java.util.Set<String> batch = new java.util.HashSet<>();
        for (Scene s : scenes) batch.add(s.id);
        Path anchor = null;
        if (p.styleRefSceneId != null && !batch.contains(p.styleRefSceneId)) {
            anchor = p.scenes.stream().filter(x -> x.id.equals(p.styleRefSceneId)).findFirst()
                    .map(x -> stillImage(projectDir, x)).orElse(null);
        }
        if (anchor == null) {
            for (Scene x : p.scenes) {
                if (batch.contains(x.id)) continue;
                anchor = stillImage(projectDir, x);
                if (anchor != null) break;
            }
        }
        // Characters used by any scene of the batch, uploaded once.
        java.util.LinkedHashMap<String, CharacterRef> chars = new java.util.LinkedHashMap<>();
        for (Scene s : scenes) for (CharacterRef c : sceneCharacters(p, s)) chars.putIfAbsent(c.id, c);

        StringBuilder uploads = new StringBuilder();
        if (anchor != null) {
            uploads.append("   - STYLE ANCHOR (existing scene of this video; copy its art style): ")
                    .append(anchor.toAbsolutePath()).append('\n');
        }
        for (CharacterRef c : chars.values()) {
            uploads.append("   - CHARACTER ").append(c.name).append(": ")
                    .append(projectDir.resolve("assets").resolve(c.file).toAbsolutePath()).append('\n');
        }
        // Modern history: each scene's real photo (one photo may serve several scenes: upload it once).
        java.util.LinkedHashMap<Path, String> photos = new java.util.LinkedHashMap<>();
        for (Scene s : scenes) {
            Path ph = scenePhoto(projectDir, s);
            if (ph != null) photos.putIfAbsent(ph.toAbsolutePath(), "PHOTO " + (photos.size() + 1));
        }
        for (var e : photos.entrySet()) {
            uploads.append("   - ").append(e.getValue()).append(" (real historical photo): ").append(e.getKey()).append('\n');
        }

        StringBuilder list = new StringBuilder();
        int n = 0;
        for (Scene s : scenes) {
            n++;
            StringBuilder names = new StringBuilder();
            for (CharacterRef c : sceneCharacters(p, s)) names.append(names.isEmpty() ? "" : ", ").append(c.name);
            Path ph = scenePhoto(projectDir, s);
            String photoName = ph == null ? null : photos.get(ph.toAbsolutePath());
            list.append("SCENE ").append(n).append("/").append(scenes.size()).append("  (save as ").append(targets.get(s.id)).append(")\n")
                    .append("  Reference images to attach: ")
                    .append(anchor != null ? "STYLE ANCHOR" : n == 1 ? "(none yet)" : "the first image generated in this session (as style anchor)")
                    .append(photoName == null ? "" : " + " + photoName + " (as the PHOTO REFERENCE)")
                    .append(names.isEmpty() ? "" : " + characters: " + names).append('\n')
                    .append("  Prompt (use exactly the text between the lines):\n  ---\n")
                    .append(imagePrompt(p, s)).append('\n')
                    .append(photoName == null ? "" : PHOTO_RULE + "\n")
                    .append(anchor != null || n > 1
                            ? "STYLE MATCH (important): same artist as the style anchor: same medium, same colour palette (no new colours), "
                              + "same line work, same paper/background and lighting. Keep each character's face, hair and outfit exactly as in "
                              + "their reference images, but compose a completely new scene as described.\n"
                            : "")
                    .append("  ---\n\n");
        }

        String nav = p.flowProjectUrl != null && !p.flowProjectUrl.isBlank()
                ? "Navigate to " + p.flowProjectUrl + " . This is the Flow project that belongs to this video: work ONLY inside it and do NOT create"
                  + " a new project. If it cannot be opened, go to " + flowUrl + ", create a project named \"Media Studio - " + p.name + "\" and use that."
                : "Navigate to " + flowUrl + " . Open the Flow project named \"Media Studio - " + p.name + "\" if it already exists, otherwise create it"
                  + " (all scenes of this video go in that one project).";

        return """
                Use the Playwright browser tools (mcp__playwright__*) to generate %d images in Google Flow, ONE AFTER ANOTHER,
                in a SINGLE browser session. Do NOT close the browser between scenes: close it only once, at the very end.

                SETUP (once):
                1. %s The browser uses a persistent profile; if you see a Google sign-in page or a landing page asking to sign in,
                   STOP and report "NEED_LOGIN".
                2. Stay inside the project's workspace. Set the image mode and the aspect ratio closest to %s once.
                3. REFERENCE IMAGES: upload each of these files ONCE (file chooser -> browser_file_upload with the absolute path).
                   They stay in the project's media library. For every scene afterwards, add the references that scene lists by
                   SELECTING them from the library / already-uploaded items: never upload the same file again, and never
                   re-upload images you generated earlier. If a scene lists no reference, attach none.
                %s
                SCENES (in this order, each saved before starting the next):
                %s
                FOR EACH SCENE:
                a. Select that scene's references, enter its prompt exactly, generate.
                b. Wait for the result (poll every few seconds; usually under a minute).
                b2. %s
                   Flow usually returns several variants: pick the one with NO defect. If every variant has a clear defect,
                   generate that scene ONE more time with the same prompt plus a short sentence naming the defect to avoid.
                   Never more than one extra generation per scene; then keep the best one available.
                c. Save the chosen result to the given file (relative to the current directory): use the result's download button
                   (downloads land in ./downloads/) then move/rename it with Bash (mv); fallback: browser_take_screenshot of the
                   image element, then move it. Confirm with ls.
                d. If a scene fails with an ordinary error, retry it once, then write it down as FAILED and continue with the next.
                e. If Flow shows "unusual activity", a CAPTCHA / verification, an account or quota restriction, or any message
                   saying automated use is detected: do NOT retry, do NOT try to get around it, do not open other pages to
                   work around it. Stop at once: write this scene and every remaining scene as FAILED with the reason
                   UNUSUAL_ACTIVITY, write the result file and close the browser.
                f. After a scene is saved, wait about 30 seconds (browser_wait_for) before starting the next one, so requests
                   are not sent back to back.
                Work efficiently: prefer targeted actions over full page snapshots, and do not re-read pages you already understand.

                AT THE END: write the file ./%s (JSON) with exactly
                {"projectUrl":"<full address of the Flow project page you worked in>","saved":["<scene numbers saved>"],"failed":["<scene numbers failed>"]}
                then close the browser (browser_close).
                Finish with one line per scene: "SCENE <n> SAVED <path>" or "SCENE <n> FAILED <reason>".
                """.formatted(scenes.size(), nav, p.aspect,
                uploads.isEmpty() ? "   (no reference images for this batch)\n" : uploads.toString(), list,
                QUALITY_CHECK.strip().replace("\n", "\n                   "), FLOW_RESULT);
    }

    /** The scene's picture when it is a still image file that exists, else null. */
    static Path stillImage(Path projectDir, Scene x) {
        if (x == null || x.mediaFile == null) return null;
        String f = x.mediaFile.toLowerCase();
        if (!(f.endsWith(".png") || f.endsWith(".jpg") || f.endsWith(".jpeg") || f.endsWith(".webp"))) return null;
        Path path = projectDir.resolve("assets").resolve(x.mediaFile);
        return java.nio.file.Files.exists(path) ? path : null;
    }

    /** Written by the Flow task so the backend can remember which Flow project belongs to this video. */
    static final String FLOW_RESULT = ".flow-result.json";

    /**
     * The image Flow should copy the look from: the project's ⭐ style-reference scene, else the closest earlier
     * scene that has an image, else the first scene that has one. Never the scene being generated.
     */
    static Path styleAnchor(Project p, Scene current, Path projectDir) {
        Path assets = projectDir.resolve("assets");
        java.util.function.Function<Scene, Path> img = sc -> {
            if (sc == null || sc.id.equals(current.id) || sc.mediaFile == null) return null;
            String f = sc.mediaFile.toLowerCase();
            if (!(f.endsWith(".png") || f.endsWith(".jpg") || f.endsWith(".jpeg") || f.endsWith(".webp"))) return null;
            Path path = assets.resolve(sc.mediaFile);
            return java.nio.file.Files.exists(path) ? path : null;
        };
        if (p.styleRefSceneId != null) {
            Scene ref = p.scenes.stream().filter(x -> x.id.equals(p.styleRefSceneId)).findFirst().orElse(null);
            Path r = img.apply(ref);
            if (r != null) return r;
        }
        int idx = -1;
        for (int i = 0; i < p.scenes.size(); i++) if (p.scenes.get(i).id.equals(current.id)) idx = i;
        for (int i = idx - 1; i >= 0; i--) {
            Path r = img.apply(p.scenes.get(i));
            if (r != null) return r;
        }
        for (Scene sc : p.scenes) {
            Path r = img.apply(sc);
            if (r != null) return r;
        }
        return null;
    }

    static String flowCheck(String flowUrl) {
        return """
                Use the Playwright browser tools (mcp__playwright__*) only.
                1. Navigate to %s and wait a few seconds for it to load.
                2. Take a snapshot. Decide whether the user is signed in to Google Flow:
                   signed in = you can see the Flow workspace / project list / "New project" or similar, or an account avatar;
                   not signed in = a Google sign-in page, a "Sign in" / "Create with Flow" landing button, or an access error.
                3. Close the browser (browser_close).
                Your final message must be exactly one line: LOGGED_IN <short evidence> or NEED_LOGIN <short evidence>.
                """.formatted(flowUrl);
    }

    static String canva(Project p, Scene s, String target) {
        String aspectEnum = switch (p.aspect) {
            case "9:16" -> "PORTRAIT_9_16";
            case "1:1" -> "SQUARE_1_1";
            default -> "LANDSCAPE_16_9";
        };
        String folderStep = p.canvaFolderId != null && !p.canvaFolderId.isBlank()
                ? "Use the existing Canva folder id " + p.canvaFolderId + " (do not create another)."
                : "Create a Canva folder with mcp__canva__create-folder: name \"Media Studio - " + p.name
                  + "\", parent_folder_id \"root\". Remember its folder_id.";
        // Character images first (identity), then the approved scene (art style), capped to keep the request sane.
        List<CharacterRef> chars = sceneCharacters(p, s);
        StringBuilder refs = new StringBuilder();
        StringBuilder refNames = new StringBuilder();
        for (CharacterRef c : chars) {
            refs.append(c.canvaMediaId != null ? "{\"type\":\"MEDIA\",\"id\":\"" + c.canvaMediaId + "\"}"
                    : "{\"type\":\"MEDIA\",\"id\":\"<media id of " + c.name + " from step 0>\"}").append(", ");
            refNames.append(refNames.isEmpty() ? "" : ", ").append(c.name);
        }
        boolean styleRef = p.styleRefMediaId != null && !p.styleRefMediaId.isBlank();
        if (styleRef) refs.append("{\"type\":\"MEDIA\",\"id\":\"").append(p.styleRefMediaId).append("\"}, ");
        String refStep;
        if (refs.isEmpty()) {
            refStep = "No reference image yet (this image becomes the style reference for the next scenes); omit imageReferences.";
        } else {
            String list = refs.substring(0, refs.length() - 2);
            refStep = """
                    Pass imageReferences: [%s].
                    %s%sAdd this sentence at the end of the prompt: "Keep every character's face, hair, skin tone, outfit
                    and colours exactly as in the reference images and keep the same art style; compose a completely new
                    scene as described above, do not copy a reference composition, and include only the characters this
                    scene names."
                    """.formatted(list,
                    chars.isEmpty() ? "" : "The first " + chars.size() + " reference image(s) show the characters " + refNames
                            + " (in that order). ",
                    styleRef ? "The last one is an approved earlier scene of this video (art style anchor). " : "");
        }
        StringBuilder upload = new StringBuilder();
        for (CharacterRef c : chars) {
            if (c.canvaMediaId != null) continue;
            upload.append("  - ").append(c.name).append(" (id ").append(c.id).append("): ./assets/").append(c.file).append('\n');
        }
        String uploadStep = upload.isEmpty() ? "Character reference images are already in Canva; skip this step."
                : """
                  Upload these character reference images to Canva, one at a time:
                  %s  For each: call mcp__canva__create-upload-url, then run with Bash
                    curl -s -X POST -H "Content-Type: application/octet-stream" --data-binary @"<file>" "<upload_url>"
                  and take the media id from the JSON response (a new upload URL is needed for every file).
                  Move each uploaded image into the project folder (after step 1) with mcp__canva__move-item-to-folder.
                  """.formatted(upload);

        String format = switch (p.aspect) {
            case "9:16" -> "Instagram Story";
            case "1:1" -> "Instagram Post (Square)";
            default -> "Presentation (16:9)";
        };
        int w = p.width(), h = p.height();
        String designStep = p.canvaDesignId != null && !p.canvaDesignId.isBlank()
                ? "Use the project's existing storyboard design " + p.canvaDesignId + " (do not create another)."
                : """
                  Create the project's storyboard design: mcp__canva__create-design with
                    brief "A plain blank canvas for video frames: solid black background, no text, no images, no decorations."
                    format "%s"
                  Poll mcp__canva__get-create-design-async-job (wait the polling_policy seconds with `sleep`) until completed.
                  If its page size is not %dx%d, use mcp__canva__resize-design (custom %dx%d) and use the resized design instead.
                  Move the design into the project folder with mcp__canva__move-item-to-folder.
                  Its first page is free to hold this scene.
                  """.formatted(format, w, h, w, h);
        String pageStep = s.canvaPageId != null && !s.canvaPageId.isBlank()
                ? "This scene already has page id " + s.canvaPageId + ": reuse it — delete the elements currently on it"
                  + " (delete_element on each element locator), then insert the new image. If that page no longer exists,"
                  + " add a new page as below."
                : "Use the first page if the design was just created and that page has no elements; otherwise append a"
                  + " new page with operation {\"type\":\"add_page\",\"width\":" + w + ",\"height\":" + h + "}, then"
                  + " re-read page_metadata to get the new page's id and page_number.";

        return """
                Use the Canva MCP tools (mcp__canva__*) to create the image for one scene of a video.
                All scenes of this video must look like the same film: same characters, same art style.
                Everything for this project lives in ONE Canva folder and ONE storyboard design (one page per scene).
                The user has pre-approved every step below, including committing edits to the storyboard design;
                do not wait for approval.

                Step 0 - character references. %s

                Step 1 - folder. %s

                Step 2 - storyboard design. %s

                Step 3 - generate. Call mcp__canva__generate-image with:
                  aspectRatio: "%s"
                  prompt: exactly the text between the lines below
                  ---
                  %s
                  ---
                  %s
                  generate-image only returns a jobId: poll mcp__canva__get-generate-image-job with that jobId
                  (run `sleep 5` with Bash between polls) until SUCCESS or FAILURE.
                  Keep the reusable media id from the result (e.g. "Its reusable Canva media id is MA...").
                  The image shown in that result is only a small preview; never save it.

                Step 4 - place on the scene's page. mcp__canva__read-design on the storyboard design with
                  open_transaction true and filter.fields ["page_metadata","design_content"].
                  %s
                  Then mcp__canva__edit-design (finalize "keep_open", page_index = that page's number) with
                    {"type":"insert_fill","page_id":"<page id>","asset_type":"image","asset_id":"<media id>",
                     "alt_text":"Scene %s","left":0,"top":0,"width":%d,"height":%d}
                  Check the returned thumbnail shows the image filling the page, then call edit-design again with
                  finalize "commit" and no operations.

                Step 5 - export full resolution. mcp__canva__export-design on the storyboard design:
                  format {"type":"png","pages":[<that page_number>],"width":%d,"height":%d}
                  then: curl -L -o "%s" "<the returned url>"   and confirm with ls.

                Step 5b - quality. Open the saved file with the Read tool.
                  %s
                  If it has a clear defect, go back to Step 3 ONCE: generate again with the same prompt plus one short sentence
                  naming the defect to avoid, then redo Steps 4-5 on the SAME page (replace the old image). Never more than one
                  extra generation; keep the better of the two.

                Step 6 - organise. Move the generated image (media id) into the project folder with
                  mcp__canva__move-item-to-folder.

                Step 7 - report. Write the file ./%s (this exact name; JSON, not the image) with exactly:
                  {"folderId":"<folder id>","designId":"<storyboard design id>","pageId":"<page id>","mediaId":"<media id>",
                   "characterMedia":{"<character id>":"<uploaded media id>", ...}}
                  (characterMedia lists only images uploaded in step 0; use {} if none.)

                Finish with one line: SAVED <path> or FAILED <reason>.
                Report "NEED_LOGIN" only if a Canva tool call itself says you are not authenticated.
                """.formatted(uploadStep, folderStep, designStep, aspectEnum, imagePrompt(p, s), refStep, pageStep,
                s.id, w, h, w, h, target, QUALITY_CHECK.strip().replace("\n", "\n                  "), CANVA_RESULT);
    }

    private static String blankTo(String s, String def) {
        return s == null || s.isBlank() ? def : s;
    }
}
