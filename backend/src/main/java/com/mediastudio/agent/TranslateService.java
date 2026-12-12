package com.mediastudio.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.mediastudio.job.Job;
import com.mediastudio.job.JobService;
import com.mediastudio.project.Project;
import com.mediastudio.project.ProjectService;
import com.mediastudio.project.Scene;
import com.mediastudio.project.CharacterRef;
import com.mediastudio.render.SfxCue;
import com.mediastudio.settings.SettingsService;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Makes an English copy of a finished Vietnamese video project: the same pictures, music and sound effects, with the
 * narration translated (the voice, the render and the YouTube texts are made again in English afterwards).
 */
@Service
public class TranslateService {
    static final String OUT = "translation.json";

    private final ProjectService projects;
    private final JobService jobs;
    private final ClaudeCli claude;
    private final SettingsService settings;

    public TranslateService(ProjectService projects, JobService jobs, ClaudeCli claude, SettingsService settings) {
        this.settings = settings;
        this.projects = projects;
        this.jobs = jobs;
        this.claude = claude;
    }

    /** Starts the job; the new project's id is in the job's title once it is created (and in the log). */
    public Job toEnglish(String sourceId) {
        Project src = projects.get(sourceId);
        if (src.english()) throw new IllegalArgumentException("Dự án này đã là tiếng Anh");
        if (src.scenes.stream().allMatch(s -> s.narration == null || s.narration.isBlank())) {
            throw new IllegalArgumentException("Dự án chưa có lời đọc để dịch");
        }
        return jobs.start("translate", "Dịch sang tiếng Anh: " + src.name, sourceId, null, ctx -> {
            Project copy = copyProject(src);
            ctx.log("▶ Đã chép hình, nhạc sang dự án mới " + copy.id + " (" + copy.name + ")");
            Path dir = projects.dir(copy.id);
            Path out = dir.resolve(OUT);
            Files.deleteIfExists(out);
            // The host figure takes the English channel's host name (or an English one Claude picks).
            String from = host(copy, settings.get().hostFor(src.youtube() ? "youtube" : "tiktok",
                    src.language, src.youtube() ? src.youtubeChannelId : src.tiktokChannelId));
            String to = settings.get().hostFor("youtube", "en", null);
            claude.runWriting(prompt(copy, from, to), "You translate narration scripts for an English YouTube channel. Never ask questions.",
                    dir, List.of("Write"), false, "claude", null, ctx);
            if (!Files.exists(out)) throw new IOException("AI không tạo " + OUT);
            JsonNode j = projects.mapper().readTree(out.toFile());
            String renamed = from.isEmpty() ? "" : j.path("host").asText("").strip();
            Project done = projects.mutate(copy.id, p -> {
                apply(p, j);
                if (!renamed.isEmpty() && !renamed.equals(from)) renameHost(p, from, renamed);
            });
            if (!renamed.isEmpty() && !renamed.equals(from)) ctx.log("  Nhân vật dẫn chuyện: " + from + " → " + renamed);
            long translated = done.scenes.stream().filter(s -> s.narration != null && !s.narration.isBlank()).count();
            ctx.log("✔ Đã dịch " + translated + " cảnh. Dự án tiếng Anh: " + done.id);
            ctx.log("NEW_PROJECT " + done.id);
        });
    }

    /** Copies the project folder (pictures, music, references) without voices, renders and YouTube results. */
    Project copyProject(Project src) throws IOException {
        Project p = projects.create(null, src.aspect);
        Path from = projects.dir(src.id), to = projects.dir(p.id);
        Path assets = from.resolve("assets");
        if (Files.isDirectory(assets)) {
            try (Stream<Path> files = Files.list(assets)) {
                for (Path f : files.toList()) {
                    String n = f.getFileName().toString();
                    if (!Files.isRegularFile(f) || n.matches("scene-.*-voice.*\\.wav")) continue;
                    Files.copy(f, to.resolve("assets").resolve(n), StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
        String newId = p.id;
        String json = projects.mapper().writeValueAsString(src);
        Project c = projects.mapper().readValue(json, Project.class);
        c.id = newId;
        c.name = "[EN] " + (src.name == null || src.name.isBlank() ? (src.topic == null ? "" : cut(src.topic, 60)) : src.name);
        c.createdAt = java.time.Instant.now();
        c.language = "en";
        c.kind = src.short_() ? "youtube-short" : "youtube-video"; // English goes to the English YouTube channel
        c.youtubeChannelId = null; // the English channel, not the source's Vietnamese one
        c.tiktokChannelId = null;
        c.voice = null; // VieNeu voice ids mean nothing to Kokoro: use the English default
        c.lastRender = null;
        c.slideFiles = new ArrayList<>();
        c.slidesZip = null;
        c.slidesMusic = null;
        c.youtubeTitle = "";
        c.youtubeDescription = "";
        c.youtubeTags = "";
        c.youtubeThumbnail = null;
        c.youtubeThumbPrompt = "";
        c.youtubeThumbBig = "";
        c.youtubeThumbSmall = "";
        c.youtubePosts = new ArrayList<>();
        c.tiktokPosts = new ArrayList<>();
        c.tiktokCaption = "";
        c.tiktokTitle = "";
        c.coverTitle = "";
        c.coverTeaser = "";
        c.queueState = null;
        c.queueError = null;
        c.queueStep = null;
        c.queueTarget = null;
        c.scheduledAt = null;
        c.postedAt = null;
        for (Scene s : c.scenes) {
            s.audioFile = null;
            s.audioDuration = null;
        }
        return projects.save(c);
    }

    static String prompt(Project p) throws IOException {
        return prompt(p, "", "");
    }

    /**
     * The source's host-figure name when it really is in this project (narration or characters), else "": a
     * project that never used it has nothing to rename.
     */
    static String host(Project p, String name) {
        if (name == null || name.isBlank()) return "";
        Pattern w = word(name.strip());
        boolean used = p.characters.stream().anyMatch(c -> w.matcher(c.name == null ? "" : c.name).find())
                || p.scenes.stream().anyMatch(s -> s.narration != null && w.matcher(s.narration).find());
        return used ? name.strip() : "";
    }

    private static Pattern word(String name) {
        return Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(name) + "(?![\\p{L}\\p{N}])");
    }

    /** Renames the host in everything that still says the old name (pictures prompts, style bible, characters). */
    static void renameHost(Project p, String from, String to) {
        Pattern w = word(from);
        String rep = Matcher.quoteReplacement(to);
        if (p.styleBible != null) p.styleBible = w.matcher(p.styleBible).replaceAll(rep);
        for (CharacterRef c : p.characters) {
            if (c.name != null) c.name = w.matcher(c.name).replaceAll(rep);
            if (c.description != null) c.description = w.matcher(c.description).replaceAll(rep);
        }
        for (Scene s : p.scenes) {
            if (s.imagePrompt != null) s.imagePrompt = w.matcher(s.imagePrompt).replaceAll(rep);
            if (s.narration != null) s.narration = w.matcher(s.narration).replaceAll(rep); // in case one was missed
        }
    }

    /** @param from the host's name in the source ("" = none), @param to the English channel's host name ("" = pick one) */
    static String prompt(Project p, String from, String to) throws IOException {
        String hostRule = from.isEmpty() || from.equals(to) ? ""
                : !to.isEmpty() ? """
                - The host figure "%s" is called "%s" in the English version: use that name everywhere instead, and
                  put "host": "%s" in the JSON.
                """.formatted(from, to, to)
                : """
                - The host figure is called "%s", a Vietnamese word that means nothing to English viewers. Give them a
                  short English name that an English voice reads easily and viewers remember, use it everywhere
                  instead, and put "host": "<that name>" in the JSON.
                """.formatted(from);
        StringBuilder script = new StringBuilder();
        for (Scene s : p.scenes) {
            if (s.narration == null || s.narration.isBlank()) continue;
            script.append("- id: ").append(s.id).append('\n')
                    .append("  narration: ").append(s.narration.trim().replace('\n', ' ')).append('\n');
            for (SfxCue c : s.sfx) {
                if (c.at != null && !c.at.isBlank()) script.append("  sound \"").append(c.key).append("\" starts at: ")
                        .append(c.at.trim()).append('\n');
            }
        }
        return """
                Translate this narrated explainer video (Vietnamese, a stick-figure cartoon for YouTube) into English for
                an international YouTube audience. It will be read aloud by an English text-to-speech voice and shown as
                subtitles, scene by scene over the same pictures.
                Topic: %s

                SCENES:
                %s
                Rules:
                - Natural, lively spoken English, like a good English-language explainer channel: short clear sentences,
                  the same facts, jokes, questions and tension as the original. Do not add or drop facts. Keep each
                  scene about as long as the original (the picture stays on screen while it is read).
                - Each scene's text must still match its own picture: never move ideas between scenes.
                - Explain briefly what an international viewer would not know (a Vietnamese term, place or custom) in
                  a few words, only where needed. Keep proper names; give Vietnamese names without diacritics
                  (Thang Long, not Thăng Long) so the voice can read them.
                - Write numbers the way they should be spoken when it matters (e.g. "minus thirty degrees Celsius",
                  "around 1,500 BC"); years and simple numbers can stay as digits.
                - Calls to action at the end ("follow", "subscribe", "comment") stay, in English.
                %s
                - For each sound effect cue, give "at": 1-4 words copied exactly from YOUR English narration of that
                  scene where the same moment happens.
                Write ./%s (overwrite) as exactly one JSON object:
                  {"name": "<short English project name>", "topic": "<the topic in English>", "host": "<if renamed>",
                   "scenes": [{"id": "<same id>", "narration": "...", "sfx": [{"key": "<same key>", "at": "..."}]}]}
                Include every scene listed above, same ids, same order. Write only that file.
                """.formatted(p.topic == null ? "" : p.topic, script, hostRule.stripTrailing(), OUT);
    }

    /** Puts the translation into the project; scenes the AI left out keep no narration rather than Vietnamese. */
    static void apply(Project p, JsonNode j) {
        Map<String, JsonNode> byId = new HashMap<>();
        for (JsonNode n : j.path("scenes")) byId.put(n.path("id").asText(""), n);
        List<String> missing = new ArrayList<>();
        for (Scene s : p.scenes) {
            if (s.narration == null || s.narration.isBlank()) continue;
            JsonNode n = byId.get(s.id);
            String en = n == null ? "" : n.path("narration").asText("").trim();
            if (en.isEmpty()) {
                missing.add(s.id);
                continue;
            }
            s.narration = en;
            Map<String, String> at = new HashMap<>();
            for (JsonNode c : n.path("sfx")) at.put(c.path("key").asText(""), c.path("at").asText("").trim());
            for (SfxCue c : s.sfx) {
                if (c.at == null || c.at.isBlank()) continue;
                String a = at.get(c.key);
                c.at = a == null || a.isEmpty() ? null : a; // not found = the sound starts with the scene
            }
        }
        if (!missing.isEmpty()) throw new IllegalStateException("AI bỏ sót " + missing.size() + " cảnh: " + missing);
        String name = j.path("name").asText("").trim();
        if (!name.isEmpty()) p.name = "[EN] " + cut(name, 80);
        String topic = j.path("topic").asText("").trim();
        if (!topic.isEmpty()) p.topic = topic;
    }

    private static String cut(String s, int n) {
        return s.length() <= n ? s : s.substring(0, n).trim();
    }
}
