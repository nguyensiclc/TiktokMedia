package com.mediastudio.render;

import com.mediastudio.settings.SettingsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Where the main character's face is in a picture, so a crop never cuts it off (e.g. a 9:16 picture exported as a
 * 3:4 swipe photo). Uses macOS Vision through a tiny Swift helper ({@code tools/faces.swift}), compiled once into the
 * workspace. Without swiftc (or off macOS) it finds nothing and crops work as before.
 */
@Component
public class SubjectFinder {
    private static final Logger log = LoggerFactory.getLogger(SubjectFinder.class);
    private static final String VERSION = "faces-v1";

    /** One box from Vision; x / y / w / h in 0..1, y from the top. */
    record Box(String kind, double x, double y, double w, double h, double conf) {
        double area() { return w * h; }
    }

    private final SettingsService settings;
    private volatile Boolean available;

    public SubjectFinder(SettingsService settings) {
        this.settings = settings;
    }

    /**
     * The rows to keep in view, as {top, bottom} fractions of the picture's height (0 = top), or null when nothing
     * was found: the main face(s) with room for hair or a helmet, else the head of the largest person, else the top
     * of the most salient object.
     */
    public double[] keepBand(Path image) {
        try {
            Path bin = helper();
            if (bin == null) return null;
            Process pr = new ProcessBuilder(bin.toString(), image.toAbsolutePath().toString())
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            String out = new String(pr.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!pr.waitFor(20, TimeUnit.SECONDS)) { pr.destroyForcibly(); return null; }
            return keepBand(parse(out));
        } catch (Exception e) {
            log.warn("Không dò được khuôn mặt trong {}: {}", image, e.getMessage());
            return null;
        }
    }

    static List<Box> parse(String out) {
        List<Box> boxes = new ArrayList<>();
        for (String line : out.split("\\R")) {
            String[] f = line.trim().split("\\s+");
            if (f.length != 6) continue;
            try {
                boxes.add(new Box(f[0], Double.parseDouble(f[1]), Double.parseDouble(f[2]), Double.parseDouble(f[3]),
                        Double.parseDouble(f[4]), Double.parseDouble(f[5])));
            } catch (NumberFormatException ignored) {
                // not a box line
            }
        }
        return boxes;
    }

    static double[] keepBand(List<Box> boxes) {
        List<Box> faces = boxes.stream().filter(b -> "face".equals(b.kind) && b.conf >= 0.5).toList();
        if (!faces.isEmpty()) {
            double big = faces.stream().mapToDouble(Box::h).max().orElse(0);
            double top = 1, bottom = 0;
            for (Box f : faces) {
                if (f.h < big * 0.5) continue; // small faces in the crowd do not count
                top = Math.min(top, f.y - f.h * 0.7);       // hair, topknot, helmet
                bottom = Math.max(bottom, f.y + f.h * 1.25); // chin and neck
            }
            return clamp(top, bottom);
        }
        Box person = largest(boxes, "human");
        if (person != null) return clamp(person.y - 0.02, person.y + person.h * 0.3);
        Box object = largest(boxes, "object");
        if (object != null) return clamp(object.y - 0.02, object.y + object.h * 0.25);
        return null;
    }

    private static Box largest(List<Box> boxes, String kind) {
        return boxes.stream().filter(b -> kind.equals(b.kind) && b.conf >= 0.5)
                .max((a, b) -> Double.compare(a.area(), b.area())).orElse(null);
    }

    private static double[] clamp(double top, double bottom) {
        return new double[]{Math.max(0, top), Math.min(1, Math.max(top, bottom))};
    }

    /** The compiled helper, building it the first time; null when it cannot be built here. */
    private synchronized Path helper() {
        if (Boolean.FALSE.equals(available)) return null;
        Path dir = settings.get().workspace().resolve("tools");
        Path bin = dir.resolve(VERSION);
        if (Files.isExecutable(bin)) { available = true; return bin; }
        try {
            if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac")) throw new IllegalStateException("không phải macOS");
            Files.createDirectories(dir);
            Path src = dir.resolve("faces.swift");
            try (InputStream in = SubjectFinder.class.getResourceAsStream("/tools/faces.swift")) {
                if (in == null) throw new IllegalStateException("thiếu tools/faces.swift");
                Files.write(src, in.readAllBytes());
            }
            Process pr = new ProcessBuilder("xcrun", "swiftc", "-O", src.toString(), "-o", bin.toString())
                    .redirectErrorStream(true).start();
            String out = new String(pr.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!pr.waitFor(300, TimeUnit.SECONDS) || pr.exitValue() != 0 || !Files.isExecutable(bin)) {
                throw new IllegalStateException("swiftc lỗi: " + out.strip());
            }
            available = true;
            return bin;
        } catch (Exception e) {
            available = false;
            log.warn("Không dùng được dò khuôn mặt (cắt ảnh như cũ): {}", e.getMessage());
            return null;
        }
    }
}
