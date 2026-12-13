package com.mediastudio.render;

import com.fasterxml.jackson.databind.JsonNode;
import com.mediastudio.agent.ClaudeCli;
import com.mediastudio.job.Job;
import com.mediastudio.job.JobContext;
import com.mediastudio.job.JobService;
import com.mediastudio.project.Project;
import com.mediastudio.project.ProjectService;
import com.mediastudio.project.Scene;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Builds one segment per scene (visual + voice) and concatenates them into the final MP4 + SRT. */
@Service
public class RenderService {
    private static final Set<String> VIDEO_EXT = Set.of(".mp4", ".mov", ".webm", ".mkv", ".m4v");
    private static final int FPS = 30;

    private final ProjectService projects;
    private final FfmpegService ffmpeg;
    private final JobService jobs;
    private final ClaudeCli claude;

    private final SfxLibrary sfxLibrary;

    private final SubjectFinder subjects;

    public RenderService(ProjectService projects, FfmpegService ffmpeg, JobService jobs, ClaudeCli claude, SfxLibrary sfxLibrary,
                         SubjectFinder subjects) {
        this.subjects = subjects;
        this.projects = projects;
        this.ffmpeg = ffmpeg;
        this.jobs = jobs;
        this.claude = claude;
        this.sfxLibrary = sfxLibrary;
    }

    public Job render(String projectId) {
        return jobs.start("render", "Render video", projectId, null, ctx -> doRender(projectId, ctx));
    }

    /**
     * "List ảnh" mode: one still per scene (video clips give their first frame), sized like the video, with the
     * scene text in its own band under the picture when withText (see SlideCard). Saved as JPG for swiping through (e.g. a TikTok photo post).
     */
    public Job slides(String projectId, boolean withText) {
        return slides(projectId, withText, null, null);
    }

    /** @param coverTitle / coverTeaser null = keep the saved text, blank = let Claude write it again */
    public Job slides(String projectId, boolean withText, String coverTitle, String coverTeaser) {
        return slides(projectId, withText, coverTitle, coverTeaser, null);
    }

    /** @param ratio "video" (same size as the video), "3:4" or "1:1"; null = the project's last choice. */
    public Job slides(String projectId, boolean withText, String coverTitle, String coverTeaser, String ratio) {
        if (ratio != null && java.util.Set.of("video", "3:4", "1:1").contains(ratio)) projects.mutate(projectId, pr -> pr.slideRatio = ratio);
        saveCoverText(projectId, coverTitle, coverTeaser);
        return jobs.start("slides", "Xuất ảnh lướt", projectId, null, ctx -> doSlides(projectId, withText, ctx));
    }

    /** Cover layout for the next cover render: null = keep, "" = auto, else one of {@link CoverStyles#IDS}. */
    public void saveCoverStyle(String projectId, String style) {
        if (style == null) return;
        String s = style.trim().toLowerCase(java.util.Locale.ROOT);
        projects.mutate(projectId, pr -> pr.coverStyle = CoverStyles.IDS.contains(s) ? s : "");
    }

    private void saveCoverText(String projectId, String coverTitle, String coverTeaser) {
        if (coverTitle == null && coverTeaser == null) return;
        projects.mutate(projectId, pr -> {
            if (coverTitle != null) pr.coverTitle = coverTitle.trim();
            if (coverTeaser != null) pr.coverTeaser = coverTeaser.trim();
            if (coverTitle != null && coverTitle.isBlank()) pr.coverScene = null;
        });
    }

    private static final java.util.regex.Pattern SLIDE_NAME = java.util.regex.Pattern.compile("slides-(\\d{8}-\\d{6})-\\d+\\.jpg");

    /**
     * Makes only the cover slide again (text null = keep, blank = Claude rewrites it) and puts it first in the
     * exported set, replacing the old cover; the scene photos are left as they are.
     */
    public Job cover(String projectId, String coverTitle, String coverTeaser) {
        Project p0 = projects.get(projectId);
        if (p0.slideFiles == null || p0.slideFiles.isEmpty()) throw new IllegalArgumentException("Hãy xuất danh sách ảnh trước");
        saveCoverText(projectId, coverTitle, coverTeaser);
        return jobs.start("slides", "Tạo lại ảnh bìa", projectId, null, ctx -> {
            Project p = projects.get(projectId);
            java.util.regex.Matcher m = SLIDE_NAME.matcher(p.slideFiles.get(0));
            String stamp = m.matches() ? m.group(1) : LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
            Path assets = projects.folder(projectId, "assets");
            Path out = projects.folder(projectId, "output");
            Path tmp = out.resolve("tmp-cover");
            Files.createDirectories(tmp);
            int[] wh = slideSize(p);
            String name = String.format("slides-%s-00.jpg", stamp);
            if (!renderCover(p, assets, tmp, wh[0], wh[1], out.resolve(name), ctx))
                throw new IllegalStateException("Chưa cảnh nào có hình để làm ảnh bìa");
            List<String> files = new ArrayList<>();
            files.add(name);
            for (String f : p.slideFiles) if (!f.equals(name)) files.add(f);
            String zipName = "slides-" + stamp + ".zip";
            String music = p.slidesMusic != null && Files.exists(out.resolve(p.slidesMusic)) ? p.slidesMusic : null;
            writeZip(out, zipName, files, music);
            projects.mutate(projectId, pr -> {
                pr.slideFiles = files;
                pr.slidesZip = zipName;
            });
            cleanup(tmp);
            ctx.log("✔ Đã tạo lại ảnh bìa: " + files.size() + " ảnh trong bộ");
        });
    }

    private static int[] slideSize(Project p) {
        if ("3:4".equals(p.slideRatio)) return new int[]{1080, 1440};
        if ("1:1".equals(p.slideRatio)) return new int[]{1080, 1080};
        return new int[]{p.width(), p.height()};
    }

    /** Cover slide: story title + a curiosity line over the most fitting picture. False when no scene has a picture. */
    private boolean renderCover(Project p, Path assets, Path tmp, int w, int h, Path dest, JobContext ctx) throws Exception {
        p = ensureCoverText(p, projects.dir(p.id), ctx);
        Path coverMedia = coverMedia(p, assets);
        if (coverMedia == null) return false;
        Path src = tmp.resolve("cover-src.png");
        ffmpeg.run(List.of("-i", coverMedia.toString(), "-frames:v", "1", "-vf", "scale=" + w + ":" + h
                + ":force_original_aspect_ratio=increase,crop=" + w + ":" + h + ",setsar=1", "-update", "1", "-y", src.toString()), tmp, ctx);
        String style = CoverStyles.pick(p.coverStyle, p.id, p.coverTitle, p.coverTeaser);
        BufferedImage cover = CoverStyles.render(style, ImageIO.read(src.toFile()), p.coverTitle, p.coverTeaser,
                "history".equals(p.niche) ? "CHUYỆN LỊCH SỬ" : "explainer".equals(p.niche) ? "BẠN CÓ BIẾT?" : "TRUYỆN CỔ TÍCH", w, h);
        writeJpg(cover, dest);
        ctx.log("▶ Trang bìa (kiểu " + style + "): " + p.coverTitle + " — " + p.coverTeaser);
        return true;
    }

    private static void writeZip(Path out, String zipName, List<String> files, String musicName) throws IOException {
        try (var zos = new java.util.zip.ZipOutputStream(Files.newOutputStream(out.resolve(zipName)))) {
            int k = 0;
            for (String f : files) {
                zos.putNextEntry(new java.util.zip.ZipEntry(String.format("slide-%02d.jpg", ++k)));
                Files.copy(out.resolve(f), zos);
                zos.closeEntry();
            }
            if (musicName != null) {
                zos.putNextEntry(new java.util.zip.ZipEntry("nhac-nen.mp3"));
                Files.copy(out.resolve(musicName), zos);
                zos.closeEntry();
            }
        }
    }

    private void doSlides(String projectId, boolean withText, JobContext ctx) throws Exception {
        Project p = projects.get(projectId);
        if (p.scenes.isEmpty()) throw new IllegalStateException("Dự án chưa có cảnh nào");
        Path assets = projects.folder(projectId, "assets");
        Path out = projects.folder(projectId, "output");
        Path tmp = out.resolve("tmp-slides");
        Files.createDirectories(tmp);
        int w = slideSize(p)[0], h = slideSize(p)[1];
        ctx.log("  khung ảnh: " + w + "x" + h);
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        List<String> files = new ArrayList<>();
        int n = 0;

        // Cover first: story title + a curiosity line over the most fitting picture.
        try {
            String name = String.format("slides-%s-00.jpg", stamp);
            if (renderCover(p, assets, tmp, w, h, out.resolve(name), ctx)) files.add(name);
        } catch (Exception e) {
            ctx.log("⚠ Không tạo được trang bìa (" + e.getMessage() + "), xuất tiếp các ảnh cảnh");
        }
        for (int i = 0; i < p.scenes.size(); i++) {
            if (ctx.cancelled()) return;
            Scene s = p.scenes.get(i);
            Path media = s.mediaFile == null ? null : assets.resolve(s.mediaFile);
            if (media == null || !Files.exists(media)) {
                ctx.log("⚠ Cảnh " + (i + 1) + " chưa có hình, bỏ qua");
                continue;
            }
            n++;
            String text = continued(s.narration, i == p.scenes.size() - 1);
            BufferedImage rgb;
            if (withText && !text.isEmpty()) {
                // Picture kept whole (no padding) above its own text band, so the text never covers it.
                Path src = tmp.resolve(String.format("src-%03d.png", i));
                ffmpeg.run(List.of("-i", media.toString(), "-frames:v", "1", "-vf",
                        "scale=" + w + ":" + h + ":force_original_aspect_ratio=increase,setsar=1", "-update", "1", "-y", src.toString()), tmp, ctx);
                double[] keep = subjects.keepBand(media);
                rgb = SlideCard.render(ImageIO.read(src.toFile()), text, w, h, keep);
            } else {
                Path base = tmp.resolve(String.format("base-%03d.png", i));
                ffmpeg.run(List.of("-i", media.toString(), "-frames:v", "1", "-vf",
                        "scale=" + w + ":" + h + ":force_original_aspect_ratio=decrease,pad=" + w + ":" + h
                                + ":(ow-iw)/2:(oh-ih)/2:color=black,setsar=1", "-update", "1", "-y", base.toString()), tmp, ctx);
                rgb = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
                var g = rgb.createGraphics();
                g.drawImage(ImageIO.read(base.toFile()), 0, 0, null);
                g.dispose();
            }
            String name = String.format("slides-%s-%02d.jpg", stamp, n);
            writeJpg(rgb, out.resolve(name));
            files.add(name);
            ctx.log("▶ Ảnh " + n + "/" + p.scenes.size() + " (cảnh " + (i + 1) + ")");
        }
        if (files.isEmpty()) throw new IllegalStateException("Chưa cảnh nào có hình để xuất");

        // The project's music, already cut at its start point, as its own MP3 next to the pictures.
        String musicName = null;
        Path music = p.musicFile == null ? null : assets.resolve(p.musicFile);
        if (music != null && Files.exists(music)) {
            double start = p.musicStart == null ? 0 : p.musicStart;
            Double len = ffmpeg.probeDuration(music);
            if (len != null && start >= len - 1) {
                ctx.log(String.format(Locale.ROOT, "  ⚠ điểm bắt đầu nhạc (%.1fs) vượt độ dài file (%.1fs), dùng từ đầu", start, len));
                start = 0;
            }
            musicName = "slides-" + stamp + "-nhac.mp3";
            List<String> args = new ArrayList<>();
            if (start > 0.05) args.addAll(List.of("-ss", String.format(Locale.ROOT, "%.3f", start)));
            args.addAll(List.of("-i", music.toString(), "-vn", "-c:a", "libmp3lame", "-b:a", "192k", "-y", out.resolve(musicName).toString()));
            ctx.log(String.format(Locale.ROOT, "▶ Cắt nhạc nền từ giây %.1f → %s", start, musicName));
            ffmpeg.run(args, tmp, ctx);
        }

        String zipName = "slides-" + stamp + ".zip";
        writeZip(out, zipName, files, musicName);
        String musicFinal = musicName;
        projects.mutate(projectId, pr -> {
            pr.slideFiles = files;
            pr.slidesZip = zipName;
            pr.slidesMusic = musicFinal;
        });
        cleanup(tmp);
        ctx.log("✔ Hoàn tất: " + files.size() + " ảnh " + w + "x" + h + (musicName != null ? " + nhạc đã cắt" : "") + " + " + zipName);
    }

    /** Asks Claude for the cover title + teaser (+ which scene to show) when they are not set yet. */
    private Project ensureCoverText(Project p, Path dir, JobContext ctx) throws Exception {
        if (!blank(p.coverTitle) && !blank(p.coverTeaser)) return p;
        StringBuilder script = new StringBuilder();
        for (int i = 0; i < p.scenes.size(); i++) {
            Scene s = p.scenes.get(i);
            if (!blank(s.narration)) script.append(i + 1).append(". ").append(s.narration.trim()).append('\n');
        }
        Path out = dir.resolve("cover.json");
        Files.deleteIfExists(out);
        String keepTitle = blank(p.coverTitle) ? "" : p.coverTitle.trim();
        String prompt = """
                Write the cover page text for a TikTok swipe-through photo post (%s).
                Project name (may lack diacritics): %s
                Topic: %s
                Scenes:
                %s
                %s
                Rules:
                - Same language as the scenes, with correct spelling and diacritics.
                - "title": the title, 2-7 words, as people know it (e.g. "Sự tích trầu cau"). %s
                - "teaser": ONE short line (max ~12 words) that makes viewers curious enough to swipe: hint at a
                  mystery, a dilemma or a surprising twist WITHOUT revealing the ending. No hashtags, no emoji, no quotes.
                - "scene": the number of the scene whose picture would make the most striking cover
                  (usually the main character in a dramatic or beautiful moment; not the ending).
                Use only the text above: do not search, do not run commands.
                Write ./cover.json (overwrite) exactly as: {"title": "...", "teaser": "...", "scene": 1}
                Write only that file.
                """.formatted("history".equals(p.niche) ? "a true history video about a war (only real facts)"
                        : "explainer".equals(p.niche) ? "an explainer answering a curious 'why / how' question (only real facts)"
                        : "a folk tale / story",
                p.name, p.topic == null ? "" : p.topic, script,
                keepTitle.isEmpty() ? "" : "The title is fixed, keep it exactly: " + keepTitle,
                "history".equals(p.niche) ? "For history, the name people know, e.g. 'Trận Bạch Đằng 938'. The teaser must stay historically true."
                        : "explainer".equals(p.niche) ? "For an explainer, the question itself, e.g. 'Sống sót giữa bão tuyết -50°C'. The teaser must stay true." : "");
        ctx.log("▶ Claude viết tên truyện + câu gợi tò mò cho trang bìa…");
        claude.runWriting(prompt, "You write short, catchy social media cover text. Never ask questions.", dir,
                List.of("Write"), false, "claude", null, ctx);
        if (!Files.exists(out)) throw new IOException("AI không tạo cover.json");
        JsonNode j = projects.mapper().readTree(out.toFile());
        String title = keepTitle.isEmpty() ? j.path("title").asText("").trim() : keepTitle;
        if (title.isEmpty()) title = p.name;
        String teaser = blank(p.coverTeaser) ? j.path("teaser").asText("").trim() : p.coverTeaser.trim();
        int scene = j.path("scene").asInt(1);
        String t = title, te = teaser;
        return projects.mutate(p.id, pr -> {
            pr.coverTitle = t;
            pr.coverTeaser = te;
            if (pr.coverScene == null) pr.coverScene = scene;
        });
    }

    /** The picture for the cover: the chosen scene, else the first scene that has one. */
    private static Path coverMedia(Project p, Path assets) {
        List<Integer> order = new ArrayList<>();
        if (p.coverScene != null) order.add(p.coverScene - 1);
        for (int i = 0; i < p.scenes.size(); i++) order.add(i);
        for (int i : order) {
            if (i < 0 || i >= p.scenes.size()) continue;
            Scene s = p.scenes.get(i);
            if (s.mediaFile == null) continue;
            Path m = assets.resolve(s.mediaFile);
            if (Files.exists(m)) return m;
        }
        return null;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    /**
     * On-screen script text: every part except the last ends with "..." so the reader knows more follows.
     * Trailing , ; : . are replaced by the dots; ? and ! are kept in front of them.
     */
    static String continued(String narration, boolean last) {
        String t = narration == null ? "" : narration.trim();
        if (t.isEmpty() || last) return t;
        t = t.replaceAll("[\\s,;:.…]+$", "");
        return t.isEmpty() ? "" : t + "...";
    }

    private static void writeJpg(BufferedImage img, Path dest) throws IOException {
        var writer = ImageIO.getImageWritersByFormatName("jpg").next();
        var param = writer.getDefaultWriteParam();
        param.setCompressionMode(javax.imageio.ImageWriteParam.MODE_EXPLICIT);
        param.setCompressionQuality(0.93f);
        try (var ios = ImageIO.createImageOutputStream(Files.newOutputStream(dest))) {
            writer.setOutput(ios);
            writer.write(null, new javax.imageio.IIOImage(img, null, null), param);
        } finally {
            writer.dispose();
        }
    }

    private void doRender(String projectId, JobContext ctx) throws Exception {
        Project p = projects.get(projectId);
        if (p.scenes.isEmpty()) throw new IllegalStateException("Dự án chưa có cảnh nào");
        Path assets = projects.folder(projectId, "assets");
        Path out = projects.folder(projectId, "output");
        Path tmp = out.resolve("tmp");
        Files.createDirectories(tmp);

        int w = p.width(), h = p.height();
        Path cache = out.resolve("cache");
        Files.createDirectories(cache);
        List<String> concat = new ArrayList<>();
        List<double[]> timeline = new ArrayList<>();
        List<Path> segs = new ArrayList<>();
        List<Double> durs = new ArrayList<>();
        Set<String> used = new java.util.HashSet<>();
        int reused = 0, built = 0;
        double t = 0;
        double sfxVol = p.sfxVolume == null ? Project.DEFAULT_SFX_VOLUME : Math.max(0, Math.min(1, p.sfxVolume));
        Set<String> sfxMissing = new java.util.TreeSet<>();
        int sfxScenes = 0;
        // Seconds of each effect file (a cue with no length plays the file once, at most SfxCue.DEFAULT_MAX).
        Map<String, Double> sfxFileSecs = new java.util.HashMap<>();
        if (sfxVol > 0) sfxLibrary.ensureBuiltins(ffmpeg);
        // Animal, weather and place sounds cued late in a scene run on into the next one (not with crossfades).
        List<SfxCarry> carry = new ArrayList<>();

        // Crossfade: every scene but the last gets a short extra tail that the next scene melts over; the voice
        // track is joined separately, so it keeps its exact timing.
        double xf = 0;
        if (p.crossfade && p.scenes.size() > 1) {
            double minDur = Double.MAX_VALUE;
            for (Scene s : p.scenes) minDur = Math.min(minDur, p.sceneDuration(s, sceneAudio(p, assets, s) != null));
            xf = Math.max(0.1, Math.min(XFADE, minDur / 3));
            ctx.log(String.format(Locale.ROOT, "  Chuyển cảnh mờ dần %.2fs giữa các cảnh", xf));
        }

        for (int i = 0; i < p.scenes.size(); i++) {
            if (ctx.cancelled()) return;
            Scene s = p.scenes.get(i);
            Path audio = sceneAudio(p, assets, s);
            Path media = s.mediaFile == null ? null : assets.resolve(s.mediaFile);
            if (media != null && !Files.exists(media)) media = null;

            double dur = p.sceneDuration(s, audio != null);
            // When the words show / the voice speaks inside the scene: after its lead, until its hold.
            double[] win = Project.wordsWindow(s, dur);
            boolean paused = win[0] > 0.001 || win[1] < dur - 0.001;
            boolean lastScene = i == p.scenes.size() - 1;
            // Video length of the segment: the scene plus the crossfade tail (and 2 spare frames so it is never short).
            double vdur = xf > 0 && !lastScene ? dur + xf + 2.0 / FPS : dur;

            // Incremental render: a scene is only rebuilt when something that shows up in it has changed.
            // Script mode: words only (with "..." to show more follows). Voice mode: the words read aloud, if wanted.
            String text = sceneText(p, i, audio != null);
            // Sound effects of this scene: each plays a few seconds from the word of the narration it is cued on
            // (its share of the words times the voice length), at the project volume times the scene level.
            List<Path> sfx = new ArrayList<>();
            List<SfxPart> sfxParts = new ArrayList<>();
            StringBuilder sfxFp = new StringBuilder();
            List<SfxCue> cues = new ArrayList<>();
            List<SfxCarry> nextCarry = new ArrayList<>();
            for (SfxCarry c : carry) {
                double l = Math.min(c.remaining(), dur);
                boolean more = c.remaining() > dur + 0.3 && !lastScene;
                sfx.add(c.file());
                sfxParts.add(new SfxPart(0, c.volume(), 0, l, c.offset(), false, !more));
                sfxFp.append(c.key()).append(':').append(fp(c.file()))
                        .append(String.format(Locale.ROOT, "@0+%.3f~%.3f%s,", l, c.offset(), more ? ">" : ""));
                if (more) nextCarry.add(new SfxCarry(c.key(), c.file(), c.volume(), c.offset() + l, c.remaining() - l));
            }
            if (sfxVol > 0) {
                for (SfxCue c : SfxLibrary.cleanCues(s.sfx)) {
                    if (sfxLibrary.file(c.key) == null) sfxMissing.add(c.key);
                    else cues.add(c);
                }
            }
            double each = sfxVol * SfxLibrary.gain(s.sfxLevel) * (cues.size() > 1 ? 0.75 : 1.0);
            // The words are read between win[0] (after the lead) and win[1]: a cue on a word lands in there; a cue with
            // no words starts at the very start of the scene, so it is heard during the lead (or fills a wordless scene).
            double spoken = audio != null && s.audioDuration != null ? s.audioDuration : win[1] - win[0];
            for (SfxCue c : cues) {
                Path f = sfxLibrary.file(c.key);
                double at = c.at == null || s.silent() ? 0 : win[0] + SfxCue.start(s.narration, c.at, spoken);
                double start = Math.min(at, Math.max(0, dur - SfxCue.MIN_LENGTH));
                double len = c.length != null ? c.length : Math.min(SfxLibrary.ambient(c.key) ? SfxCue.MAX_LENGTH : SfxCue.DEFAULT_MAX, sfxFileSecs.computeIfAbsent(c.key, k -> {
                    try {
                        Double d = ffmpeg.probeDuration(f);
                        return d == null || d <= 0 ? SfxCue.DEFAULT_MAX : d;
                    } catch (Exception e) {
                        return SfxCue.DEFAULT_MAX;
                    }
                }));
                double full = Math.max(0.5, len);
                len = Math.max(0.5, Math.min(len, dur - start));
                double vol = each;
                boolean runOn = SfxLibrary.ambient(c.key) && xf == 0 && !lastScene && full > len + 0.3;
                sfx.add(f);
                sfxParts.add(new SfxPart(0, vol, start, len, 0, true, !runOn));
                sfxFp.append(c.key).append(':').append(fp(f))
                        .append(String.format(Locale.ROOT, "@%.3f+%.3f%s,", start, len, runOn ? ">" : ""));
                if (runOn) nextCarry.add(new SfxCarry(c.key, f, vol, len, full - len));
            }
            carry = nextCarry;
            if (!sfx.isEmpty()) sfxScenes++;
            String key = sha("seg|" + SEG_VERSION + "|" + ScriptOverlay.VERSION + "|" + SubtitleCard.VERSION + "|" + w + "x" + h
                    + "|kb=" + p.kenBurns + "|script=" + p.scriptMode + "|ts=" + p.textStyle
                    + "|dur=" + String.format(Locale.ROOT, "%.3f", dur) + "|vdur=" + String.format(Locale.ROOT, "%.3f", vdur)
                    + "|media=" + fp(media) + (s.holdsLastFrame() ? "|hold" : "") + "|audio=" + fp(audio) + "|text=" + text
                    + (paused ? String.format(Locale.ROOT, "|win=%.3f,%.3f", win[0], win[1]) : "")
                    + (sfx.isEmpty() ? "" : "|sfx3=" + sfxFp + String.format(Locale.ROOT, "%.3f", each)));
            Path cached = cache.resolve("seg-" + key + ".mp4");
            used.add(cached.getFileName().toString());
            concat.add("file '" + cached.toAbsolutePath().toString().replace('\\', '/').replace("'", "'\\''") + "'");
            segs.add(cached);
            durs.add(dur);
            timeline.add(new double[]{t, t + dur});
            t += dur;
            if (Files.exists(cached) && Files.size(cached) > 0) {
                reused++;
                ctx.log(String.format(Locale.ROOT, "↻ Cảnh %d/%d (%.1fs): không đổi, dùng lại bản đã render", i + 1, p.scenes.size(), dur));
                continue;
            }
            built++;
            String seg = String.format("seg-%03d.mp4", i);
            ctx.log(String.format(Locale.ROOT, "▶ Cảnh %d/%d (%.1fs)%s%s%s", i + 1, p.scenes.size(), dur,
                    media == null ? " — không có hình, dùng nền đen" : "",
                    s.silent() ? " — cảnh không lời (chỉ hình" + (sfx.isEmpty() ? ")" : " + tiếng hiệu ứng)")
                            : p.scriptMode ? (p.bottomSubtitles() ? " — phụ đề dưới đáy" : " — chữ script trên hình")
                            : audio == null ? " — không có giọng"
                            : text.isEmpty() ? "" : p.bottomSubtitles() ? " — giọng đọc + phụ đề dưới đáy" : " — giọng đọc + chữ trên hình",
                    !paused ? "" : String.format(Locale.ROOT, " — lời từ %.1fs đến %.1fs", win[0], win[1])));

            // Bottom subtitles: one PNG per phrase, each shown during its share of the scene.
            List<Path> subs = new ArrayList<>();
            List<double[]> subTimes = List.of();
            if (!text.isEmpty() && p.bottomSubtitles()) {
                try {
                    List<String> phrases = SubtitleCard.phrases(text, SubtitleCard.MAX_CHARS);
                    subTimes = new ArrayList<>();
                    for (double[] st : SubtitleCard.timings(phrases, win[1] - win[0])) {
                        subTimes.add(new double[]{st[0] + win[0], st[1] + win[0]});
                    }
                    for (String ph : phrases) {
                        Path png = subtitle(p, ph);
                        used.add(png.getFileName().toString());
                        subs.add(png);
                    }
                } catch (Exception e) {
                    ctx.log("  ⚠ không vẽ được phụ đề: " + e.getMessage());
                    subs.clear();
                }
            }

            // Calm-area text: the scene's words where this picture is calmest (cached, shared with the editor preview).
            Path overlay = null;
            if (!text.isEmpty() && !p.bottomSubtitles()) {
                try {
                    overlay = overlay(p, i, text);
                    if (overlay != null) used.add(overlay.getFileName().toString());
                } catch (Exception e) {
                    ctx.log("  ⚠ không vẽ được chữ script: " + e.getMessage());
                    overlay = null;
                }
            }

            List<String> a = new ArrayList<>();
            boolean isVideo = media != null && VIDEO_EXT.contains(ext(media));
            boolean zoom = media != null && !isVideo && p.kenBurns;
            String scaleFit = "scale=" + w + ":" + h + ":force_original_aspect_ratio=decrease,"
                    + "pad=" + w + ":" + h + ":(ow-iw)/2:(oh-ih)/2:color=black";

            // Every looped input stops a little after the scene: with endless inputs (looped subtitle images plus a
            // looped sound effect) ffmpeg 7's scheduler can stall for good mid-scene, using no CPU.
            List<String> bounded = List.of("-t", String.format(Locale.ROOT, "%.3f", vdur + 0.5));

            String vf;
            if (media == null) {
                a.addAll(bounded);
                a.addAll(List.of("-f", "lavfi", "-i", "color=c=black:s=" + w + "x" + h + ":r=" + FPS));
                vf = "setsar=1,format=yuv420p";
            } else if (isVideo && s.holdsLastFrame()) {
                // A 3D shot or patent zoom ends on its result (the lock open, the drawing close up): keep that frame
                // when the voice runs longer instead of jumping back to the start.
                a.addAll(List.of("-i", media.toString()));
                vf = scaleFit + ",setsar=1,fps=" + FPS
                        + String.format(Locale.ROOT, ",tpad=stop_mode=clone:stop_duration=%.3f", vdur + 1)
                        + ",format=yuv420p";
            } else if (isVideo) {
                a.addAll(bounded);
                a.addAll(List.of("-stream_loop", "-1", "-i", media.toString()));
                vf = scaleFit + ",setsar=1,fps=" + FPS + ",format=yuv420p";
            } else if (zoom) {
                int frames = (int) Math.ceil(vdur * FPS) + 1;
                a.addAll(List.of("-i", media.toString()));
                vf = "scale=" + (w * 2) + ":" + (h * 2) + ":force_original_aspect_ratio=increase,"
                        + "crop=" + (w * 2) + ":" + (h * 2) + ","
                        + "zoompan=z='min(zoom+0.0006,1.15)':x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)'"
                        + ":d=" + frames + ":s=" + w + "x" + h + ":fps=" + FPS
                        + ",setsar=1,format=yuv420p";
            } else {
                a.addAll(bounded);
                a.addAll(List.of("-loop", "1", "-framerate", String.valueOf(FPS), "-i", media.toString()));
                vf = scaleFit + ",setsar=1,format=yuv420p";
            }

            if (audio != null) a.addAll(List.of("-i", audio.toString()));
            else a.addAll(List.of("-f", "lavfi", "-i", "anullsrc=r=44100:cl=stereo"));

            // Inputs first (ffmpeg reads options in order), then one filter graph for picture and sound.
            int nextInput = 2;
            String vgraph = null;
            if (!subs.isEmpty()) {
                StringBuilder fc = new StringBuilder("[0:v]" + vf + "[b0];");
                for (int k = 0; k < subs.size(); k++) {
                    // One frame each: overlay keeps showing a finished input's last frame and enable= picks the time.
                    // Looped (-loop 1) subtitle images made ffmpeg 9 stall mid-scene now and then.
                    a.addAll(List.of("-i", subs.get(k).toString()));
                    double[] st = subTimes.get(k);
                    fc.append(String.format(Locale.ROOT, "[%d:v]format=rgba[s%d];[b%d][s%d]overlay=0:0:format=auto:enable='between(t,%.3f,%.3f)'[b%d];",
                            nextInput++, k, k, k, st[0], st[1] - 0.001, k + 1));
                }
                fc.append("[b").append(subs.size()).append("]format=yuv420p[v]");
                vgraph = fc.toString();
            } else if (overlay != null) {
                a.addAll(bounded);
                a.addAll(List.of("-loop", "1", "-framerate", String.valueOf(FPS), "-i", overlay.toString()));
                double f = Math.min(0.4, (win[1] - win[0]) / 4);
                vgraph = "[0:v]" + vf + "[bg];[" + (nextInput++) + ":v]format=rgba,fade=t=in:st="
                        + String.format(Locale.ROOT, "%.3f", win[0]) + ":d=" + f + ":alpha=1,fade=t=out:st="
                        + String.format(Locale.ROOT, "%.3f", win[1] - f) + ":d=" + f + ":alpha=1[ov];"
                        + "[bg][ov]overlay=0:0:format=auto,format=yuv420p[v]";
            }
            String agraph = null;
            if (!sfx.isEmpty()) {
                List<SfxPart> parts = new ArrayList<>();
                for (int k = 0; k < sfx.size(); k++) {
                    a.addAll(bounded);
                    // Rain or wind may loop; an animal call plays once (a repeated moo sounds fake), then silence.
                    if (SfxLibrary.loops(SfxLibrary.keyOf(sfx.get(k)))) a.addAll(List.of("-stream_loop", "-1"));
                    a.addAll(List.of("-i", sfx.get(k).toString()));
                    SfxPart sp = sfxParts.get(k);
                    parts.add(new SfxPart(nextInput++, sp.volume(), sp.start(), sp.length(), sp.offset(), sp.fadeIn(), sp.fadeOut()));
                }
                agraph = sfxGraph(parts, audio != null ? win[0] : 0);
            }
            // The voice waits for the scene's lead.
            String voiceAf = (audio != null ? voiceDelay(win[0]) : "") + "apad";
            if (vgraph == null && agraph == null) {
                a.addAll(List.of("-map", "0:v:0", "-map", "1:a:0", "-vf", vf, "-af", voiceAf));
            } else {
                String fc = (vgraph != null ? vgraph : "[0:v]" + vf + "[v]") + (agraph != null ? ";" + agraph : "");
                a.addAll(List.of("-filter_complex", fc, "-map", "[v]", "-map", agraph != null ? "[a]" : "1:a:0"));
                if (agraph == null) a.addAll(List.of("-af", voiceAf));
            }
            a.addAll(List.of(
                    "-t", String.format(Locale.ROOT, "%.3f", vdur),
                    "-c:v", "libx264", "-preset", "veryfast", "-crf", "20", "-r", String.valueOf(FPS),
                    "-c:a", "aac", "-b:a", "192k", "-ar", "44100", "-ac", "2",
                    "-y", seg));
            ffmpeg.run(a, tmp, ctx);
            Files.move(tmp.resolve(seg), cached, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }

        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        String finalName = "video-" + stamp + ".mp4";
        Files.write(tmp.resolve("list.txt"), concat, StandardCharsets.UTF_8);
        ctx.log(String.format("♻ Dùng lại %d/%d cảnh, render mới %d cảnh", reused, concat.size(), built));
        if (sfxScenes > 0) ctx.log(String.format(Locale.ROOT, "  Tiếng hiệu ứng ở %d cảnh (âm lượng %.0f%%, tự nhỏ lại khi có giọng)", sfxScenes, sfxVol * 100));
        if (!sfxMissing.isEmpty()) {
            ctx.log("  ⚠ Thư viện chưa có file cho: " + String.join(", ", sfxMissing)
                    + " — các cảnh đó không có tiếng này. Thêm file trong Cài đặt → Tiếng hiệu ứng rồi xuất lại.");
        }
        ctx.log("▶ Ghép " + concat.size() + " cảnh → " + finalName);
        Path music = p.musicFile == null ? null : assets.resolve(p.musicFile);
        if (music != null && !Files.exists(music)) {
            ctx.log("  ⚠ không thấy file nhạc nền " + p.musicFile + ", bỏ qua");
            music = null;
        }
        if (xf > 0) joinCrossfade(segs, durs, xf, t, tmp, ctx);
        if (music == null) {
            if (xf > 0) {
                ffmpeg.run(List.of("-i", "joined.mp4", "-c", "copy", "-movflags", "+faststart", "-y",
                        out.resolve(finalName).toString()), tmp, ctx);
            } else {
                ffmpeg.run(List.of("-f", "concat", "-safe", "0", "-i", "list.txt",
                        "-c", "copy", "-movflags", "+faststart", "-y", out.resolve(finalName).toString()), tmp, ctx);
            }
        } else {
            if (xf <= 0) {
                ffmpeg.run(List.of("-f", "concat", "-safe", "0", "-i", "list.txt", "-c", "copy", "-y", "joined.mp4"), tmp, ctx);
            }
            // Cut the part before the chosen start first, so looping repeats only the kept part.
            double start = p.musicStart == null ? 0 : p.musicStart;
            if (start > 0.05) {
                Double len = ffmpeg.probeDuration(music);
                if (len != null && start >= len - 1) {
                    ctx.log(String.format(Locale.ROOT, "  ⚠ điểm bắt đầu nhạc (%.1fs) vượt độ dài file (%.1fs), dùng từ đầu", start, len));
                } else {
                    ctx.log(String.format(Locale.ROOT, "▶ Cắt nhạc nền từ giây %.1f", start));
                    ffmpeg.run(List.of("-ss", String.format(Locale.ROOT, "%.3f", start), "-i", music.toString(),
                            "-vn", "-c:a", "aac", "-b:a", "192k", "-y", "music-cut.m4a"), tmp, ctx);
                    music = tmp.resolve("music-cut.m4a");
                }
            }
            double vol = p.musicVolume == null ? 0.25 : Math.max(0, Math.min(1, p.musicVolume));
            double fadeOut = Math.min(2.5, t / 3);
            double fadeIn = Math.min(1.5, t / 4);
            boolean voice = !p.scriptMode && p.scenes.stream().anyMatch(s -> s.audioFile != null);
            String m = String.format(Locale.ROOT,
                    "[1:a]aresample=44100,volume=%.3f,afade=t=in:st=0:d=%.2f,afade=t=out:st=%.2f:d=%.2f[m];",
                    vol, fadeIn, t - fadeOut, fadeOut);
            // With a voice track the music dips while someone is speaking.
            String mix = voice
                    ? "[0:a]aresample=44100,asplit=2[v1][v2];[m][v1]sidechaincompress=threshold=0.02:ratio=6:attack=30:release=600[md];"
                      + "[v2][md]amix=inputs=2:duration=first:normalize=0:dropout_transition=0[a]"
                    : "[0:a]aresample=44100[v];[v][m]amix=inputs=2:duration=first:normalize=0:dropout_transition=0[a]";
            ctx.log(String.format(Locale.ROOT, "▶ Thêm nhạc nền %s (âm lượng %.0f%%%s)", p.musicFile, vol * 100,
                    voice ? ", tự nhỏ lại khi có giọng" : ""));
            ffmpeg.run(List.of("-i", "joined.mp4", "-stream_loop", "-1", "-i", music.toString(),
                    "-filter_complex", m + mix, "-map", "0:v:0", "-map", "[a]",
                    "-c:v", "copy", "-c:a", "aac", "-b:a", "192k", "-t", String.format(Locale.ROOT, "%.3f", t),
                    "-movflags", "+faststart", "-y", out.resolve(finalName).toString()), tmp, ctx);
        }

        Files.writeString(out.resolve("video-" + stamp + ".srt"), srt(p, timeline), StandardCharsets.UTF_8);
        projects.mutate(projectId, pr -> pr.lastRender = finalName);
        cleanup(tmp);
        pruneCache(cache, used);
        ctx.log(String.format(Locale.ROOT, "✔ Hoàn tất: %s (%.1fs) + phụ đề .srt", finalName, t));
        if (t > Project.VIDEO_MAX_SECONDS) {
            ctx.log(String.format(Locale.ROOT, "⚠ Video dài %.0f giây, vượt giới hạn %d phút: sẽ không đăng TikTok được. "
                    + "Hãy bớt cảnh hoặc rút gọn lời rồi xuất lại.", t, Project.VIDEO_MAX_SECONDS / 60));
        } else if ("history".equals(p.niche) && t > Project.VIDEO_TARGET_SECONDS + 10) {
            ctx.log(String.format(Locale.ROOT, "ℹ Video dài %.0f giây, hơn mức nên làm khoảng %d giây (vẫn đăng được). "
                    + "Muốn kể thêm thì chia thành nhiều phần.", t, Project.VIDEO_TARGET_SECONDS));
        }
    }

    private static final int SEG_VERSION = 1;

    /** Longest crossfade between two scenes, in seconds (shorter when a scene is very short). */
    static final double XFADE = 0.5;

    /** How many segments one ffmpeg run melts together (keeps the number of open files low on long videos). */
    private static final int XFADE_BATCH = 24;

    /** One effect input of a scene: its loudness, the second of the scene it starts at, and how long it plays. */
    /**
     * One effect in a scene: from {@code offset} seconds into the file, played {@code length} seconds starting
     * {@code start} seconds into the scene. A sound that runs on into the next scene has no fade out here and no
     * fade in there, so it sounds continuous.
     */
    record SfxPart(int input, double volume, double start, double length, double offset, boolean fadeIn, boolean fadeOut) {
        SfxPart(int input, double volume, double start, double length) {
            this(input, volume, start, length, 0, true, true);
        }
    }

    /** The rest of an animal / weather / place sound, carried into the next scene. */
    private record SfxCarry(String key, Path file, double volume, double offset, double remaining) {}

    /**
     * Audio graph of a scene with sound effects: input 1 is the voice (or silence); each effect input (looped, so a
     * short file can fill a longer cue) is cut to its length, faded in and out, delayed to its start, then dips
     * while the voice speaks and is mixed under it. Output label [a]; the caller cuts it with -t.
     */
    static String sfxGraph(List<SfxPart> parts) {
        return sfxGraph(parts, 0);
    }

    /** Same, with the voice starting {@code voiceStart} seconds into the scene (its lead). */
    static String sfxGraph(List<SfxPart> parts, double voiceStart) {
        String fmt = "aresample=44100,aformat=sample_fmts=fltp:channel_layouts=stereo";
        StringBuilder g = new StringBuilder("[1:a]" + fmt + "," + voiceDelay(voiceStart) + "apad[vo];");
        for (int k = 0; k < parts.size(); k++) {
            SfxPart sp = parts.get(k);
            double len = sp.length(), fin = Math.min(0.15, len / 6), fout = Math.min(0.8, len / 3);
            long ms = Math.round(sp.start() * 1000);
            String trim = sp.offset() > 0 ? String.format(Locale.ROOT, "atrim=%.3f:%.3f", sp.offset(), sp.offset() + len)
                    : String.format(Locale.ROOT, "atrim=0:%.3f", len);
            g.append(String.format(Locale.ROOT, "[%d:a]%s,%s,asetpts=PTS-STARTPTS,volume=%.3f", sp.input(), fmt, trim, sp.volume()));
            if (sp.fadeIn()) g.append(String.format(Locale.ROOT, ",afade=t=in:st=0:d=%.2f", fin));
            if (sp.fadeOut()) g.append(String.format(Locale.ROOT, ",afade=t=out:st=%.3f:d=%.2f", len - fout, fout));
            if (ms > 0) g.append(",adelay=").append(ms).append(":all=1");
            g.append(",apad[x").append(k).append("];");
        }
        if (parts.size() == 1) g.append("[x0]anull[sx];");
        else {
            for (int k = 0; k < parts.size(); k++) g.append("[x").append(k).append(']');
            g.append("amix=inputs=").append(parts.size()).append(":normalize=0:dropout_transition=0[sx];");
        }
        g.append("[vo]asplit=2[v1][v2];[sx][v1]sidechaincompress=threshold=0.1:ratio=2:attack=20:release=400[sd];")
                .append("[v2][sd]amix=inputs=2:duration=first:normalize=0:dropout_transition=0[a]");
        return g.toString();
    }

    /** "adelay=…:all=1," holding the voice back {@code seconds}, or "" when it starts at once. */
    static String voiceDelay(double seconds) {
        long ms = Math.round(seconds * 1000);
        return ms <= 0 ? "" : "adelay=" + ms + ":all=1,";
    }

    /** The scene's voice file, or null in script mode / when it has none or the file is gone. */
    private static Path sceneAudio(Project p, Path assets, Scene s) {
        if (p.scriptMode || s.audioFile == null) return null;
        Path a = assets.resolve(s.audioFile);
        return Files.exists(a) ? a : null;
    }

    /**
     * The words shown on scene i: script mode always (calm text gets "..." when more follows, subtitles do not);
     * voice mode only when "show the words" is on and the scene has a voice.
     */
    static String sceneText(Project p, int i, boolean hasAudio) {
        Scene s = p.scenes.get(i);
        if (p.scriptMode) {
            return p.bottomSubtitles() ? (s.narration == null ? "" : s.narration.trim())
                    : continued(s.narration, i == p.scenes.size() - 1);
        }
        return p.voiceScript && hasAudio && s.narration != null ? s.narration.trim() : "";
    }

    /**
     * Joins the segments with crossfades into tmp/joined.mp4. Scene k starts melting in exactly when its voice
     * starts (the sum of the earlier scenes' lengths), over the previous segment's extra tail. The audio is cut from
     * each segment at the scene's exact length and joined as PCM, so the voice timing never drifts.
     */
    private void joinCrossfade(List<Path> segs, List<Double> durs, double xf, double total, Path tmp, JobContext ctx) throws Exception {
        ctx.log("▶ Ghép " + segs.size() + " cảnh với chuyển cảnh mờ dần");
        // 1. Audio: each scene's first <dur> seconds, joined sample-exact.
        List<String> alist = new ArrayList<>();
        for (int i = 0; i < segs.size(); i++) {
            String wav = String.format("a-%04d.wav", i);
            ffmpeg.runQuiet(List.of("-i", segs.get(i).toString(), "-vn", "-af", "apad", "-t", String.format(Locale.ROOT, "%.6f", durs.get(i)),
                    "-c:a", "pcm_s16le", "-ar", "44100", "-ac", "2", "-y", wav), tmp);
            alist.add("file '" + wav + "'");
        }
        Files.write(tmp.resolve("alist.txt"), alist, StandardCharsets.UTF_8);
        ffmpeg.run(List.of("-f", "concat", "-safe", "0", "-i", "alist.txt", "-c", "copy", "-y", "voice.wav"), tmp, ctx);

        // 2. Video: melt in batches, then melt the batches (same rule one level up).
        List<Path> batches = new ArrayList<>();
        List<Double> batchDurs = new ArrayList<>();
        for (int b = 0; b * XFADE_BATCH < segs.size(); b++) {
            int from = b * XFADE_BATCH, to = Math.min(segs.size(), from + XFADE_BATCH);
            Path outB = tmp.resolve(String.format("vb-%03d.mp4", b));
            xfadeChain(segs.subList(from, to), durs.subList(from, to), xf, outB, tmp, ctx);
            batches.add(outB);
            double sum = 0;
            for (int i = from; i < to; i++) sum += durs.get(i);
            batchDurs.add(sum);
        }
        Path video = tmp.resolve("video-xf.mp4");
        if (batches.size() == 1) {
            Files.move(batches.get(0), video, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } else {
            xfadeChain(batches, batchDurs, xf, video, tmp, ctx);
        }

        // 3. Picture + voice.
        ffmpeg.run(List.of("-i", video.toString(), "-i", "voice.wav", "-map", "0:v:0", "-map", "1:a:0",
                "-c:v", "copy", "-c:a", "aac", "-b:a", "192k", "-ar", "44100", "-ac", "2",
                "-t", String.format(Locale.ROOT, "%.3f", total), "-y", "joined.mp4"), tmp, ctx);
    }

    /**
     * Melts inputs one into the next with ffmpeg's xfade: input k starts at the sum of the earlier inputs' nominal
     * lengths (durs), overlapping xf seconds of the previous input's tail. Video only.
     */
    private void xfadeChain(List<Path> inputs, List<Double> durs, double xf, Path out, Path tmp, JobContext ctx) throws Exception {
        List<String> a = new ArrayList<>();
        StringBuilder fc = new StringBuilder();
        for (int k = 0; k < inputs.size(); k++) {
            a.addAll(List.of("-i", inputs.get(k).toString()));
            fc.append(String.format(Locale.ROOT, "[%d:v]settb=AVTB,fps=%d,format=yuv420p,setsar=1[i%d];", k, FPS, k));
        }
        String prev = "i0";
        double offset = 0;
        for (int k = 1; k < inputs.size(); k++) {
            offset += durs.get(k - 1);
            String o = k == inputs.size() - 1 ? "v" : "x" + k;
            fc.append(String.format(Locale.ROOT, "[%s][i%d]xfade=transition=fade:duration=%.3f:offset=%.3f[%s];",
                    prev, k, xf, offset, o));
            prev = o;
        }
        String graph = inputs.size() == 1 ? fc + "[i0]null[v]" : fc.substring(0, fc.length() - 1);
        a.addAll(List.of("-filter_complex", graph, "-map", "[v]", "-an",
                "-c:v", "libx264", "-preset", "veryfast", "-crf", "18", "-pix_fmt", "yuv420p", "-r", String.valueOf(FPS),
                "-y", out.toString()));
        ffmpeg.run(a, tmp, ctx);
    }

    /** Fingerprint of a file (name, size, modified time) for cache keys; "none" for a missing file. */
    private static String fp(Path f) {
        if (f == null) return "none";
        try {
            return f.getFileName() + ":" + Files.size(f) + ":" + Files.getLastModifiedTime(f).toMillis();
        } catch (IOException e) {
            return "none";
        }
    }

    private static String sha(String s) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 10; i++) sb.append(String.format("%02x", d[i]));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Drops cached segments the render just done no longer uses, and text overlays unused for 3 days. */
    private static void pruneCache(Path cache, Set<String> used) {
        long old = System.currentTimeMillis() - 3L * 86_400_000;
        try (var s = Files.list(cache)) {
            s.filter(f -> {
                String n = f.getFileName().toString();
                if (n.startsWith("seg-")) return !used.contains(n);
                if (n.startsWith("ov-") || n.startsWith("th-")) return f.toFile().lastModified() < old;
                return false;
            }).forEach(f -> f.toFile().delete());
        } catch (IOException ignored) {
        }
    }

    /**
     * The transparent PNG with the scene's script text (script mode), cached by what it depends on.
     * Used by the render and by the editor's preview, so both show exactly the same thing. Null when the
     * scene has no text.
     */
    public Path overlay(Project p, int index) throws Exception {
        Scene s = p.scenes.get(index);
        if (p.bottomSubtitles()) {
            // Editor preview of bottom subtitles: the scene's first phrase.
            List<String> ph = SubtitleCard.phrases(s.narration, SubtitleCard.MAX_CHARS);
            return ph.isEmpty() ? null : subtitle(p, ph.get(0));
        }
        return overlay(p, index, continued(s.narration, index == p.scenes.size() - 1));
    }

    /** One bottom-subtitle phrase as a transparent PNG the size of the video (cached). */
    Path subtitle(Project p, String phrase) throws Exception {
        Path cache = projects.folder(p.id, "output").resolve("cache");
        Files.createDirectories(cache);
        int w = p.width(), h = p.height();
        Path png = cache.resolve("ov-sub-" + sha("sub|" + SubtitleCard.VERSION + "|" + w + "x" + h + "|" + phrase) + ".png");
        if (!Files.exists(png)) SubtitleCard.render(phrase, w, h, png);
        return png;
    }

    /** The narration text drawn where the scene's picture is calmest (cached PNG); null when there is no text. */
    Path overlay(Project p, int index, String text) throws Exception {
        Scene s = p.scenes.get(index);
        if (text == null || text.isEmpty()) return null;
        Path assets = projects.folder(p.id, "assets");
        Path cache = projects.folder(p.id, "output").resolve("cache");
        Files.createDirectories(cache);
        Path media = s.mediaFile == null ? null : assets.resolve(s.mediaFile);
        if (media != null && !Files.exists(media)) media = null;
        int w = p.width(), h = p.height();
        boolean bold = p.boldText();
        String key = sha("ov|" + ScriptOverlay.VERSION + "|" + w + "x" + h + "|" + text + "|" + fp(media)
                + (bold ? "|bold|" + s.emphasis : ""));
        Path png = cache.resolve("ov-" + key + ".png");
        if (Files.exists(png)) return png;
        BufferedImage thumb = null;
        Path small = cache.resolve("th-" + key + ".png");
        if (media != null) {
            int tw = Math.max(32, w / 10), th = Math.max(32, h / 10);
            ffmpeg.runQuiet(List.of("-i", media.toString(), "-frames:v", "1", "-vf",
                    "scale=" + tw + ":" + th + ":force_original_aspect_ratio=decrease,"
                            + "pad=" + tw + ":" + th + ":(ow-iw)/2:(oh-ih)/2:color=black",
                    "-update", "1", "-y", small.toString()), cache);
            thumb = ImageIO.read(small.toFile());
        }
        if (bold) ScriptOverlay.renderBold(text, s.emphasis, w, h, thumb, png);
        else ScriptOverlay.render(text, w, h, thumb, png);
        Files.deleteIfExists(small);
        return png;
    }

    /** Overlay for the editor preview, by scene id; null when there is no text. */
    public Path previewOverlay(String projectId, String sceneId) throws Exception {
        Project p = projects.get(projectId);
        for (int i = 0; i < p.scenes.size(); i++) {
            if (p.scenes.get(i).id.equals(sceneId)) return overlay(p, i);
        }
        throw new IllegalArgumentException("Scene not found: " + sceneId);
    }

    /** Subtitle file: one entry per scene, or one per phrase (same timing as on screen) with bottom subtitles. */
    static String srt(Project p, List<double[]> timeline) {
        List<Scene> scenes = p.scenes;
        StringBuilder sb = new StringBuilder();
        int n = 1;
        for (int i = 0; i < scenes.size(); i++) {
            String text = scenes.get(i).narration == null ? "" : scenes.get(i).narration.trim();
            if (text.isEmpty()) continue;
            // Only while the words are on screen / spoken: after the scene's lead, before its hold.
            double[] win = Project.wordsWindow(scenes.get(i), timeline.get(i)[1] - timeline.get(i)[0]);
            double start = timeline.get(i)[0] + win[0], end = timeline.get(i)[0] + win[1];
            if (p.bottomSubtitles()) {
                List<String> ph = SubtitleCard.phrases(text, SubtitleCard.MAX_CHARS);
                List<double[]> tm = SubtitleCard.timings(ph, end - start);
                for (int k = 0; k < ph.size(); k++) {
                    sb.append(n++).append('\n')
                            .append(ts(start + tm.get(k)[0])).append(" --> ").append(ts(start + tm.get(k)[1])).append('\n')
                            .append(ph.get(k)).append("\n\n");
                }
                continue;
            }
            sb.append(n++).append('\n')
                    .append(ts(start)).append(" --> ").append(ts(end)).append('\n')
                    .append(text).append("\n\n");
        }
        return sb.toString();
    }

    private static String ts(double s) {
        long ms = Math.round(s * 1000);
        return String.format("%02d:%02d:%02d,%03d", ms / 3_600_000, (ms / 60_000) % 60, (ms / 1000) % 60, ms % 1000);
    }

    private static String ext(Path p) {
        String n = p.getFileName().toString().toLowerCase();
        int i = n.lastIndexOf('.');
        return i < 0 ? "" : n.substring(i);
    }

    private static void cleanup(Path dir) {
        try (var s = Files.list(dir)) {
            s.forEach(f -> f.toFile().delete());
            Files.deleteIfExists(dir);
        } catch (IOException ignored) {
        }
    }
}
