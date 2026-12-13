package com.mediastudio.project;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public class Project {
    public String id;
    public String name;
    /** 9:16 (default: every video, TikTok and YouTube alike, is vertical), 16:9 or 1:1 */
    public String aspect = "9:16";
    /** Slow zoom on still images. */
    public boolean kenBurns = true;
    public String topic = "";
    /**
     * Content niche: "history" (wars, resistance, civil wars: fixed cause → forces → events → result → meaning
     * structure, real facts only), "story" (tales, fables: characters + moral) or "explainer" (a "why / how" question
     * answered step by step with real facts, e.g. how ancient people survived the cold; one recurring host figure).
     */
    public static final java.util.Set<String> NICHES = java.util.Set.of("history", "story", "explainer");

    /** Scenes of a swipe-photo post: TikTok allows 35 photos and the cover slide takes one. */
    public static final int MAX_SCENES = 34;

    /**
     * Longest video we post to TikTok. User rule (2026-12-05): a ~6-minute history video was taken down, so videos
     * stay at most 3 minutes; posting a longer render is refused.
     */
    public static final int VIDEO_MAX_SECONDS = 180;

    /**
     * Length a narrated history video aims for (user rule 2026-12-06): about 160 seconds, leaving room under
     * {@link #VIDEO_MAX_SECONDS}. A war that needs more is told as a series of parts, never cut short.
     */
    public static final int VIDEO_TARGET_SECONDS = 160;

    /**
     * How fast the narration voice speaks, in words per second: VieNeu-TTS ("Hải Đăng", speed 1.0) read a
     * 500-word history script in 125.7 s (measured 2026-12-08), about 4 words/s.
     */
    public static final double VOICE_WORDS_PER_SECOND = 4.0;

    /** Scenes of a narrated video: about 8 seconds of voice each, plus pauses, gives {@link #VIDEO_TARGET_SECONDS}. */
    public static final int VIDEO_MAX_SCENES = 18;

    /** Most parts one history series may have. */
    public static final int MAX_SERIES_PARTS = 10;

    /**
     * Scene count the script step may write: at most {@link #MAX_SCENES} for a TikTok swipe-photo post and at most
     * {@link #VIDEO_MAX_SCENES} for a narrated TikTok video (3-minute limit). A long "explainer" video is made for
     * YouTube and has no limit.
     */
    public static int sceneCap(int n, boolean slides, String niche) {
        if (slides) return Math.max(1, Math.min(n, MAX_SCENES));
        if ("explainer".equals(niche)) return Math.max(1, n);
        return Math.max(1, Math.min(n, VIDEO_MAX_SCENES));
    }

    /** Art style for cute chibi characters (the "chibi" option of the script step). */
    public static final String CHIBI_STYLE = "cute chibi 3D cartoon style, super-deformed characters about 2-3 heads tall, "
            + "big round head, large sparkling expressive eyes, small rounded body, soft pastel-rich colours, "
            + "smooth clean shading, lighting and palette following each scene mood, toy-like charm, detailed but simple backgrounds";
    public String niche = "history";

    /** The three kinds of post the user makes; one is confirmed before a new project is created. */
    public static final java.util.Set<String> KINDS = java.util.Set.of("tiktok-slides", "tiktok-video", "youtube-video",
            "youtube-short");
    /**
     * tiktok-slides (swipe photos 3:4), tiktok-video (narrated, under 3 minutes), youtube-video (long narrated),
     * youtube-short (a ~30-second narrated stick-figure explainer for YouTube Shorts); null = older project.
     */
    public String kind;
    /** Structure video ("how it works inside"): id of the object template its 3D shots come from; null otherwise. */
    public String teardown;
    /** Spoken length a YouTube Short aims at; YouTube counts a vertical video up to 3 minutes as a Short. */
    public static final int SHORT_TARGET_SECONDS = 30;
    public static final int SHORT_MAX_SECONDS = 180;

    /** Whether a kind is posted on YouTube (else TikTok). */
    public static boolean youtubeKind(String kind) {
        return "youtube-video".equals(kind) || "youtube-short".equals(kind);
    }

    /** Whether this project goes to YouTube; older projects without a kind: English ones do. */
    public boolean youtube() {
        return kind == null ? english() : youtubeKind(kind);
    }

    public boolean short_() {
        return "youtube-short".equals(kind);
    }

    /** Narration language: "vi" (VieNeu voices) or "en" (English, Kokoro voices); scripts, subtitles and YouTube text follow it. */
    public static final java.util.Set<String> LANGUAGES = java.util.Set.of("vi", "en");
    public String language = "vi";

    public boolean english() {
        return "en".equals(language);
    }

    /** The language's name as the script writer is told it. */
    public String languageName() {
        return english() ? "English" : "Vietnamese";
    }

    /** Sets the narration language (null / blank = Vietnamese). */
    public void applyLanguage(String lang) {
        String l = lang == null || lang.isBlank() ? "vi" : lang.trim().toLowerCase(java.util.Locale.ROOT);
        if (!LANGUAGES.contains(l)) throw new IllegalArgumentException("Ngôn ngữ không hợp lệ: " + lang);
        language = l;
    }

    /**
     * Sets up a new project for one of {@link #KINDS}: every kind is 9:16 (swipe photos are exported 3:4).
     * tiktok-slides = words on the pictures, no voice; tiktok-video = narrated, TikTok's 3-minute limit;
     * youtube-video = a long narrated explainer with subtitles at the bottom and crossfades.
     */
    public void applyKind(String k) {
        if (!KINDS.contains(k)) {
            throw new IllegalArgumentException("Hãy chọn loại bài: list ảnh TikTok, video TikTok, video YouTube hoặc Short YouTube");
        }
        kind = k;
        aspect = "9:16";
        switch (k) {
            case "tiktok-slides" -> { slides = true; scriptMode = true; slideRatio = "3:4"; }
            case "tiktok-video" -> { slides = false; scriptMode = false; }
            // Short: words where the picture is calm (YouTube's buttons and title cover the bottom), quick cuts.
            case "youtube-short" -> { slides = false; scriptMode = false; niche = "explainer"; textStyle = "bold"; crossfade = false; }
            default -> { slides = false; scriptMode = false; niche = "explainer"; textStyle = "bottom"; crossfade = true; }
        }
    }
    /**
     * History series: this video is part {@link #seriesPart} of {@link #seriesParts} (both null = a single video).
     * Set by the script step; the whole war is told across the parts so nothing has to be cut.
     */
    public Integer seriesPart;
    public Integer seriesParts;
    /** Outline of the whole series: what each part covers, so every part knows where it starts and stops. */
    public String seriesPlan;
    /** Size of exported swipe photos: "video" (same as the video), "3:4" or "1:1". */
    public String slideRatio = "3:4";
    public Instant createdAt = Instant.now();
    public Instant updatedAt = Instant.now();
    public List<Scene> scenes = new ArrayList<>();
    /** Latest rendered file name inside output/. */
    public String lastRender;
    /** Latest swipe-through image set ("slides"): JPG file names and the zip, all inside output/. */
    public List<String> slideFiles = new ArrayList<>();
    public String slidesZip;
    /** The project's music cut from its start point, exported with the slides (null = no music). */
    public String slidesMusic;

    /**
     * "Style bible": fixed description of every character (face, hair, clothes, age) and the
     * art style / palette / lighting. Prepended to every image prompt so scenes stay consistent.
     */
    public String styleBible = "";

    /** Narration voice for this project (VieNeu voice name); null = Settings default. */
    public String voice;
    /** Reading tempo for this project (0.5–2.0); null = Settings default. */
    public Double voiceSpeed;

    /**
     * true = "script" mode: no audio is made or used; each scene's narration is drawn on the picture
     * (in its calmest area, colours taken from the image) for a person to read aloud.
     * false = voice-over: each scene's narration is read by VieNeu-TTS (preset or cloned voice) and the video
     * gets an .srt. New projects start with voice-over; swipe-photo posts (posts list) use script mode.
     */
    public boolean scriptMode = false;
    /** Voice-over mode: also draw each scene's narration on the picture while it is read (true = words + voice). */
    public boolean voiceScript = true;
    /**
     * How the words appear on a video: "calm" = the scene's whole narration in the picture's calmest area;
     * "bottom" = subtitles, one short phrase at a time at the bottom centre, timed with the voice;
     * "bold" = like calm, but big bold white words with a thick outline and no shade, key words in yellow (Shorts).
     */
    public String textStyle = "calm";
    public static final java.util.Set<String> TEXT_STYLES = java.util.Set.of("calm", "bottom", "bold");
    /** true = scenes melt into each other (crossfade) instead of cutting; the voice is not shifted. */
    public boolean crossfade = false;

    /** true when the words are drawn as bottom subtitles. */
    public boolean bottomSubtitles() {
        return "bottom".equals(textStyle);
    }

    /** true when the words are drawn big and bold with key words highlighted (Shorts). */
    public boolean boldText() {
        return "bold".equals(textStyle);
    }
    /** Background music (no vocals) file inside assets/, looped under the whole video; null = none. */
    public String musicFile;
    /** Music level 0.0–1.0 relative to the voice. */
    public Double musicVolume = 0.25;
    /** Seconds into the music file where it starts; the part before is cut off when rendering. */
    public Double musicStart = 0.0;
    /**
     * Level of the scenes' sound effects (swords, horses, drums…) 0.0–1.0 relative to the voice; 0 = no effects.
     * They also dip while someone is speaking.
     */
    public Double sfxVolume = DEFAULT_SFX_VOLUME;
    public static final double DEFAULT_SFX_VOLUME = 0.5;

    /** Cover slide (first picture of the swipe-through set): story title, a one-line teaser and the scene whose
     *  picture is the background (1-based). Written by Claude when blank; editable. */
    public String coverTitle = "";
    public String coverTeaser = "";
    public Integer coverScene;
    /** Cover layout: classic | year | banner | cinema | impact; "" = auto (picked from the project id, so covers differ). */
    public String coverStyle = "";
    /** TikTok caption (description + hashtags), generated by Claude and editable. Max 2200 chars. */
    public String tiktokCaption = "";
    /** Title of the TikTok photo post (TikTok's separate "title" field, max 90 chars), generated with the caption. */
    public String tiktokTitle = "";
    /** Uploads to TikTok made from this project. */
    public List<TiktokPost> tiktokPosts = new ArrayList<>();
    /** TikTok channel (AppSettings.channels id) this project posts to; null = the default one for its language. */
    public String tiktokChannelId;
    /** YouTube channel (AppSettings.channels id) this project uploads to; null = the default one for its language. */
    public String youtubeChannelId;

    // --- YouTube (posted through YouTube Studio in the browser, see youtube/YoutubePoster) ---
    /** Video title on YouTube (max 100 chars), written by Claude from the script and editable. */
    public String youtubeTitle = "";
    /** Description with chapters (timestamps computed from the scene lengths), sources and hashtags. Max 5000 chars. */
    public String youtubeDescription = "";
    /** Tags for YouTube's "Tags" box, comma separated (max 500 chars in total). */
    public String youtubeTags = "";
    /** Thumbnail (1280x720 JPG in output/), drawn with Flow and lettered by the app. */
    public String youtubeThumbnail;
    /** What the thumbnail picture shows (English image prompt) and its two lines of big text. */
    public String youtubeThumbPrompt = "";
    public String youtubeThumbBig = "";
    public String youtubeThumbSmall = "";
    /** Which side of the thumbnail holds the text: "left" or "right". */
    public String youtubeThumbSide = "right";
    /** Uploads to YouTube made from this project, newest first. */
    public List<YoutubePost> youtubePosts = new ArrayList<>();

    public static class YoutubePost {
        /** Name of the channel it went to (null = posted before channels existed). */
        public String channel;
        /** PRIVATE | UNLISTED | PUBLIC | SCHEDULE */
        public String visibility;
        /** For SCHEDULE: when it goes public (Vietnam time, "yyyy-MM-dd HH:mm"). */
        public String scheduledAt;
        public String file;
        /** https://youtu.be/… when YouTube Studio showed the link. */
        public String url;
        public String status;
        public String message;
        public Instant createdAt = Instant.now();
    }

    /** Sounds last found in TikTok's library for this post, to listen to before posting (newest search only). */
    public List<SoundOption> soundOptions = new ArrayList<>();
    public String soundQuery;

    public static class SoundOption {
        public String title;
        public String artist;
        public String duration;
        /** Preview clip in output/ (null when it could not be fetched: use pageUrl). */
        public String file;
        /** tiktok.com/music/… page: opens the sound in the TikTok app. */
        public String pageUrl;
    }

    public static class TiktokPost {
        /** Name of the channel it went to (null = posted before channels existed). */
        public String channel;
        public String publishId;
        /** draft (inbox) or direct */
        public String mode;
        public String file;
        public String privacy;
        public String status;
        public String failReason;
        public List<String> postIds = new ArrayList<>();
        public Instant createdAt = Instant.now();
    }

    // --- Publishing queue (owned by the server: PublishQueue writes these, the project save does not) ---
    /** When the post should go out; null = not scheduled (posted only with "Đăng ngay"). */
    public Instant scheduledAt;
    /** null = not in the queue; QUEUED, PREPARING, READY, POSTING, POSTED, FAILED. */
    public String queueState;
    public String queueError;
    /** Step being worked on, e.g. "Tạo hình Flow". */
    public String queueStep;
    public String queuePrivacy = "SELF_ONLY";
    public boolean queueAiLabel = true;
    /** Scene count for the script step (null = niche default). */
    public Integer queueScenes;
    /**
     * true = made to be posted on TikTok as swipe photos, so at most {@link #MAX_SCENES} scenes (35 photos with
     * the cover). false = a narrated video: no scene limit.
     */
    public boolean slides;
    /** Posts list: write the script with cute chibi characters. */
    public boolean queueChibi;
    /** true = when ready, save the post as a TikTok Studio draft right away (no posting time, nothing published). */
    public boolean queueDraft;
    /** Where the posts list publishes: null / "tiktok" = TikTok swipe photos, "youtube" = a narrated video on YouTube. */
    public String queueTarget;
    /** Posts list, YouTube: PRIVATE (default), UNLISTED or PUBLIC. */
    public String queueYoutubeVisibility = "PRIVATE";
    public Instant postedAt;

    /** True when the posts list makes a narrated video and uploads it to YouTube. */
    public boolean youtubeTarget() {
        return "youtube".equals(queueTarget);
    }

    /** Source images (book pages, illustrations, photos…) the video is built from; files in assets/. */
    public List<String> sources = new ArrayList<>();
    /** Text transcribed from the sources by the analysis (used verbatim for poems / stories). */
    public String sourceText = "";

    /** Reference images uploaded by the user; scenes must keep these characters' looks. */
    public List<CharacterRef> characters = new ArrayList<>();

    public CharacterRef character(String id) {
        return characters.stream().filter(c -> c.id.equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Character not found: " + id));
    }

    /** URL of this project's own Google Flow project (one Media Studio project = one Flow project). */
    public String flowProjectUrl;

    // --- Canva ---
    /** Canva folder holding every design of this project ("Media Studio – <name>"). */
    public String canvaFolderId;
    /**
     * One Canva design per project, one page per scene at the video size. Generated images are placed on
     * their scene's page and exported from there (the image tool alone only returns a small thumbnail).
     */
    public String canvaDesignId;
    /** Canva media id used as imageReferences for every later scene (characters + style anchor). */
    public String styleRefMediaId;
    /** Scene whose image is the current style reference. */
    public String styleRefSceneId;

    public int width() {
        return switch (aspect) {
            case "9:16" -> 1080;
            case "1:1" -> 1080;
            default -> 1920;
        };
    }

    public int height() {
        return switch (aspect) {
            case "9:16" -> 1920;
            case "1:1" -> 1080;
            default -> 1080;
        };
    }

    /**
     * How long a scene lasts in the video. Automatic: voice length + 0.3 s (voice mode), words / 3 (script mode),
     * else the scene's own duration. A length set by hand wins, but never cuts a voice-over short.
     */
    public double sceneDuration(Scene s, boolean audioPresent) {
        double fixed = s.duration == null || s.duration <= 0 ? 4.0 : s.duration;
        boolean custom = s.customDuration != null && s.customDuration > 0.2;
        // A silent scene (picture + sound effects only) lasts its set length.
        if (s.silent()) return custom ? s.customDuration : fixed;
        double pauses = s.leadSeconds() + s.holdSeconds();
        boolean voice = !scriptMode && audioPresent && s.audioDuration != null;
        double words = voice ? s.audioDuration + 0.3 : scriptMode ? Scene.scriptSeconds(s.narration, fixed) : fixed;
        if (custom) {
            if (voice) return Math.max(s.customDuration, pauses + words);
            return pauses > 0 ? Math.max(s.customDuration, pauses + 0.5) : s.customDuration;
        }
        return pauses + words;
    }

    /**
     * When the words of a scene are on screen / the voice speaks, as {start, end} seconds inside a scene of
     * {@code dur} seconds: from its lead to {@code dur} minus its hold (never shorter than 0.5 s).
     */
    public static double[] wordsWindow(Scene s, double dur) {
        double start = Math.min(s.leadSeconds(), Math.max(0, dur - 0.5));
        double end = Math.max(start + 0.5, dur - s.holdSeconds());
        return new double[]{start, Math.min(dur, end)};
    }

    public Scene scene(String sceneId) {
        return scenes.stream().filter(s -> s.id.equals(sceneId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Scene not found: " + sceneId));
    }
}
