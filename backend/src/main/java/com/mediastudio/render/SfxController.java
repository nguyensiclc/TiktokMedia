package com.mediastudio.render;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** Sound-effect library: one audio file per kind of sound, shared by every project. */
@RestController
@RequestMapping("/api/sfx")
public class SfxController {
    private final SfxLibrary library;

    public SfxController(SfxLibrary library) {
        this.library = library;
    }

    /** [{key, label, file|null}] in display order. */
    @GetMapping
    public List<Map<String, Object>> list() {
        return library.list();
    }

    /** Topic groups in display order: [{key, label}]. */
    @GetMapping("/groups")
    public List<SfxLibrary.Group> groups() {
        return SfxLibrary.GROUPS;
    }

    /** multipart: file — stores (or replaces) the sound of this kind. */
    @PostMapping("/{key}")
    public List<Map<String, Object>> upload(@PathVariable String key, @RequestParam("file") MultipartFile file) throws IOException {
        library.save(key, file.getOriginalFilename(), file.getInputStream());
        return library.list();
    }

    @DeleteMapping("/{key}")
    public List<Map<String, Object>> delete(@PathVariable String key) throws IOException {
        library.delete(key);
        return library.list();
    }

    /** The stored file, to listen to it in the UI. */
    @GetMapping("/{key}/file")
    public ResponseEntity<Resource> file(@PathVariable String key) throws IOException {
        Path f = library.file(key);
        if (f == null) return ResponseEntity.notFound().build();
        String type = Files.probeContentType(f);
        return ResponseEntity.ok()
                .header("Content-Type", type == null ? "application/octet-stream" : type)
                .body(new FileSystemResource(f));
    }
}
