package com.mediastudio.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.mediastudio.job.Job;
import com.mediastudio.job.JobService;
import com.mediastudio.project.Project;
import com.mediastudio.project.ProjectService;
import com.mediastudio.project.Scene;
import com.mediastudio.render.SfxCue;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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

    public TranslateService(ProjectService projects, JobService jobs, ClaudeCli claude) {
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
            claude.runWriting(prompt(copy), "You translate narration scripts for an English YouTube channel. Never ask questions.",
                    dir, List.of("Write"), false, "claude", null, ctx);
            if (!Files.exists(out)) throw new IOException("AI không tạo " + OUT);
            JsonNode j = projects.mapper().readTree(out.toFile());
            Project done = projects.mutate(copy.id, p -> apply(p, j));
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
        c.kind = "youtube-video";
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
                - For each sound effect cue, give "at": 1-4 words copied exactly from YOUR English narration of that
                  scene where the same moment happens.
                Write ./%s (overwrite) as exactly one JSON object:
                  {"name": "<short English project name>", "topic": "<the topic in English>",
                   "scenes": [{"id": "<same id>", "narration": "...", "sfx": [{"key": "<same key>", "at": "..."}]}]}
                Include every scene listed above, same ids, same order. Write only that file.
                """.formatted(p.topic == null ? "" : p.topic, script, OUT);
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
