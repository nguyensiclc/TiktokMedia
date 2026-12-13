package com.mediastudio.teardown;

import com.mediastudio.job.Job;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Structure videos built from the template library: list the objects, write the script, render the shots. */
@RestController
@RequestMapping("/api")
public class TeardownController {
    private final TeardownLibrary library;
    private final TeardownService service;

    public TeardownController(TeardownLibrary library, TeardownService service) {
        this.library = library;
        this.service = service;
    }

    /** Objects of the library: id, names, year, patent and the 3D shots each can show. */
    @GetMapping("/teardown/templates")
    public List<Map<String, Object>> templates() {
        return library.list().stream().map(t -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", t.id);
            m.put("name", t.name);
            m.put("year", t.year);
            m.put("object", t.object);
            if (t.patent != null) {
                Map<String, Object> pt = new LinkedHashMap<>();
                pt.put("number", t.patent.number);
                pt.put("inventor", t.patent.inventor);
                pt.put("date", t.patent.date);
                pt.put("source", t.patent.source);
                pt.put("image", t.patent.file != null);
                m.put("patent", pt);
            }
            m.put("shots", t.shots.stream().map(s -> Map.of("id", s.id, "shows", s.shows)).toList());
            return m;
        }).toList();
    }

    /** The template's patent drawing page (public domain), for the picker. */
    @GetMapping("/teardown/templates/{tid}/patent")
    public ResponseEntity<byte[]> patent(@PathVariable String tid) throws IOException {
        TeardownTemplate t = library.get(tid);
        if (t.patent == null || t.patent.file == null) return ResponseEntity.notFound().build();
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG)
                .cacheControl(CacheControl.maxAge(Duration.ofDays(1)))
                .body(library.file(t.id, t.patent.file));
    }

    /** {template, scenes?} — the script: every scene gets a 3D shot, the patent drawing or a Flow picture. */
    @PostMapping("/projects/{id}/teardown/storyboard")
    public Job storyboard(@PathVariable String id, @RequestBody Map<String, Object> body) {
        Object t = body.get("template");
        if (t == null || String.valueOf(t).isBlank()) throw new IllegalArgumentException("Hãy chọn một vật thể");
        Integer scenes = body.get("scenes") == null ? null : Integer.valueOf(String.valueOf(body.get("scenes")));
        return service.storyboard(id, String.valueOf(t), scenes);
    }

    /** Renders the missing 3D shots (Blender) and patent zooms, and puts each on its scenes. */
    @PostMapping("/projects/{id}/teardown/media")
    public Job media(@PathVariable String id) {
        return service.media(id);
    }
}
