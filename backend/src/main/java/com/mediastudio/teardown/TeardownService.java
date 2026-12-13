package com.mediastudio.teardown;

import com.fasterxml.jackson.databind.JsonNode;
import com.mediastudio.agent.AgentService;
import com.mediastudio.agent.ClaudeCli;
import com.mediastudio.job.Job;
import com.mediastudio.job.JobContext;
import com.mediastudio.job.JobService;
import com.mediastudio.project.Project;
import com.mediastudio.project.ProjectService;
import com.mediastudio.project.Scene;
import com.mediastudio.render.FfmpegService;
import com.mediastudio.render.SfxCue;
import com.mediastudio.render.SfxLibrary;
import com.mediastudio.settings.SettingsService;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.stream.Stream;

/**
 * Structure videos ("how it works inside") from the template library: the script writer picks, for every scene, a 3D
 * shot of the object, the original patent drawing or a Flow picture; the 3D shots are rendered once with Blender and
 * kept for every later video of the same object.
 */
@Service
public class TeardownService {
    static final int FPS = 30;
    /** Seconds of each patent zoom clip; a longer scene holds the last frame. */
    static final double PATENT_SECONDS = 10;
    /** First zoom of a patent clip: slightly in, so the dark edges of the old scan never show. */
    static final double PATENT_START_ZOOM = 1.12;
    /** Raise when the patent clips change look, so cached ones are made again. */
    static final int PATENT_VERSION = 2;
    /** A figure sits on the 3D scenes' navy, so the captions under it stay readable; a whole page on paper colour. */
    static final String FIGURE_CANVAS = "0x353f53", PAGE_CANVAS = "0xfbf8f0";
    /** Where the focus point sits on screen, from the top: the bottom third is kept for captions. */
    static final double PATENT_FOCUS_Y = 0.36;

    private final TeardownLibrary library;
    private final ProjectService projects;
    private final JobService jobs;
    private final ClaudeCli claude;
    private final FfmpegService ffmpeg;
    private final SettingsService settings;

    public TeardownService(TeardownLibrary library, ProjectService projects, JobService jobs, ClaudeCli claude,
                           FfmpegService ffmpeg, SettingsService settings) {
        this.library = library;
        this.projects = projects;
        this.jobs = jobs;
        this.claude = claude;
        this.ffmpeg = ffmpeg;
        this.settings = settings;
    }

    /** Scenes a structure video gets when the caller does not say: a Short is shorter than a TikTok video. */
    public static int defaultScenes(Project p) {
        return p.short_() ? 8 : 10;
    }

    // ------------------------------------------------------------------------------------------- script

    public Job storyboard(String projectId, String templateId, Integer scenes) {
        TeardownTemplate t = library.get(templateId);
        Project p0 = projects.get(projectId);
        if (p0.slides) throw new IllegalArgumentException("Video phân tích cấu trúc cần dự án video, không phải list ảnh");
        int count = scenes == null || scenes < 4 ? defaultScenes(p0) : Math.min(scenes, 16);
        return jobs.start("teardown", "Kịch bản phân tích: " + t.name(p0.english()), projectId, null, ctx -> {
            Project p = projects.get(projectId);
            Path dir = projects.dir(projectId);
            Path out = dir.resolve("storyboard.json");
            Files.deleteIfExists(out);
            ctx.log("  Mẫu: " + t.name(p.english()) + " · " + t.shots.size() + " cảnh 3D"
                    + (t.patent == null ? "" : " · bằng sáng chế " + t.patent.number));
            claude.runWriting(TeardownPrompts.storyboard(t, p, count), TeardownPrompts.system(p), dir,
                    List.of("Write", "Read", "WebSearch"), false, ctx);
            if (!Files.exists(out)) throw new IOException("AI không tạo storyboard.json");
            JsonNode root = projects.mapper().readTree(out.toFile());
            List<String> warnings = new ArrayList<>();
            List<Scene> made = scenes(root, t, warnings);
            warnings.forEach(w -> ctx.log("  ⚠ " + w));
            projects.mutate(projectId, pr -> {
                pr.teardown = t.id;
                pr.topic = t.name(pr.english());
                pr.scenes.clear();
                pr.scenes.addAll(made);
                // Small words low on the picture: the 3D shots keep the bottom third free for them.
                pr.textStyle = "bold";
                pr.styleBible = TeardownPrompts.FLOW_STYLE;
                pr.styleRefMediaId = null;
                pr.styleRefSceneId = null;
            });
            long flow = made.stream().filter(s -> TeardownTemplate.FLOW.equals(s.teardownShot)).count();
            ctx.log("✔ " + made.size() + " cảnh: " + (made.size() - flow) + " cảnh 3D / bản vẽ, " + flow + " cảnh vẽ bằng Flow");
            ctx.log("  Tiếp theo: tạo giọng đọc, bấm \"Dựng cảnh 3D\", rồi \"Vẽ bằng Flow\" cho các cảnh còn thiếu hình");
        });
    }

    /**
     * Reads the writer's storyboard: every scene keeps its source in {@link Scene#teardownShot}. An unknown source
     * becomes a Flow scene when it has a picture description; 3D scenes get no picture description, so the Flow
     * step leaves them alone.
     */
    static List<Scene> scenes(JsonNode root, TeardownTemplate t, List<String> warnings) throws IOException {
        JsonNode arr = root.isArray() ? root : root.path("scenes");
        if (!arr.isArray() || arr.isEmpty()) throw new IOException("storyboard.json không hợp lệ");
        List<String> sources = t.sources();
        List<Scene> out = new ArrayList<>();
        int flow = 0;
        for (JsonNode n : arr) {
            Scene s = new Scene();
            s.narration = n.path("narration").asText("").strip();
            s.emphasis = AgentService.emphasis(n.path("emphasis"));
            String shot = n.path("shot").asText("").strip().toLowerCase(Locale.ROOT);
            String prompt = n.path("imagePrompt").asText("").strip();
            if (!sources.contains(shot)) {
                warnings.add("Cảnh " + (out.size() + 1) + ": nguồn hình \"" + shot + "\" không có trong mẫu"
                        + (prompt.isEmpty() ? ", để trống" : ", chuyển sang vẽ bằng Flow"));
                shot = prompt.isEmpty() ? null : TeardownTemplate.FLOW;
            }
            if (TeardownTemplate.FLOW.equals(shot)) {
                if (++flow > TeardownPrompts.MAX_FLOW) {
                    warnings.add("Cảnh " + (out.size() + 1) + ": quá " + TeardownPrompts.MAX_FLOW + " cảnh Flow (tốn credit)");
                }
                s.imagePrompt = prompt;
            } else {
                s.imagePrompt = "";
            }
            s.teardownShot = shot;
            List<SfxCue> sfx = new ArrayList<>();
            n.path("sfx").forEach(k -> sfx.add(SfxCue.of(k)));
            s.sfx = SfxLibrary.cleanCues(sfx);
            s.sfxLevel = s.sfx.isEmpty() ? null : SfxLibrary.cleanLevel(n.path("sfxLevel").asText(""));
            out.add(s);
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------- media

    /** Puts every 3D / patent scene's clip on its scene, rendering the shots not rendered yet. */
    public Job media(String projectId) {
        Project p0 = projects.get(projectId);
        if (p0.teardown == null) throw new IllegalArgumentException("Dự án chưa chọn mẫu vật thể — hãy tạo kịch bản phân tích trước");
        TeardownTemplate t = library.get(p0.teardown);
        long n = p0.scenes.stream().filter(TeardownService::madeHere).count();
        if (n == 0) throw new IllegalArgumentException("Không có cảnh 3D / bản vẽ nào");
        return jobs.start("teardown", "Dựng cảnh 3D: " + t.name(p0.english()), projectId, null, ctx -> {
            Path cache = cacheDir(t);
            Map<String, Path> clips = new HashMap<>();
            Project p = projects.get(projectId);
            for (Scene s : p.scenes) {
                if (ctx.cancelled()) return;
                if (!madeHere(s) || clips.containsKey(s.teardownShot)) continue;
                clips.put(s.teardownShot, clip(t, s.teardownShot, cache, ctx));
            }
            Map<String, String> files = new HashMap<>();
            for (Scene s : p.scenes) {
                if (!madeHere(s)) continue;
                String name = "scene-" + s.id + "-teardown-" + s.teardownShot + ".mp4";
                Files.copy(clips.get(s.teardownShot), projects.file(projectId, "assets", name), StandardCopyOption.REPLACE_EXISTING);
                files.put(s.id, name);
            }
            projects.mutate(projectId, pr -> {
                for (Scene s : pr.scenes) {
                    String f = files.get(s.id);
                    if (f == null) continue;
                    s.mediaFile = f;
                    s.mediaSource = "teardown";
                }
            });
            ctx.log("✔ Đã gắn hình cho " + files.size() + " cảnh");
        });
    }

    /** A scene whose picture this service makes (3D shot or patent), not a Flow one. */
    static boolean madeHere(Scene s) {
        return s.teardownShot != null && !TeardownTemplate.FLOW.equals(s.teardownShot);
    }

    /** Rendered clips of one version of a template: a changed model or template renders again. */
    Path cacheDir(TeardownTemplate t) throws IOException {
        byte[] tpl = library.file(t.id, "template.json");
        byte[] model = library.file(t.id, "model.py");
        Path d = settings.get().workspace().resolve("teardown").resolve(t.id).resolve(sha(tpl, model));
        Files.createDirectories(d);
        return d;
    }

    /** The clip of one source, made when missing. */
    Path clip(TeardownTemplate t, String source, Path cache, JobContext ctx) throws Exception {
        boolean patent = TeardownTemplate.PATENT_PAGE.equals(source) || TeardownTemplate.PATENT_FIGURE.equals(source);
        // patent clips are made by ffmpeg, not by the model: their look has its own version
        Path out = cache.resolve(source + (patent ? "-v" + PATENT_VERSION : "") + ".mp4");
        if (Files.exists(out) && Files.size(out) > 0) {
            ctx.log("  " + source + ": dùng lại cảnh đã quay");
            return out;
        }
        Path tmp = cache.resolve(source + ".part.mp4");
        if (patent) {
            ctx.log("  " + source + ": làm cảnh zoom bản vẽ sáng chế " + t.patent.number);
            Path page = cache.resolve(t.patent.file);
            if (!Files.exists(page)) Files.write(page, library.file(t.id, t.patent.file));
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(Files.readAllBytes(page)));
            if (img == null) throw new IOException("Không đọc được ảnh bản vẽ " + t.patent.file);
            List<String> args = new ArrayList<>(List.of("-y", "-f", "lavfi", "-i", "color=c=" + (TeardownTemplate.PATENT_FIGURE.equals(source) ? FIGURE_CANVAS : PAGE_CANVAS)
                            + ":s=1080x1920:r=" + FPS,
                    "-i", page.toString(), "-filter_complex",
                    patentFilter(TeardownTemplate.PATENT_FIGURE.equals(source) ? t.patent.figure : null,
                            TeardownTemplate.PATENT_FIGURE.equals(source) ? t.patent.figure : t.patent.page,
                            img.getWidth(), img.getHeight()),
                    "-frames:v", String.valueOf((int) (PATENT_SECONDS * FPS)),
                    "-c:v", "libx264", "-pix_fmt", "yuv420p", "-crf", "18", tmp.toString()));
            ffmpeg.run(args, cache, ctx);
        } else {
            TeardownTemplate.Shot shot = t.shot(source);
            if (shot == null) throw new IOException("Mẫu " + t.id + " không có cảnh " + source);
            if (shot.from != null) {
                Path base = clip(t, shot.from, cache, ctx);
                ctx.log("  " + source + ": " + (shot.reverse ? "phát ngược " : "dùng ") + shot.from);
                ffmpeg.run(List.of("-y", "-i", base.toString(), "-vf", shot.reverse ? "reverse" : "null", "-an",
                        "-c:v", "libx264", "-pix_fmt", "yuv420p", "-crf", "18", tmp.toString()), cache, ctx);
            } else {
                Path frames = cache.resolve("frames-" + source);
                deleteTree(frames);
                Files.createDirectories(frames);
                render(t, source, cache, frames, ctx);
                ffmpeg.run(List.of("-y", "-framerate", String.valueOf(FPS), "-i",
                        frames.resolve(source).resolve("f%04d.png").toString(),
                        "-c:v", "libx264", "-pix_fmt", "yuv420p", "-crf", "18", tmp.toString()), cache, ctx);
                deleteTree(frames);
            }
        }
        Files.move(tmp, out, StandardCopyOption.REPLACE_EXISTING);
        return out;
    }

    /**
     * Filter graph of a patent zoom: the page (or one figure cut out of it, turned upright) on a paper-coloured 9:16
     * canvas, slowly zooming to the focus point.
     */
    static String patentFilter(TeardownTemplate.Figure fig, TeardownTemplate.Focus focus, int pageW, int pageH) {
        String in = "[1]";
        double w = pageW, h = pageH;
        StringBuilder f = new StringBuilder();
        if (fig != null && fig.crop != null) {
            f.append("[1]crop=").append(fig.crop[2]).append(':').append(fig.crop[3]).append(':')
                    .append(fig.crop[0]).append(':').append(fig.crop[1]);
            w = fig.crop[2];
            h = fig.crop[3];
            if (fig.rotate) {
                f.append(",transpose=1");
                double x = w; w = h; h = x;
            }
            f.append(",scale=1080:-2[p];");
        } else {
            f.append(in).append("scale=1080:-2[p];");
        }
        double ph = 1080 * h / w;
        double oy = (1920 - ph) / 2;
        // zoompan works on a canvas twice the output size, so the zoom stays sharp.
        double cx = 2 * focus.fx * 1080, cy = 2 * (oy + focus.fy * ph);
        int frames = (int) (PATENT_SECONDS * FPS);
        f.append("[0][p]overlay=0:(H-h)/2,scale=2160:3840,")
                .append(String.format(Locale.ROOT,
                        "zoompan=z='%.2f+%.3f*on/%d':x='max(0,min(iw-iw/zoom,%.0f-iw/zoom/2))':y='max(0,min(ih-ih/zoom,%.0f-ih/zoom*%.2f))'"
                                + ":d=1:s=1080x1920:fps=%d", PATENT_START_ZOOM,
                        Math.max(0, focus.zoom - PATENT_START_ZOOM), frames, cx, cy, PATENT_FOCUS_Y, FPS));
        return f.toString();
    }

    /** Runs the template's Blender script for one shot: frames land in frames/&lt;shot&gt;/f0001.png… */
    void render(TeardownTemplate t, String shot, Path cache, Path frames, JobContext ctx) throws Exception {
        Path model = cache.resolve("model.py");
        Files.write(model, library.file(t.id, "model.py"));
        String blender = blender();
        TeardownTemplate.Shot sh = t.shot(shot);
        int total = sh == null ? 0 : (int) Math.round(sh.seconds * FPS);
        ctx.log("  " + shot + ": Blender đang quay" + (total > 0 ? " " + total + " khung" : "") + "…");
        Process pr = new ProcessBuilder(blender, "-b", "-P", model.toString(), "--", shot, frames.toString())
                .directory(cache.toFile()).redirectErrorStream(true).start();
        ctx.attach(pr);
        int saved = 0;
        List<String> errors = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(pr.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.contains("Saved:")) {
                    saved++;
                    if (saved % 30 == 0) ctx.log("    " + shot + ": " + saved + (total > 0 ? "/" + total : "") + " khung");
                } else if (line.contains("Error") || line.contains("Traceback") || !errors.isEmpty() && errors.size() < 15) {
                    errors.add(line);
                }
            }
        }
        int code = pr.waitFor();
        errors.forEach(e -> ctx.log("    " + e));
        if (code != 0 || saved == 0) throw new IOException("Blender không quay được cảnh " + shot + " (mã " + code + ")");
    }

    /** Blender's command: Homebrew's, the app bundle's or the one on PATH. */
    static String blender() throws IOException {
        for (String c : List.of("/opt/homebrew/bin/blender", "/usr/local/bin/blender",
                "/Applications/Blender.app/Contents/MacOS/Blender")) {
            if (Files.isExecutable(Path.of(c))) return c;
        }
        String path = System.getenv("PATH");
        if (path != null) {
            for (String d : path.split(java.io.File.pathSeparator)) {
                if (Files.isExecutable(Path.of(d, "blender"))) return Path.of(d, "blender").toString();
            }
        }
        throw new IOException("Chưa cài Blender (miễn phí) — cài bằng lệnh: brew install --cask blender");
    }

    private static void deleteTree(Path d) throws IOException {
        if (!Files.exists(d)) return;
        try (Stream<Path> s = Files.walk(d)) {
            for (Path x : s.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(x);
        }
    }

    private static String sha(byte[]... parts) {
        try {
            var md = java.security.MessageDigest.getInstance("SHA-1");
            for (byte[] b : parts) md.update(b);
            byte[] d = md.digest();
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 6; i++) sb.append(String.format("%02x", d[i]));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
