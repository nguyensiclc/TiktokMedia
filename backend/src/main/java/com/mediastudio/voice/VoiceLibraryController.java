package com.mediastudio.voice;

import com.mediastudio.job.Job;
import com.mediastudio.job.JobService;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

/** Voices cloned from the user's recordings (sent to the Telegram bot) or from a YouTube link. */
@RestController
@RequestMapping("/api/voices")
public class VoiceLibraryController {
    private final VoiceLibrary library;
    private final JobService jobs;

    public VoiceLibraryController(VoiceLibrary library, JobService jobs) {
        this.library = library;
        this.jobs = jobs;
    }

    @GetMapping("/custom")
    public List<VoiceLibrary.Voice> list() {
        return library.list();
    }

    /** Recordings received from Telegram, newest first: [{file, bytes}]. */
    @GetMapping("/inbox")
    public List<Map<String, Object>> inbox() throws IOException {
        if (!Files.isDirectory(library.inbox())) return List.of();
        try (var s = Files.list(library.inbox())) {
            return s.filter(Files::isRegularFile)
                    .sorted((a, b) -> b.getFileName().toString().compareTo(a.getFileName().toString()))
                    .limit(20)
                    .map(f -> {
                        try {
                            return Map.<String, Object>of("file", f.getFileName().toString(), "bytes", Files.size(f));
                        } catch (IOException e) {
                            return Map.<String, Object>of("file", f.getFileName().toString());
                        }
                    }).toList();
        }
    }

    /**
     * {file (inbox file name), name, start? (seconds), seconds? (3-12, default 8), description?} — cuts a clip,
     * enrolls it in VieNeu, saves it and reads a sample (the job log names the preview file).
     */
    @PostMapping("/clone")
    public Job cloneVoice(@RequestBody Map<String, Object> body) {
        String file = str(body.get("file"));
        String name = VoiceLibrary.cleanName(str(body.get("name")));
        library.inboxFile(file); // fail now, not inside the job
        Double start = num(body.get("start"));
        Double seconds = num(body.get("seconds"));
        String desc = str(body.get("description"));
        return jobs.start("voice-clone", "Clone giọng: " + name, null, null,
                ctx -> library.cloneVoice(file, name, start, seconds, desc, ctx));
    }

    /**
     * {url (YouTube link), name, start? (seconds or m:ss), seconds? (3-12, default 8), description?, consent: true}
     * — downloads a short piece of the video's sound and clones the voice from it like {@link #cloneVoice}.
     * consent: the user confirms the voice is theirs or its owner agreed (cloning someone's voice needs their consent).
     */
    @PostMapping("/clone-youtube")
    public Job cloneFromYoutube(@RequestBody Map<String, Object> body) {
        if (!Boolean.TRUE.equals(body.get("consent"))) {
            throw new IllegalArgumentException("Hãy xác nhận đây là giọng của bạn hoặc chủ giọng đã đồng ý cho clone");
        }
        String url = str(body.get("url"));
        YoutubeAudio.videoId(url); // fail now, not inside the job
        String name = VoiceLibrary.cleanName(str(body.get("name")));
        Double start = time(body.get("start"));
        Double seconds = num(body.get("seconds"));
        String desc = str(body.get("description"));
        return jobs.start("voice-clone", "Clone giọng từ YouTube: " + name, null, null,
                ctx -> library.cloneFromYoutube(url, name, start, seconds, desc, ctx));
    }

    /** Preview sample or reference clip of a saved voice, to play in the browser. */
    @GetMapping("/custom/{name}/audio")
    public org.springframework.http.ResponseEntity<org.springframework.core.io.Resource> audio(
            @PathVariable String name, @RequestParam(defaultValue = "preview") String kind) {
        VoiceLibrary.Voice v = library.list().stream().filter(x -> x.name.equalsIgnoreCase(name)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Không có giọng " + name));
        String file = "clip".equals(kind) ? v.file : v.preview;
        if (file == null) return org.springframework.http.ResponseEntity.notFound().build();
        java.nio.file.Path f = library.voiceFile(file);
        if (!Files.exists(f)) return org.springframework.http.ResponseEntity.notFound().build();
        String type = file.endsWith(".mp3") ? "audio/mpeg" : "audio/wav";
        return org.springframework.http.ResponseEntity.ok().contentType(org.springframework.http.MediaType.parseMediaType(type))
                .body(new org.springframework.core.io.FileSystemResource(f));
    }

    /** "75", "1:15" or "0:01:15" → seconds; blank → null. */
    static Double time(Object o) {
        if (o == null || String.valueOf(o).isBlank()) return null;
        String t = String.valueOf(o).trim();
        if (!t.contains(":")) return Double.parseDouble(t);
        double s = 0;
        for (String part : t.split(":")) {
            if (!part.matches("\\d+(\\.\\d+)?")) throw new IllegalArgumentException("Giây bắt đầu không hợp lệ: " + t);
            s = s * 60 + Double.parseDouble(part);
        }
        return s;
    }

    @DeleteMapping("/custom/{name}")
    public Map<String, Object> delete(@PathVariable String name) throws IOException {
        library.delete(name);
        return Map.of("ok", true);
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o).trim();
    }

    private static Double num(Object o) {
        if (o == null || String.valueOf(o).isBlank()) return null;
        return Double.parseDouble(String.valueOf(o));
    }
}
