package com.mediastudio.voice;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mediastudio.job.JobContext;
import com.mediastudio.settings.SettingsService;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * English narration with Kokoro-82M, a small open TTS model that runs on this machine (VieNeu only speaks
 * Vietnamese). Kokoro lives in its own venv, <workspace>/tools/kokoro-venv, installed on first use; the model
 * (~330 MB) is downloaded from Hugging Face the first time it loads. Each job runs tools/kokoro_tts.py once for all
 * its lines, so the model loads once per job.
 */
@Service
public class KokoroService {
    /** A Kokoro voice: id (its first letter is the accent: a = American, b = British), display name, gender. */
    public record Voice(String id, String name, String gender, String description) { }

    public static final List<Voice> VOICES = List.of(
            new Voice("am_michael", "Michael", "male", "American · calm storyteller"),
            new Voice("am_fenrir", "Fenrir", "male", "American · deep, dramatic"),
            new Voice("am_puck", "Puck", "male", "American · lively"),
            new Voice("am_adam", "Adam", "male", "American · plain"),
            new Voice("bm_george", "George", "male", "British · documentary"),
            new Voice("bm_fable", "Fable", "male", "British · warm"),
            new Voice("af_heart", "Heart", "female", "American · warm, natural"),
            new Voice("af_bella", "Bella", "female", "American · expressive"),
            new Voice("af_nicole", "Nicole", "female", "American · soft, close"),
            new Voice("bf_emma", "Emma", "female", "British · clear"),
            new Voice("bf_isabella", "Isabella", "female", "British · bright"));
    public static final String DEFAULT_VOICE = "am_michael";

    /** One line to read: text, voice id, speed (0.5-2) and the WAV file to write. */
    public record Line(String text, String voice, double speed, Path out) { }

    private final SettingsService settings;
    private final ObjectMapper mapper = new ObjectMapper();

    public KokoroService(SettingsService settings) {
        this.settings = settings;
    }

    public static boolean isVoice(String id) {
        return id != null && VOICES.stream().anyMatch(v -> v.id().equals(id));
    }

    /** The voice to use: the wanted one when it is a Kokoro voice, else the Settings default, else Michael. */
    public String pick(String wanted) {
        if (isVoice(wanted)) return wanted;
        String d = settings.get().kokoroVoice;
        return isVoice(d) ? d : DEFAULT_VOICE;
    }

    /** Reads every line (one Python run: the model loads once), logging progress into the job. */
    public void speak(List<Line> lines, JobContext ctx) throws Exception {
        if (lines.isEmpty()) return;
        Path python = ensureInstalled(ctx);
        Path tools = toolsDir();
        Path script = tools.resolve("kokoro_tts.py");
        try (InputStream in = KokoroService.class.getResourceAsStream("/tools/kokoro_tts.py")) {
            if (in == null) throw new IOException("thiếu tools/kokoro_tts.py");
            Files.write(script, in.readAllBytes());
        }
        List<Map<String, Object>> tasks = new ArrayList<>();
        for (Line l : lines) {
            Map<String, Object> t = new LinkedHashMap<>();
            t.put("text", l.text());
            t.put("voice", pick(l.voice()));
            t.put("speed", Math.max(0.5, Math.min(2.0, l.speed())));
            t.put("out", l.out().toAbsolutePath().toString());
            tasks.add(t);
            Files.deleteIfExists(l.out());
        }
        Path json = Files.createTempFile(tools, "kokoro-", ".json");
        try {
            mapper.writeValue(json.toFile(), tasks);
            List<String> cmd = List.of(python.toString(), script.toString(), json.toString());
            Process p = new ProcessBuilder(cmd).directory(tools.toFile()).redirectErrorStream(true).start();
            ctx.attach(p);
            List<String> tail = new ArrayList<>();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    String t = line.strip();
                    if (t.startsWith("done ")) ctx.log("  ✔ Kokoro " + t.substring(5));
                    else if (!t.isEmpty()) {
                        tail.add(t);
                        if (tail.size() > 8) tail.remove(0);
                    }
                }
            }
            if (!p.waitFor(60, TimeUnit.MINUTES)) {
                p.destroyForcibly();
                throw new IOException("Kokoro chạy quá lâu");
            }
            if (ctx.cancelled()) return;
            if (p.exitValue() != 0) throw new IOException("Kokoro lỗi: " + String.join(" | ", tail));
            for (Line l : lines) {
                if (!Files.exists(l.out())) throw new IOException("Kokoro không tạo được " + l.out().getFileName());
            }
        } finally {
            Files.deleteIfExists(json);
        }
    }

    private Path toolsDir() throws IOException {
        Path d = settings.get().workspace().resolve("tools");
        Files.createDirectories(d);
        return d;
    }

    /** Python of the Kokoro venv, installing Kokoro the first time. */
    private synchronized Path ensureInstalled(JobContext ctx) throws Exception {
        Path venv = toolsDir().resolve("kokoro-venv");
        Path py = venv.resolve("bin").resolve("python");
        Path marker = venv.resolve(".installed");
        if (Files.isExecutable(py) && Files.exists(marker)) return py;
        // Kokoro needs Python 3.10-3.12: VieNeu's venv Python is one (python3 of the system may be newer).
        String base = settings.get().vieneuPython;
        if (base == null || base.isBlank() || !Files.isExecutable(Path.of(base))) base = YoutubeAudio.which("python3");
        if (base == null) throw new IOException("Không tìm thấy Python để cài Kokoro (cần Python 3.10–3.12)");
        ctx.log("▶ Cài Kokoro lần đầu (bộ đọc giọng tiếng Anh, vài phút; lần đọc đầu tiên còn tải mô hình ~330 MB)…");
        if (!Files.isExecutable(py)) run(List.of(base, "-m", "venv", venv.toString()), ctx, "tạo venv");
        run(List.of(py.toString(), "-m", "pip", "install", "-q", "kokoro>=0.9.4", "soundfile"), ctx, "cài kokoro");
        Files.writeString(marker, "ok");
        return py;
    }

    private static void run(List<String> cmd, JobContext ctx, String what) throws Exception {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        ctx.attach(p);
        List<String> tail = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                tail.add(line);
                if (tail.size() > 6) tail.remove(0);
            }
        }
        if (!p.waitFor(30, TimeUnit.MINUTES) || p.exitValue() != 0) {
            throw new IOException("Không " + what + " được: " + String.join(" | ", tail));
        }
    }
}
