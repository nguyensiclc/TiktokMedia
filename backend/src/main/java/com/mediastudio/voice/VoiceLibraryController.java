package com.mediastudio.voice;

import com.mediastudio.job.Job;
import com.mediastudio.job.JobService;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;

/** Voices cloned from the user's recordings (sent to the Telegram bot). */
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
