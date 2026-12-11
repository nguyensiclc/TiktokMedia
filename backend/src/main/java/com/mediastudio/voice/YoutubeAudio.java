package com.mediastudio.voice;

import com.mediastudio.job.JobContext;
import com.mediastudio.settings.AppSettings;
import com.mediastudio.settings.SettingsService;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Downloads a short piece of a YouTube video's sound (to clone a voice from it) with yt-dlp. yt-dlp lives in its own
 * venv, <workspace>/tools/ytdlp-venv, created on first use from VieNeu's Python (or python3) with pip. Only the
 * wanted section is downloaded, as a WAV file in the inbox, next to the recordings received over Telegram.
 */
@Service
public class YoutubeAudio {
    private static final Set<String> HOSTS = Set.of("youtube.com", "www.youtube.com", "m.youtube.com",
            "music.youtube.com", "youtu.be", "www.youtu.be");
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{6,20}");
    /** How much sound to fetch: enough to find 3-12 s of clear speech in it. */
    static final double WINDOW_SECONDS = 45;
    /** yt-dlp with its default extras: yt-dlp-ejs solves YouTube's JavaScript challenge (without it formats go missing). */
    static final String PACKAGE = "yt-dlp[default]";

    /** The piece that was downloaded. */
    public record Clip(Path file, String title, String channel) { }

    private final SettingsService settings;

    public YoutubeAudio(SettingsService settings) {
        this.settings = settings;
    }

    /** The video id of a YouTube link (watch, youtu.be, shorts, live, embed), or an error naming the problem. */
    static String videoId(String url) {
        if (url == null || url.isBlank()) throw new IllegalArgumentException("Hãy dán link YouTube");
        URI u;
        try {
            u = URI.create(url.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Link không hợp lệ");
        }
        String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
        if (!("https".equalsIgnoreCase(u.getScheme()) || "http".equalsIgnoreCase(u.getScheme())) || !HOSTS.contains(host)) {
            throw new IllegalArgumentException("Chỉ nhận link YouTube (youtube.com hoặc youtu.be)");
        }
        String path = u.getPath() == null ? "" : u.getPath();
        String id = null;
        if (host.endsWith("youtu.be")) {
            id = path.replaceFirst("^/", "").split("/")[0];
        } else if (path.equals("/watch") && u.getQuery() != null) {
            Matcher m = Pattern.compile("(?:^|&)v=([^&]+)").matcher(u.getQuery());
            if (m.find()) id = m.group(1);
        } else {
            Matcher m = Pattern.compile("^/(?:shorts|live|embed)/([^/?]+)").matcher(path);
            if (m.find()) id = m.group(1);
        }
        if (id == null || !ID.matcher(id).matches()) throw new IllegalArgumentException("Không thấy mã video trong link này");
        return id;
    }

    /**
     * Downloads [from, from + WINDOW_SECONDS] of the video's sound into {@code dir} as yt-&lt;id&gt;-&lt;from&gt;.wav.
     */
    public Clip fetch(String url, double from, Path dir, JobContext ctx) throws Exception {
        String id = videoId(url);
        Path bin = ensureInstalled(ctx);
        Files.createDirectories(dir);
        String base = "yt-" + id + "-" + (long) Math.floor(from);
        Path out = dir.resolve(base + ".wav");
        Path meta = dir.resolve(base + ".txt");
        Files.deleteIfExists(out);
        Files.deleteIfExists(meta);
        ctx.log("▶ Tải " + (int) WINDOW_SECONDS + " giây âm thanh từ YouTube (từ giây " + (long) from + ")…");
        List<String> cmd = command(bin, id, from, base, meta);
        int code = run(cmd, dir, ctx);
        if (code != 0 || !Files.exists(out)) {
            // YouTube changes often: a newer yt-dlp usually fixes "Sign in" / "unable to extract" errors.
            ctx.log("  Tải chưa được, cập nhật yt-dlp rồi thử lại…");
            pip(List.of("install", "-q", "-U", PACKAGE), ctx);
            code = run(cmd, dir, ctx);
        }
        if (code != 0 || !Files.exists(out)) {
            throw new IOException("Không tải được âm thanh từ YouTube (yt-dlp thoát với mã " + code
                    + "). Video có thể riêng tư, giới hạn độ tuổi, bị chặn ở Việt Nam, hoặc giây bắt đầu vượt quá độ dài video.");
        }
        String title = "", channel = "";
        if (Files.exists(meta)) {
            String[] f = Files.readString(meta, StandardCharsets.UTF_8).strip().split("\\R", 2);
            channel = f[0].trim();
            title = f.length > 1 ? f[1].trim() : "";
            Files.deleteIfExists(meta);
        }
        ctx.log("  ✓ " + (title.isEmpty() ? id : "\"" + title + "\"") + (channel.isEmpty() ? "" : " · kênh " + channel));
        return new Clip(out, title, channel);
    }

    List<String> command(Path bin, String id, double from, String base, Path meta) {
        AppSettings s = settings.get();
        List<String> cmd = new ArrayList<>(List.of(bin.toString(), "--no-playlist", "--no-progress", "--newline",
                "-f", "bestaudio/best", "-x", "--audio-format", "wav",
                "--download-sections", String.format(Locale.ROOT, "*%.1f-%.1f", from, from + WINDOW_SECONDS),
                "--force-keyframes-at-cuts",
                "-o", base + ".%(ext)s",
                "--print-to-file", "%(channel)s\n%(title)s", meta.getFileName().toString()));  // titles may contain "|"
        String ffmpeg = which(s.ffmpegPath);
        if (ffmpeg != null) cmd.addAll(List.of("--ffmpeg-location", ffmpeg));
        // YouTube now asks for a JavaScript runtime to unlock its formats; Node is already set up for the assistant.
        String node = which(s.nodePath == null || s.nodePath.isBlank() ? "node" : s.nodePath);
        if (node != null) cmd.addAll(List.of("--js-runtimes", "node:" + node));
        cmd.add("https://www.youtube.com/watch?v=" + id);
        return cmd;
    }

    /** yt-dlp from its own venv, installing it the first time. */
    private synchronized Path ensureInstalled(JobContext ctx) throws Exception {
        Path venv = settings.get().workspace().resolve("tools").resolve("ytdlp-venv");
        Path bin = venv.resolve("bin").resolve("yt-dlp");
        if (Files.isExecutable(bin)) {
            if (!hasSolver(venv)) pip(List.of("install", "-q", PACKAGE), ctx);
            return bin;
        }
        String python = settings.get().vieneuPython;
        if (python == null || python.isBlank() || !Files.isExecutable(Path.of(python))) python = which("python3");
        if (python == null) throw new IOException("Không tìm thấy Python để cài yt-dlp (cần python3)");
        ctx.log("▶ Cài yt-dlp lần đầu (công cụ tải từ YouTube, khoảng 1 phút)…");
        Files.createDirectories(venv.getParent());
        int code = run(List.of(python, "-m", "venv", venv.toString()), venv.getParent(), ctx);
        if (code != 0) throw new IOException("Không tạo được venv cho yt-dlp (mã " + code + ")");
        pip(List.of("install", "-q", PACKAGE), ctx);
        if (!Files.isExecutable(bin)) throw new IOException("Cài yt-dlp không thành công");
        return bin;
    }

    private static boolean hasSolver(Path venv) {
        try (var dirs = Files.list(venv.resolve("lib"))) {
            return dirs.anyMatch(d -> Files.isDirectory(d.resolve("site-packages").resolve("yt_dlp_ejs")));
        } catch (IOException e) {
            return false;
        }
    }

    private void pip(List<String> args, JobContext ctx) throws Exception {
        Path venv = settings.get().workspace().resolve("tools").resolve("ytdlp-venv");
        List<String> cmd = new ArrayList<>(List.of(venv.resolve("bin").resolve("python").toString(), "-m", "pip"));
        cmd.addAll(args);
        int code = run(cmd, venv, ctx);
        if (code != 0) throw new IOException("pip thoát với mã " + code);
    }

    /** Runs a command, logging only the lines worth reading (errors, warnings, the final download line). */
    private static int run(List<String> cmd, Path dir, JobContext ctx) throws Exception {
        Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
        ctx.attach(p);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                String t = line.trim();
                if (t.startsWith("ERROR") || t.startsWith("WARNING") || t.startsWith("[download] 100%")
                        || t.startsWith("[ExtractAudio]")) {
                    ctx.log("  " + (t.length() > 300 ? t.substring(0, 300) + "…" : t));
                }
            }
        }
        if (!p.waitFor(15, TimeUnit.MINUTES)) {
            p.destroyForcibly();
            return -1;
        }
        return p.exitValue();
    }

    /** An absolute path for a command name (searching PATH and Homebrew), or null when it cannot be found. */
    static String which(String cmd) {
        if (cmd == null || cmd.isBlank()) return null;
        if (cmd.contains(File.separator)) return Files.isExecutable(Path.of(cmd)) ? cmd : null;
        List<String> dirs = new ArrayList<>(List.of(System.getenv().getOrDefault("PATH", "").split(File.pathSeparator)));
        dirs.addAll(List.of("/opt/homebrew/bin", "/usr/local/bin", "/usr/bin"));
        for (String d : dirs) {
            if (d.isBlank()) continue;
            Path f = Path.of(d, cmd);
            if (Files.isExecutable(f)) return f.toString();
        }
        return null;
    }
}
