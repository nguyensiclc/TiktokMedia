package com.mediastudio.voice;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.core.type.TypeReference;
import com.mediastudio.job.JobContext;
import com.mediastudio.render.FfmpegService;
import com.mediastudio.settings.SettingsService;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Voices cloned from the user's own recordings (a voice message, an audio or a video sent to the Telegram bot).
 * A short clip is cut from the recording with FFmpeg, kept in <workspace>/voices and enrolled in VieNeu-TTS
 * (POST /v1/voices). VieNeu forgets enrolled voices when it restarts, so {@link VieneuClient} enrolls the saved
 * ones again each time it starts.
 */
@Service
public class VoiceLibrary {
    /** VieNeu's rule for a voice name: letters / digits first, then letters, digits, space, '.', '-', '_'. */
    private static final Pattern NAME = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N}\\p{M} ._\\-]{0,63}");
    /** VieNeu takes 3-8 s of reference audio; a little more is accepted. */
    static final double MIN_SECONDS = 3, MAX_SECONDS = 12, DEFAULT_SECONDS = 8;
    static final String PREVIEW_TEXT =
            "Xin chào, đây là giọng đọc vừa được tạo. Năm 938, Ngô Quyền đánh tan quân Nam Hán trên sông Bạch Đằng.";

    public static class Voice {
        public String name;
        /** Reference clip inside the voices folder. */
        public String file;
        /** Recording it was cut from (file name in the inbox). */
        public String source;
        public double start;
        public double seconds;
        public String description = "";
        public Instant createdAt = Instant.now();
        /** Sample read with this voice (file name in the voices folder), sent back so the user can listen. */
        public String preview;
    }

    private final SettingsService settings;
    private final VieneuClient vieneu;
    private final FfmpegService ffmpeg;
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules()
            .enable(SerializationFeature.INDENT_OUTPUT).disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    public VoiceLibrary(SettingsService settings, VieneuClient vieneu, FfmpegService ffmpeg) {
        this.settings = settings;
        this.vieneu = vieneu;
        this.ffmpeg = ffmpeg;
        vieneu.setCustoms(() -> list().stream().map(v -> new VieneuClient.Custom(v.name, dir().resolve(v.file), v.description)).toList());
    }

    /** <workspace>/voices: reference clips, previews and voices.json. */
    public Path dir() {
        return settings.get().workspace().resolve("voices");
    }

    /** <workspace>/inbox: recordings received from Telegram. */
    public Path inbox() {
        return settings.get().workspace().resolve("inbox");
    }

    public synchronized List<Voice> list() {
        Path f = dir().resolve("voices.json");
        if (!Files.exists(f)) return new ArrayList<>();
        try {
            return mapper.readValue(f.toFile(), new TypeReference<List<Voice>>() { });
        } catch (IOException e) {
            return new ArrayList<>();
        }
    }

    private synchronized void save(List<Voice> all) throws IOException {
        Files.createDirectories(dir());
        Path tmp = dir().resolve("voices.json.tmp");
        mapper.writeValue(tmp.toFile(), all);
        Files.move(tmp, dir().resolve("voices.json"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    public static String cleanName(String name) {
        String n = name == null ? "" : Normalizer.normalize(name.trim().replaceAll("\\s+", " "), Normalizer.Form.NFC);
        if (!NAME.matcher(n).matches()) {
            throw new IllegalArgumentException("Tên giọng: 1–64 ký tự, chỉ chữ, số, khoảng trắng, dấu chấm, gạch ngang, gạch dưới");
        }
        return n;
    }

    /** A recording in the inbox, by its bare file name (no folders). */
    public Path inboxFile(String name) {
        if (name == null || name.isBlank() || name.contains("/") || name.contains("\\") || name.contains("..")) {
            throw new IllegalArgumentException("Tên file không hợp lệ");
        }
        Path f = inbox().resolve(name);
        if (!Files.exists(f)) throw new IllegalArgumentException("Không có file " + name + " trong hộp thư");
        return f;
    }

    /**
     * Cuts {@code seconds} of speech from the recording (from {@code start}, or from the first sound when start is
     * null), enrolls it in VieNeu as {@code name}, saves it and reads a short sample with the new voice.
     */
    public Voice cloneVoice(String sourceName, String name, Double start, Double seconds, String description,
                            JobContext ctx) throws Exception {
        String n = cleanName(name);
        Path src = inboxFile(sourceName);
        // VieNeu accepts the same characters in a description as in a name.
        description = description == null ? "" : description.replaceAll("[^\\p{L}\\p{N}\\p{M} ._\\-]", " ")
                .replaceAll("\\s+", " ").trim();
        if (description.length() > 64) description = description.substring(0, 64).trim();
        double len = seconds == null ? DEFAULT_SECONDS : Math.max(MIN_SECONDS, Math.min(MAX_SECONDS, seconds));
        Files.createDirectories(dir());
        String slug = slug(n);
        Path clip = dir().resolve(slug + ".wav");
        Path tmp = dir().resolve(slug + ".tmp.wav");

        Double total = ffmpeg.probeDuration(src);
        ctx.log("▶ Cắt " + fmt(len) + " giây giọng nói từ " + sourceName
                + (total == null ? "" : " (dài " + fmt(total) + " giây)")
                + (start == null ? ", bắt đầu từ chỗ có tiếng đầu tiên" : ", từ giây " + fmt(start)));
        List<String> args = new ArrayList<>(List.of("-y"));
        if (start != null && start > 0) args.addAll(List.of("-ss", String.valueOf(start)));
        args.addAll(List.of("-i", src.toString(), "-vn", "-ac", "1", "-ar", "24000"));
        // No start given: skip the silence (or a short intro) before the voice begins.
        if (start == null) args.addAll(List.of("-af", "silenceremove=start_periods=1:start_duration=0.2:start_threshold=-40dB"));
        args.addAll(List.of("-t", String.valueOf(len), tmp.toString()));
        ffmpeg.run(args, dir(), ctx);
        Double got = ffmpeg.probeDuration(tmp);
        if (got == null || got < MIN_SECONDS - 0.5) {
            Files.deleteIfExists(tmp);
            throw new IOException("Đoạn cắt ra chỉ dài " + (got == null ? "0" : fmt(got))
                    + " giây: cần ít nhất 3 giây có tiếng nói (thử chọn giây bắt đầu khác)");
        }

        ctx.log("▶ Đăng ký giọng \"" + n + "\" với VieNeu-TTS (lọc tạp âm)…");
        vieneu.ensureRunning(ctx::log);
        vieneu.enroll(n, tmp, description, true);
        Files.move(tmp, clip, java.nio.file.StandardCopyOption.REPLACE_EXISTING);

        Voice v = new Voice();
        v.name = n;
        v.file = clip.getFileName().toString();
        v.source = sourceName;
        v.start = start == null ? 0 : start;
        v.seconds = got;
        v.description = description == null ? "" : description.trim();
        List<Voice> all = list();
        all.removeIf(x -> x.name.equalsIgnoreCase(n));
        all.add(v);
        save(all);

        ctx.log("▶ Đọc thử bằng giọng mới…");
        try {
            byte[] wav = vieneu.speak(SpokenNumbers.vietnamese(PREVIEW_TEXT), n, ctx);
            Path wavFile = dir().resolve(slug + "-preview.wav");
            Files.write(wavFile, wav);
            v.preview = wavFile.getFileName().toString();
            // Telegram plays mp3 right in the chat; keep the WAV when this FFmpeg has no mp3 encoder.
            Path mp3 = dir().resolve(slug + "-preview.mp3");
            try {
                ffmpeg.run(List.of("-y", "-i", wavFile.toString(), "-codec:a", "libmp3lame", "-q:a", "3", mp3.toString()), dir(), ctx);
                Files.deleteIfExists(wavFile);
                v.preview = mp3.getFileName().toString();
            } catch (Exception e) {
                ctx.log("  (giữ file WAV: " + e.getMessage() + ")");
            }
            save(all);
        } catch (Exception e) {
            ctx.log("  ⚠ chưa đọc thử được: " + e.getMessage());
        }
        ctx.log("✔ Đã lưu giọng \"" + n + "\" (" + fmt(got) + " giây mẫu)" + (v.preview == null ? "" : ", file nghe thử: " + v.preview));
        return v;
    }

    /** Forgets a saved voice (VieNeu keeps it in memory until it restarts). */
    public synchronized void delete(String name) throws IOException {
        List<Voice> all = list();
        Voice v = all.stream().filter(x -> x.name.equalsIgnoreCase(name)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Không có giọng " + name));
        Files.deleteIfExists(dir().resolve(v.file));
        if (v.preview != null) Files.deleteIfExists(dir().resolve(v.preview));
        all.remove(v);
        save(all);
    }

    /** A file in the voices folder by bare name (for sending a preview over Telegram). */
    public Path voiceFile(String name) {
        if (name == null || name.contains("/") || name.contains("\\") || name.contains("..")) {
            throw new IllegalArgumentException("Tên file không hợp lệ: " + name);
        }
        return dir().resolve(name);
    }

    static String slug(String name) {
        String a = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .replace('đ', 'd').replace('Đ', 'D').toLowerCase(Locale.ROOT);
        a = a.replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        return (a.isEmpty() ? "giong" : a) + "-" + Integer.toHexString(name.hashCode() & 0xfffff);
    }

    private static String fmt(double d) {
        return String.format(Locale.ROOT, "%.1f", d);
    }
}
