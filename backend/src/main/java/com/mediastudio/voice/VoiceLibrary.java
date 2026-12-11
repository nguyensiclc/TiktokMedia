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
        /** YouTube video it was cloned from, when it came from a link (start = second in that video). */
        public String sourceUrl;
        public String sourceTitle;
    }

    private final SettingsService settings;
    private final VieneuClient vieneu;
    private final FfmpegService ffmpeg;
    private final YoutubeAudio youtube;
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules()
            .enable(SerializationFeature.INDENT_OUTPUT).disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    public VoiceLibrary(SettingsService settings, VieneuClient vieneu, FfmpegService ffmpeg, YoutubeAudio youtube) {
        this.youtube = youtube;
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

    /**
     * Clones a voice from a YouTube video: downloads a short piece of its sound from {@code start} (or from the
     * beginning, then skips to the first speech), and clones {@code seconds} of it as {@link #cloneVoice} does.
     */
    public Voice cloneFromYoutube(String url, String name, Double start, Double seconds, String description,
                                  JobContext ctx) throws Exception {
        String n = cleanName(name);
        double from = start == null ? 0 : Math.max(0, start);
        YoutubeAudio.Clip clip = youtube.fetch(url, from, inbox(), ctx);
        // The download already begins at the chosen second. With no second chosen, videos usually open with a jingle
        // or music: look for the stretch that sounds most like speech instead of taking the first sound.
        double len = seconds == null ? DEFAULT_SECONDS : Math.max(MIN_SECONDS, Math.min(MAX_SECONDS, seconds));
        double at = 0;
        if (start == null) {
            Double found = findSpeech(clip.file(), len);
            if (found != null) {
                at = found;
                ctx.log("  Đoạn giống giọng nói nhất bắt đầu ở giây " + fmt(at) + " của video");
            }
        }
        Voice v = cloneVoice(clip.file().getFileName().toString(), n, start == null && at == 0 ? null : at, seconds, description, ctx);
        v.sourceUrl = "https://www.youtube.com/watch?v=" + YoutubeAudio.videoId(url);
        v.sourceTitle = clip.title();
        v.start = from + at;
        List<Voice> all = list();
        all.removeIf(x -> x.name.equalsIgnoreCase(n));
        all.add(v);
        save(all);
        return v;
    }

    /** Where speech starts in a recording (seconds), using {@link #speechStart}; null when it cannot be read. */
    Double findSpeech(Path audio, double len) {
        Path raw = null;
        try {
            raw = Files.createTempFile(dir(), "speech-", ".raw");
            ffmpeg.runQuiet(List.of("-y", "-i", audio.toString(), "-ac", "1", "-ar", String.valueOf(SPEECH_RATE),
                    "-f", "s16le", raw.toString()), dir());
            byte[] b = Files.readAllBytes(raw);
            short[] pcm = new short[b.length / 2];
            for (int i = 0; i < pcm.length; i++) pcm[i] = (short) ((b[2 * i] & 0xff) | (b[2 * i + 1] << 8));
            return speechStart(pcm, SPEECH_RATE, len);
        } catch (Exception e) {
            return null;
        } finally {
            if (raw != null) try { Files.deleteIfExists(raw); } catch (IOException ignored) { }
        }
    }

    private static final int SPEECH_RATE = 8000;

    /**
     * The start (seconds, on a 0.25 s grid) of the {@code len}-second window that sounds most like one person
     * talking: speech goes loud and soft with every syllable (a high spread of loudness), while a jingle, a steady
     * music bed or a sound effect stays flat. A pause longer than 0.5 s inside the window costs a lot, so the window
     * does not straddle the silence after an intro.
     */
    static double speechStart(short[] pcm, int rate, double len) {
        int frame = Math.max(1, rate / 50); // 20 ms
        int n = pcm.length / frame;
        int w = (int) Math.round(len / 0.02);
        if (n <= w) return 0;
        double[] db = new double[n];
        double max = 0;
        for (int i = 0; i < n; i++) {
            double sum = 0;
            for (int k = i * frame; k < (i + 1) * frame; k++) sum += (double) pcm[k] * pcm[k];
            db[i] = 20 * Math.log10(Math.sqrt(sum / frame) + 1);
            max = Math.max(max, db[i]);
        }
        double quiet = max - 35;
        double pause = max - 30; // quieter than this = no voice (a pause), even with room tone or a music bed under it
        // silence counts as "quiet", not as a huge dip: otherwise a window half full of silence looks the liveliest
        for (int i = 0; i < n; i++) db[i] = Math.max(db[i], quiet);
        double best = Double.NEGATIVE_INFINITY;
        int bestStart = 0;
        for (int s = 0; s + w <= n; s += 12) { // 0.24 s steps
            double mean = 0;
            for (int i = s; i < s + w; i++) mean += db[i];
            mean /= w;
            double var = 0;
            int run = 0, longest = 0;
            for (int i = s; i < s + w; i++) {
                var += (db[i] - mean) * (db[i] - mean);
                run = db[i] <= pause ? run + 1 : 0;
                longest = Math.max(longest, run);
            }
            int lead = 0;
            while (lead < w && db[s + lead] <= pause) lead++;
            // the clip must start on the voice, and a long pause inside it is wasted reference audio
            double score = Math.sqrt(var / w) - 30 * Math.max(0, longest * 0.02 - 0.5) - 10 * lead * 0.02;
            if (score > best) { best = score; bestStart = s; }
        }
        return bestStart * 0.02;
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
