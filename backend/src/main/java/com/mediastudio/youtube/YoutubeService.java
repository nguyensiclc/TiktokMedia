package com.mediastudio.youtube;

import com.fasterxml.jackson.databind.JsonNode;
import com.mediastudio.agent.AgentService;
import com.mediastudio.agent.ClaudeCli;
import com.mediastudio.agent.FlowApiService;
import com.mediastudio.agent.McpConfigWriter;
import com.mediastudio.job.Job;
import com.mediastudio.job.JobService;
import com.mediastudio.job.JobSteps;
import com.mediastudio.job.JobContext;
import com.mediastudio.project.CharacterRef;
import com.mediastudio.project.Project;
import com.mediastudio.project.ProjectService;
import com.mediastudio.project.Scene;
import com.mediastudio.settings.Channel;
import com.mediastudio.settings.SettingsService;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * YouTube for a finished video, without YouTube's API (an unaudited API project can only upload private videos):
 * <ul>
 *   <li>{@link #meta}: Claude writes the title, the description (hook, chapters, sources, hashtags), tags and the
 *       thumbnail idea; the chapter timestamps are computed here from the scene lengths, so they match the render.</li>
 *   <li>{@link #thumbnail}: Flow draws the thumbnail picture (with the character portraits as references) and the app
 *       letters it, so Vietnamese accents are always right.</li>
 *   <li>{@link #post}: Claude fills YouTube Studio through Playwright MCP, in the same persistent Chrome profile as
 *       TikTok Studio, where the user signed in to YouTube. Captchas and security checks are never solved.</li>
 * </ul>
 */
@Component
public class YoutubeService {
    public static final Set<String> VISIBILITY = Set.of("PRIVATE", "UNLISTED", "PUBLIC", "SCHEDULE");
    static final Map<String, String> VISIBILITY_LABEL = Map.of(
            "PRIVATE", "Private (Riêng tư)",
            "UNLISTED", "Unlisted (Không công khai)",
            "PUBLIC", "Public (Công khai)",
            "SCHEDULE", "Schedule (Lên lịch)");
    static final String META = "youtube-meta.json";
    static final String RESULT = "youtube-studio-result.json";
    static final String THUMB = "youtube-thumb.jpg";
    static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final ClaudeCli claude;
    private final McpConfigWriter mcp;
    private final ProjectService projects;
    private final JobService jobs;
    private final SettingsService settings;
    private final FlowApiService flow;
    private final com.mediastudio.render.FfmpegService ffmpeg;

    public YoutubeService(ClaudeCli claude, McpConfigWriter mcp, ProjectService projects, JobService jobs,
                          SettingsService settings, FlowApiService flow, com.mediastudio.render.FfmpegService ffmpeg) {
        this.ffmpeg = ffmpeg;
        this.claude = claude;
        this.mcp = mcp;
        this.projects = projects;
        this.jobs = jobs;
        this.settings = settings;
        this.flow = flow;
    }

    // ------------------------------------------------------------------ title, description, tags

    /** Claude writes the YouTube title, description, tags and thumbnail idea from the script. */
    public Job meta(String projectId) {
        Project p0 = projects.get(projectId);
        if (p0.scenes.stream().allMatch(s -> s.narration == null || s.narration.isBlank())) {
            throw new IllegalArgumentException("Dự án chưa có lời thoại để viết mô tả YouTube");
        }
        return jobs.start("youtube-meta", "Tiêu đề & mô tả YouTube", projectId, null, ctx -> {
            Project p = projects.get(projectId);
            Path dir = projects.dir(projectId);
            Path out = dir.resolve(META);
            Files.deleteIfExists(out);
            List<Double> starts = sceneStarts(p, dir.resolve("assets"));
            StringBuilder script = new StringBuilder();
            for (int i = 0; i < p.scenes.size(); i++) {
                Scene s = p.scenes.get(i);
                script.append(i + 1).append(". [").append(timestamp(starts.get(i))).append("] ")
                        .append(s.narration == null ? "" : s.narration.trim()).append('\n');
            }
            String ch = channel(p).name;
            String channel = ch == null ? "" : ch.trim();
            String length = timestamp(starts.get(starts.size() - 1));
            claude.runWriting(p.short_() ? shortMetaPrompt(p, channel, script.toString(), length)
                            : metaPrompt(p, channel, script.toString(), length),
                    "You write YouTube titles and descriptions for a professional educational channel. Never ask questions.",
                    dir, List.of("Write"), false, "claude", null, ctx);
            if (!Files.exists(out)) throw new IOException("AI không tạo " + META);
            JsonNode j = projects.mapper().readTree(out.toFile());

            String title = cut(j.path("title").asText("").replace('\n', ' ').trim(), 100);
            List<String[]> chapters = new ArrayList<>();
            for (JsonNode c : j.path("chapters")) {
                int scene = c.path("scene").asInt(0);
                String t = c.path("title").asText("").replace('\n', ' ').trim();
                if (scene >= 1 && scene <= p.scenes.size() && !t.isEmpty()) {
                    chapters.add(new String[]{String.valueOf(scene), t});
                }
            }
            List<String> lines = p.short_() ? List.of() : chapterLines(chapters, starts); // Shorts have no chapters
            List<String> places = texts(j.path("places"));
            List<String> hashtags = new ArrayList<>();
            for (String h : texts(j.path("hashtags"))) {
                String tag = h.replace(" ", "");
                if (!tag.isEmpty()) hashtags.add(tag.startsWith("#") ? tag : "#" + tag);
            }
            if (p.short_() && hashtags.stream().noneMatch(h -> h.equalsIgnoreCase("#shorts"))) hashtags.add(0, "#Shorts");
            String desc = description(j.path("intro").asText(""), lines, j.path("placesHeading").asText(""), places,
                    j.path("note").asText(""), j.path("cta").asText(""), hashtags, p.english());
            String tags = joinTags(texts(j.path("tags")));
            JsonNode th = j.path("thumbnail");
            projects.mutate(projectId, pr -> {
                pr.youtubeTitle = title;
                pr.youtubeDescription = desc;
                pr.youtubeTags = tags;
                if (!th.isMissingNode()) {
                    pr.youtubeThumbPrompt = th.path("prompt").asText(pr.youtubeThumbPrompt).trim();
                    pr.youtubeThumbBig = cut(th.path("big").asText(pr.youtubeThumbBig).trim(), 12);
                    pr.youtubeThumbSmall = cut(th.path("small").asText(pr.youtubeThumbSmall).trim(), 18);
                    String side = th.path("side").asText("right");
                    pr.youtubeThumbSide = "left".equals(side) ? "left" : "right";
                }
            });
            ctx.log("✔ Tiêu đề: " + title);
            ctx.log("✔ Mô tả (" + desc.length() + " ký tự, " + lines.size() + " chương):\n" + desc);
            ctx.log("✔ Thẻ: " + tags);
        });
    }

    /** Texts of a YouTube Short: a short title and description, #Shorts, no chapters and no thumbnail. */
    static String shortMetaPrompt(Project p, String channel, String script, String length) {
        return """
                Write the YouTube upload texts for this YouTube SHORT (a vertical video of about %s).
                Channel: %s
                Project: %s
                Topic: %s
                Script (scene number, [start time], narration):
                %s
                Language: %s. Write title, intro, cta and tags in that language.%s
                Rules:
                - title: 30-60 characters: the hook question or the striking fact with the key search words. No
                  clickbait the video does not deliver, no ALL CAPS, at most 1 emoji (or none), no hashtag in it.
                - intro: 1-2 short sentences: the question and a hint of the surprising answer. Start with one emoji.
                - cta: one short sentence inviting viewers to follow the channel for more (use its name when given).
                - hashtags: 3-5, the FIRST one "#Shorts", then a channel hashtag (from the channel name, no accents)
                  when there is a channel, then topic tags. No accents, no spaces.
                - tags: 6-10 search phrases, written normally (Vietnamese keeps its accents), most important first.
                Do not invent facts that are not in the script.
                Write ./%s (overwrite) as exactly one JSON object:
                  {"title": "...", "intro": "...", "cta": "...", "hashtags": ["#Shorts", "..."], "tags": ["..."]}
                Write only that file.
                """.formatted(length, channel.isEmpty() ? "(not set)" : channel, p.name, p.topic == null ? "" : p.topic,
                script, p.languageName(), p.english()
                        ? "\nAudience: viewers in the United States: American English, the words Americans search for." : "",
                META);
    }

    static String metaPrompt(Project p, String channel, String script, String length) {
        return """
                Write the YouTube upload texts for this narrated video, the way a professional educational channel does.
                Channel: %s
                Project: %s
                Topic: %s
                Video length: about %s
                Script (scene number, [start time], narration):
                %s
                Language: %s. Write title, intro, chapters, places, note, cta, tags and the thumbnail's big / small
                lines in that language (the examples below are Vietnamese: translate their idea, not their words).
                Rules:
                - title: 50-70 characters (never more than 100), a curiosity-driven question or promise with the key words
                  people search for (place / era / the striking number). No clickbait that the video does not deliver,
                  no ALL CAPS, at most 1 emoji (or none). If the channel name implies a series format, follow it
                  (e.g. channel "Xuyên Không Cùng Que" → "Xuyên không về <era / place>: <question>?").
                - intro: 2-3 sentences for the top of the description: sentence 1 states the question with the main
                  search words (they show in search results before "more"); sentence 2 teases the most surprising
                  answers without listing everything. Start it with one fitting emoji.
                - chapters: 8-14 chapters that follow the script's real sections. Each = {"scene": <scene number where
                  the chapter starts>, "title": "<2-6 words>"}. The first chapter MUST start at scene 1. Chapters at
                  least ~20 seconds apart (use the start times above). Chapter titles are short and concrete
                  ("Bí mật 1: lông thú giữ không khí"), not full sentences.
                - placesHeading + places: if the video names real places, finds, people, studies or works, a short
                  heading (e.g. "📍 Các địa điểm và phát hiện khảo cổ nhắc đến trong video:") and 3-8 bullets naming
                  them exactly as the narration does (no links, never invent one). Otherwise leave both empty.
                - note: one sentence of transparency, e.g. "🎨 Video hoạt hình minh hoạ, nội dung dựa trên khảo cổ học,
                  lịch sử và khoa học; một số chi tiết là phỏng đoán của các nhà khoa học, đã được nói rõ trong video."
                  (adapt it to this video).
                - cta: one sentence inviting viewers to subscribe (use the channel name when given) and to comment.
                - hashtags: 3-6. The FIRST three show above the title on YouTube: first a channel hashtag (from the
                  channel name, no accents, e.g. #xuyenkhongcungque) when there is a channel, then the 2 most relevant
                  topic tags. No accents, no spaces.
                - tags: 10-15 search phrases for YouTube's Tags box, written normally (Vietnamese keeps its accents),
                  most important first, total under 450 characters.
                - thumbnail: the idea for the thumbnail picture:
                    prompt: English, 60-120 words: the ONE most striking moment of the video, with the host character
                      big and close (a strong emotion on the face) and one curious object or place, strong colour
                      contrast. Name characters exactly as in the script. Do not describe any text.
                    big: the big line, at most 8 characters (a number or 1 short word, e.g. "-30°C", "1288", "VÌ SAO?").
                    small: the second line, at most 14 characters (e.g. "SỐNG SAO?").
                    side: "right" or "left": the side where the text goes (the character goes on the other side).
                Do not invent facts that are not in the script.
                Write ./%s (overwrite) as exactly one JSON object:
                  {"title": "...", "intro": "...", "chapters": [{"scene": 1, "title": "..."}], "placesHeading": "...",
                   "places": ["..."], "note": "...", "cta": "...", "hashtags": ["#..."], "tags": ["..."],
                   "thumbnail": {"prompt": "...", "big": "...", "small": "...", "side": "right"}}
                Write only that file.
                """.formatted(channel.isEmpty() ? "(not set)" : channel, p.name, p.topic == null ? "" : p.topic,
                length, script, p.languageName(), META);
    }

    /** Start second of every scene in the render, plus the total length as the last element. */
    static List<Double> sceneStarts(Project p, Path assets) {
        List<Double> out = new ArrayList<>();
        double t = 0;
        for (Scene s : p.scenes) {
            out.add(t);
            boolean audio = !p.scriptMode && s.audioFile != null && Files.exists(assets.resolve(s.audioFile));
            t += p.sceneDuration(s, audio);
        }
        out.add(t);
        return out;
    }

    /** 0:05, 3:25, 1:02:03 (YouTube's chapter format). */
    static String timestamp(double seconds) {
        int s = (int) Math.floor(seconds + 1e-6);
        int h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        return h > 0 ? String.format(Locale.ROOT, "%d:%02d:%02d", h, m, sec) : String.format(Locale.ROOT, "%d:%02d", m, sec);
    }

    /**
     * "0:00 Title" lines. YouTube shows chapters only when the first one is at 0:00, there are at least 3 and each
     * lasts at least 10 s: the first chapter is moved to 0:00, too-close ones are dropped, fewer than 3 = none.
     */
    static List<String> chapterLines(List<String[]> chapters, List<Double> starts) {
        List<String[]> sorted = new ArrayList<>(chapters);
        sorted.sort((a, b) -> Integer.compare(Integer.parseInt(a[0]), Integer.parseInt(b[0])));
        List<double[]> keep = new ArrayList<>();
        List<String> titles = new ArrayList<>();
        double total = starts.get(starts.size() - 1);
        for (String[] c : sorted) {
            double at = keep.isEmpty() ? 0 : starts.get(Integer.parseInt(c[0]) - 1);
            if (!keep.isEmpty() && at - keep.get(keep.size() - 1)[0] < 10) continue;
            if (total - at < 10) continue;
            keep.add(new double[]{at});
            titles.add(c[1]);
        }
        List<String> out = new ArrayList<>();
        if (keep.size() < 3) return out;
        for (int i = 0; i < keep.size(); i++) out.add(timestamp(keep.get(i)[0]) + " " + titles.get(i));
        return out;
    }

    static String description(String intro, List<String> chapters, String placesHeading, List<String> places,
                              String note, String cta, List<String> hashtags) {
        return description(intro, chapters, placesHeading, places, note, cta, hashtags, false);
    }

    static String description(String intro, List<String> chapters, String placesHeading, List<String> places,
                              String note, String cta, List<String> hashtags, boolean english) {
        StringBuilder d = new StringBuilder(intro.trim());
        if (!chapters.isEmpty()) d.append(english ? "\n\n⏱️ Chapters:\n" : "\n\n⏱️ Nội dung:\n").append(String.join("\n", chapters));
        if (!places.isEmpty()) {
            d.append("\n\n").append(!placesHeading.isBlank() ? placesHeading.trim()
                    : english ? "📍 Mentioned in the video:" : "📍 Nhắc đến trong video:");
            for (String pl : places) d.append("\n• ").append(pl);
        }
        if (!note.isBlank()) d.append("\n\n").append(note.trim());
        if (!cta.isBlank()) d.append("\n\n").append(cta.trim());
        if (!hashtags.isEmpty()) d.append("\n\n").append(String.join(" ", hashtags));
        String s = d.toString().replace("<", "‹").replace(">", "›"); // YouTube rejects < and > in descriptions
        return cut(s, 5000);
    }

    static String joinTags(List<String> tags) {
        Set<String> seen = new LinkedHashSet<>();
        int len = 0;
        for (String t : tags) {
            String tag = t.replace(",", " ").replace("<", "").replace(">", "").replaceAll("\\s+", " ").trim();
            if (tag.isEmpty() || seen.contains(tag)) continue;
            if (len + tag.length() + 1 > 480) break;
            seen.add(tag);
            len += tag.length() + 1;
        }
        return String.join(", ", seen);
    }

    // ------------------------------------------------------------------ thumbnail

    /** Flow draws the thumbnail picture (16:9, with the portraits as references); the app letters it. */
    public Job thumbnail(String projectId) {
        Project p0 = projects.get(projectId);
        if (p0.youtubeThumbPrompt == null || p0.youtubeThumbPrompt.isBlank()) {
            throw new IllegalArgumentException("Chưa có ý tưởng ảnh thu nhỏ: hãy bấm \"Claude viết tiêu đề & mô tả\" trước");
        }
        return jobs.start("youtube-thumb", "Ảnh thu nhỏ YouTube", projectId, null, ctx -> {
            Project p = projects.get(projectId);
            String prompt = thumbPrompt(p);
            List<String> refs = new ArrayList<>();
            for (CharacterRef c : p.characters) {
                if (c.file == null || c.file.isBlank() || c.name == null || c.name.isBlank()) continue;
                Path f = projects.file(projectId, "assets", c.file);
                if (Files.exists(f) && (p.characters.size() == 1 || p.youtubeThumbPrompt.contains(c.name.trim()))) {
                    refs.add(f.toAbsolutePath().toString());
                }
            }
            ctx.log("▶ Flow vẽ ảnh nền 16:9" + (refs.isEmpty() ? "" : " (" + refs.size() + " ảnh tham chiếu nhân vật)"));
            var r = flow.generate(List.of(prompt), List.of(refs), "16:9", "ms-" + projectId).get(0);
            if (r.image() == null) throw new IOException("Flow không vẽ được ảnh nền: " + r.error());
            Path bg = projects.file(projectId, "output", "youtube-thumb-bg.png");
            Files.write(bg, r.image());
            Path out = projects.file(projectId, "output", THUMB);
            YoutubeThumbnail.render(bg, p.youtubeThumbBig, p.youtubeThumbSmall, p.youtubeThumbSide, out);
            projects.mutate(projectId, pr -> pr.youtubeThumbnail = THUMB);
            ctx.log("✔ Ảnh thu nhỏ 1280x720: " + THUMB + " (" + Files.size(out) / 1024 + " KB)");
        });
    }

    /** Re-letters the last thumbnail picture with the current texts (no new drawing). */
    public void reletter(String projectId) throws IOException {
        Project p = projects.get(projectId);
        Path bg = projects.file(projectId, "output", "youtube-thumb-bg.png");
        if (!Files.exists(bg)) throw new IllegalArgumentException("Chưa có ảnh nền: hãy bấm \"Vẽ ảnh thu nhỏ\" trước");
        YoutubeThumbnail.render(bg, p.youtubeThumbBig, p.youtubeThumbSmall, p.youtubeThumbSide,
                projects.file(projectId, "output", THUMB));
        projects.mutate(projectId, pr -> pr.youtubeThumbnail = THUMB);
    }

    static String thumbPrompt(Project p) {
        String side = "left".equals(p.youtubeThumbSide) ? "left" : "right";
        String other = "left".equals(side) ? "right" : "left";
        String bible = p.styleBible == null ? "" : p.styleBible.trim();
        return (bible.isEmpty() ? "" : bible + "\n\n") + """
                YOUTUBE THUMBNAIL (one single full-bleed 16:9 picture):
                %s
                COMPOSITION: made to be noticed at a small size: the main character big and close on the %s half with
                a strong, readable facial expression, bold shapes, saturated colours and strong light / dark contrast.
                Keep the TOP of the %s half simple (plain sky, wall or soft background, no faces, no important details)
                because big text will be placed there later. ABSOLUTELY NO TEXT, letters, numbers or logos anywhere.
                """.formatted(p.youtubeThumbPrompt.trim(), other, side);
    }

    // ------------------------------------------------------------------ YouTube Studio

    /** The YouTube channel this project uploads to (picked, or the default one for its language). */
    Channel channel(Project p) {
        return settings.get().channelFor("youtube", p.language, p.youtubeChannelId);
    }

    /** Chrome profile signed in to that channel. */
    Path profile(Project p) {
        return settings.get().profile(channel(p));
    }

    /** Remembers the channel picked for this project's uploads (blank = keep the current choice). */
    public void useChannel(String projectId, String channelId) {
        if (channelId == null || channelId.isBlank()) return;
        Channel c = settings.get().channel(channelId);
        if (c == null || !c.youtube()) throw new IllegalArgumentException("Không có kênh YouTube này: " + channelId);
        projects.mutate(projectId, pr -> pr.youtubeChannelId = c.id);
    }

    /** Label for logs: the channel's name, or its id. */
    static String label(Channel c) {
        return c.name == null || c.name.isBlank() ? c.id : c.name;
    }

    /**
     * Uploads the last render through YouTube Studio in the browser.
     * @param visibility PRIVATE / UNLISTED / PUBLIC / SCHEDULE
     * @param scheduleAt for SCHEDULE: "yyyy-MM-dd HH:mm", Vietnam time
     * @param endScreen add an end screen (subscribe + best video for the viewer)
     */
    public Job post(String projectId, String visibility, String scheduleAt, boolean endScreen) {
        Project p = projects.get(projectId);
        if (!VISIBILITY.contains(visibility)) throw new IllegalArgumentException("Hãy chọn chế độ hiển thị");
        String when = null;
        if ("SCHEDULE".equals(visibility)) {
            try {
                LocalDateTime t = LocalDateTime.parse(scheduleAt == null ? "" : scheduleAt.trim(), WHEN);
                if (t.isBefore(LocalDateTime.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusMinutes(20))) {
                    throw new IllegalArgumentException("Giờ lên lịch phải sau bây giờ ít nhất 20 phút");
                }
                when = t.format(WHEN);
            } catch (java.time.format.DateTimeParseException e) {
                throw new IllegalArgumentException("Giờ lên lịch phải có dạng yyyy-MM-dd HH:mm, VD 2026-12-08 19:00");
            }
        }
        if (p.lastRender == null || !Files.exists(projects.file(projectId, "output", p.lastRender))) {
            throw new IllegalArgumentException("Chưa có video: hãy Xuất video trước");
        }
        if (p.youtubeTitle == null || p.youtubeTitle.isBlank()) {
            throw new IllegalArgumentException("Chưa có tiêu đề YouTube: hãy bấm \"Claude viết tiêu đề & mô tả\" trước");
        }
        if (AgentService.profileInUse(profile(p))) {
            throw new IllegalStateException("Chrome đang mở với profile của app — hãy đóng Chrome rồi bấm lại");
        }
        if (p.short_()) {
            Double length = ffmpeg.probeDuration(projects.file(projectId, "output", p.lastRender));
            if (length != null && length > Project.SHORT_MAX_SECONDS) {
                throw new IllegalArgumentException(String.format(java.util.Locale.ROOT,
                        "Video dài %d giây: YouTube chỉ coi video dọc tối đa %d giây là Short. Hãy bớt cảnh rồi xuất lại.",
                        Math.round(length), Project.SHORT_MAX_SECONDS));
            }
            endScreen = false; // Shorts have no end screens
        }
        String finalWhen = when;
        boolean finalEnd = endScreen;
        return jobs.start("youtube-studio", "YouTube Studio: " + VISIBILITY_LABEL.get(visibility)
                + (finalWhen == null ? "" : " " + finalWhen), projectId, null, ctx -> {
            Project pr0 = projects.get(projectId);
            Path dir = projects.dir(projectId);
            Path video = projects.file(projectId, "output", pr0.lastRender);
            Path srt = projects.file(projectId, "output", pr0.lastRender.replaceAll("\\.mp4$", ".srt"));
            Path thumb = pr0.youtubeThumbnail == null || pr0.short_() ? null
                    : projects.file(projectId, "output", pr0.youtubeThumbnail);
            if (thumb != null && !Files.exists(thumb)) thumb = null;
            Channel chan = channel(pr0);
            ctx.log("▶ Kênh: " + label(chan));
            ctx.log("▶ Mở YouTube Studio, tải " + pr0.lastRender + " lên, chế độ: " + VISIBILITY_LABEL.get(visibility)
                    + (finalWhen == null ? "" : " lúc " + finalWhen) + (thumb == null ? ", chưa có ảnh thu nhỏ" : "")
                    + (Files.exists(srt) ? ", có phụ đề .srt" : ""));
            Path out = dir.resolve(RESULT);
            Files.deleteIfExists(out);
            Path cfg = mcp.writePlaywright(dir.resolve(".mcp-youtube.json"), projects.folder(projectId, "downloads"),
                    profile(pr0));
            claude.run(postPrompt(video.toAbsolutePath().toString(), thumb == null ? null : thumb.toAbsolutePath().toString(),
                            Files.exists(srt) ? srt.toAbsolutePath().toString() : null, pr0.youtubeTitle,
                            pr0.youtubeDescription == null ? "" : pr0.youtubeDescription,
                            pr0.youtubeTags == null ? "" : pr0.youtubeTags, visibility, finalWhen, finalEnd,
                            pr0.english()),
                    "You operate YouTube Studio in a browser for the channel owner, who asked for this upload and"
                            + " approved every step described. Work autonomously; never ask questions. Never solve"
                            + " captchas or security checks.", dir, cfg, List.of("mcp__playwright", "Write"), ctx);
            if (!Files.exists(out)) throw new IOException("Claude không báo kết quả (" + RESULT + ")");
            JsonNode r = projects.mapper().readTree(out.toFile());
            String status = r.path("status").asText("FAILED");
            String msg = r.path("message").asText("");
            String url = r.path("url").asText("").trim();
            switch (status) {
                case "UPLOADED" -> {
                    Project.YoutubePost post = new Project.YoutubePost();
                    post.visibility = visibility;
                    post.scheduledAt = finalWhen;
                    post.file = pr0.lastRender;
                    post.url = url.startsWith("https://") ? url : null;
                    post.status = "UPLOADED";
                    post.channel = label(chan);
                    post.message = msg;
                    projects.mutate(projectId, pr -> pr.youtubePosts.add(0, post));
                    ctx.log("✔ Đã tải lên YouTube" + (post.url == null ? "" : ": " + post.url) + ". " + msg);
                }
                case "NEED_LOGIN" -> throw new IOException("Kênh " + label(chan) + " chưa đăng nhập: bấm \"Đăng nhập\" ở kênh"
                        + " đó (Cài đặt → Đăng bài hoặc ngay dưới nút Đăng), đăng nhập rồi ĐÓNG Chrome");
                case "BLOCKED" -> throw new IOException("YouTube yêu cầu xác minh (captcha/bảo mật): hãy mở Chrome, tự xác minh rồi thử lại. " + msg);
                default -> throw new IOException("Không đăng được: " + msg);
            }
        });
    }

    /**
     * One click from a finished render to YouTube: writes the title / description if missing, draws the thumbnail if
     * missing (a failed thumbnail does not stop the upload), then uploads through YouTube Studio.
     * Same arguments as {@link #post}.
     */
    public Job auto(String projectId, String visibility, String scheduleAt, boolean endScreen) {
        Project p = projects.get(projectId);
        if (!VISIBILITY.contains(visibility)) throw new IllegalArgumentException("Hãy chọn chế độ hiển thị");
        if (p.lastRender == null || !Files.exists(projects.file(projectId, "output", p.lastRender))) {
            throw new IllegalArgumentException("Chưa có video: hãy Xuất video trước");
        }
        if (AgentService.profileInUse(profile(p))) {
            throw new IllegalStateException("Chrome đang mở với profile của app — hãy đóng Chrome rồi bấm lại");
        }
        return jobs.start("youtube-auto", "Tự động đăng YouTube: " + VISIBILITY_LABEL.get(visibility), projectId, null,
                ctx -> publishSteps(projectId, visibility, scheduleAt, endScreen, ctx, null));
    }

    /**
     * The steps of {@link #auto}, run inside an existing job (also used by the posts list).
     * @param onStep called with each step's label, may be null
     */
    public void publishSteps(String projectId, String visibility, String scheduleAt, boolean endScreen, JobContext ctx,
                             java.util.function.Consumer<String> onStep) throws Exception {
        Project p = projects.get(projectId);
        if (blank(p.youtubeTitle) || blank(p.youtubeDescription)) {
            JobSteps.run(jobs, ctx, "Viết tiêu đề & mô tả YouTube", () -> meta(projectId), onStep);
        } else {
            ctx.log("  ✔ Tiêu đề & mô tả: đã có");
        }
        p = projects.get(projectId);
        boolean hasThumb = p.youtubeThumbnail != null && Files.exists(projects.file(projectId, "output", p.youtubeThumbnail));
        if (p.short_()) {
            ctx.log("  ✔ Short: không cần ảnh thu nhỏ, YouTube lấy một khung hình của video");
        } else if (!hasThumb) {
            try {
                JobSteps.run(jobs, ctx, "Vẽ ảnh thu nhỏ", () -> thumbnail(projectId), onStep);
            } catch (Exception e) {
                if (ctx.cancelled()) throw e;
                ctx.log("    ⚠ " + e.getMessage() + " — vẫn đăng, YouTube tự chọn ảnh thu nhỏ");
            }
        } else {
            ctx.log("  ✔ Ảnh thu nhỏ: đã có");
        }
        JobSteps.run(jobs, ctx, "Tải lên YouTube Studio (" + VISIBILITY_LABEL.get(visibility) + ")",
                () -> post(projectId, visibility, scheduleAt, endScreen), onStep);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    static String postPrompt(String video, String thumb, String srt, String title, String description, String tags,
                             String visibility, String when, boolean endScreen) {
        return postPrompt(video, thumb, srt, title, description, tags, visibility, when, endScreen, false);
    }

    /** @param english the video speaks English (video language and subtitles English instead of Vietnamese) */
    static String postPrompt(String video, String thumb, String srt, String title, String description, String tags,
                             String visibility, String when, boolean endScreen, boolean english) {
        String lang = english ? "English" : "Vietnamese";
        String langVi = english ? "Tiếng Anh" : "Tiếng Việt";
        String[] dt = when == null ? null : when.split(" ");
        String visibilityStep = switch (visibility) {
            case "SCHEDULE" -> """
                    Choose "Schedule" / "Lên lịch" (it may be under "Save or publish" / "Lưu hoặc xuất bản" → expand
                    "Schedule"). Set the date to %s (yyyy-MM-dd; type it in the format the date field shows, e.g.
                    %s) and the time to %s, time zone Vietnam / GMT+7 (change it only if it shows another zone).
                    Check the fields show exactly that date and time before going on. The final button is
                    "Schedule" / "Lên lịch".""".formatted(dt[0], viDate(dt[0]), dt[1]);
            case "PUBLIC" -> "Choose \"Public\" / \"Công khai\". The final button is \"Publish\" / \"Xuất bản\".";
            case "UNLISTED" -> "Choose \"Unlisted\" / \"Không công khai\". The final button is \"Save\" / \"Lưu\".";
            default -> "Choose \"Private\" / \"Riêng tư\". The final button is \"Save\" / \"Lưu\".";
        };
        return """
                Upload a video to YouTube with YouTube Studio using the Playwright browser tools, and fill every field as
                below. The page may be in Vietnamese or English.

                VIDEO FILE: %s
                THUMBNAIL FILE: %s
                SUBTITLE FILE (.srt, %s, with timing): %s
                TITLE (type exactly, max 100 characters):
                <<<
                %s
                >>>
                DESCRIPTION (type exactly, keep every line break and empty line):
                <<<
                %s
                >>>
                TAGS (comma separated): %s

                STEPS
                1. browser_navigate to https://studio.youtube.com and take a snapshot.
                   - A Google sign-in page (accounts.google.com) or "Sign in" / "Đăng nhập" instead of the Studio
                     dashboard: write NEED_LOGIN and stop.
                   - Captcha, "verify it's you" / "Xác minh danh tính", or any security check: do NOT try to solve it;
                     write BLOCKED (say what you saw) and stop.
                   - A "choose a channel" page: pick the channel that the account uses for Studio (the only one, or the
                     first one) and go on.
                2. Click "Create" / "Tạo" (top right) → "Upload videos" / "Tải video lên". In the upload dialog click
                   "Select files" / "Chọn tệp" and call browser_file_upload with the VIDEO FILE. The details form opens
                   while the video uploads; the upload keeps going in the background.
                3. DETAILS ("Details" / "Chi tiết"):
                   - Title box: select all (ControlOrMeta+A), delete, type the TITLE.
                   - Description box: click it, select all and delete, then type the DESCRIPTION line by line, pressing
                     Enter between lines (two Enters for an empty line). Afterwards check with a snapshot that it starts
                     and ends like the text above and the chapter lines ("0:00 …") are on separate lines.
                   - Thumbnail: %s
                   - Playlists: leave as is.
                   - Audience / "Đối tượng": choose "No, it's not made for kids" / "Không, nội dung này không dành cho trẻ em".
                     Age restriction: leave the default (no restriction).
                   - Click "Show more" / "Hiện thêm", then:
                     · Paid promotion / "Nội dung được trả tiền để quảng cáo": "No" / "Không" (or leave the box unchecked).
                     · Altered or synthetic content / "Sử dụng AI": choose "No" / "Không" (the video is a cartoon
                       animation: no real people, no real footage, nothing that looks real).
                     · Tags / "Thẻ": type the TAGS, then press Enter.
                     · Language and captions certification: video language "%s" / "%s" (leave the
                       certification empty).
                     · Category / "Danh mục": "Education" / "Giáo dục".
                     · Leave everything else as it is (comments allowed, no license changes).
                   Click "Next" / "Tiếp".
                4. VIDEO ELEMENTS ("Video elements" / "Các thành phần của video"):
                   - Subtitles: %s
                   - End screen: %s
                   - Cards: skip.
                   Click "Next" / "Tiếp".
                5. CHECKS ("Checks" / "Kiểm tra"): wait up to 3 minutes for the checks. If a copyright claim or a policy
                   problem is shown, do NOT go on: write FAILED with what it says and stop (the video stays a private
                   draft). Otherwise click "Next" / "Tiếp".
                6. VISIBILITY ("Visibility" / "Chế độ hiển thị"): %s
                7. Before the final button, wait until the upload itself has finished: the bottom of the dialog stops
                   showing "Uploading …%%" / "Đang tải lên …%%" (it may still say "processing" / "đang xử lý" or "Checks
                   complete": that is fine). Check every ~20 s, up to 20 minutes. Then copy the video link shown in the
                   dialog ("Video link" / "Đường liên kết của video", https://youtu.be/…). Click the final button ONCE.
                   A "Video published / saved / scheduled" dialog appears: note the link from it if you have none yet,
                   then close it.
                   Take a final screenshot (browser_take_screenshot, filename "youtube-studio-done.png").
                8. Write ./%s (overwrite) as exactly one JSON object:
                   {"status": "UPLOADED" | "NEED_LOGIN" | "BLOCKED" | "FAILED", "url": "https://youtu.be/...",
                    "message": "<one short sentence in Vietnamese: what was set, and anything that could not be set
                    (thumbnail, subtitles, end screen)>"}
                   UPLOADED only when the final button was clicked and YouTube confirmed it.
                Never upload the video more than once and never click the final button twice. Do not delete videos,
                do not change channel settings, do not log out. Keep your final message short.
                """.formatted(video, thumb == null ? "(none)" : thumb, lang, srt == null ? "(none)" : srt, title, description, tags,
                thumb == null ? "no thumbnail file: leave YouTube's automatic one."
                        : "click \"Upload file\" / \"Tải tệp lên\" (under Thumbnail / \"Hình thu nhỏ\") and upload the THUMBNAIL"
                        + " FILE with browser_file_upload. If the button is disabled because the channel is not verified"
                        + " (phone verification), skip it and say so in the result message.",
                lang, langVi,
                srt == null ? "no subtitle file: leave them as they are."
                        : "click \"Add\" / \"Thêm\" (or \"Edit\" / \"Chỉnh sửa\" next to automatic captions, then the upload"
                        + " option). If asked for the video language first, pick " + lang + " / " + langVi + ". Choose \"Upload file\""
                        + " / \"Tải tệp lên\" → \"With timing\" / \"Có thời gian\" → Continue, upload the SUBTITLE FILE with"
                        + " browser_file_upload, check the preview shows " + lang + " lines, then click \"Done\" / \"Xong\". If"
                        + " anything fails, close that dialog without saving and go on (say so in the result message).",
                endScreen ? "click \"Add\" / \"Thêm\", choose the template with 1 video + 1 subscribe element; set the video"
                        + " element to \"Best for viewer\" / \"Phù hợp nhất với người xem\"; if the editor lets you, move the"
                        + " elements to the upper half of the frame (the video has subtitles at the bottom); click \"Save\" /"
                        + " \"Lưu\". If the editor fails, close it without saving and go on (say so in the result message)."
                        : "skip.",
                visibilityStep, RESULT);
    }

    /** 2026-12-08 → 08/12/2026 (how Vietnamese date fields usually show a date). */
    static String viDate(String iso) {
        String[] d = iso.split("-");
        return d.length == 3 ? d[2] + "/" + d[1] + "/" + d[0] : iso;
    }

    private static List<String> texts(JsonNode arr) {
        List<String> out = new ArrayList<>();
        for (JsonNode n : arr) {
            String t = n.asText("").replace('\n', ' ').trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    private static String cut(String s, int max) {
        return s.length() > max ? s.substring(0, max).trim() : s;
    }
}
