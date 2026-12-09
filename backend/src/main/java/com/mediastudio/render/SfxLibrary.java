package com.mediastudio.render;

import com.mediastudio.settings.SettingsService;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Sound effects played under the narration (sword clashes, galloping horses, war drums…). A fixed list of kinds;
 * the user drops one audio file per kind into the library once (Settings), stored as <workspace>/sfx/<key>.<ext>,
 * and every video reuses it. The script step picks 0-2 kinds per scene.
 */
@Service
public class SfxLibrary {

    /** One kind of sound: key used in scripts, Vietnamese label for the UI, English hint for the script writer. */
    public record Kind(String key, String label, String hint) {}

    public static final List<Kind> KINDS = List.of(
            new Kind("battle_clash", "Giáp chiến đông người", "a big melee: many weapons clashing, shouts, chaos of a battle"),
            new Kind("sword_clash", "Kiếm chém, binh khí va nhau", "a few blades or spears striking each other, a duel, close combat"),
            new Kind("arrows", "Mưa tên bay", "volleys of arrows or crossbow bolts whistling through the air"),
            new Kind("horse_gallop", "Ngựa phi", "horses galloping, riders on the move, a messenger riding"),
            new Kind("cavalry_charge", "Kỵ binh xung phong", "a cavalry charge: thundering hooves, neighing, battle cries"),
            new Kind("war_drums", "Trống trận", "war drums beating: before or during a battle, an army gathering"),
            new Kind("war_horn", "Tù và, kèn lệnh", "horns or conch signals: an order to attack, an army arriving"),
            new Kind("army_shout", "Quân reo hò xung phong", "soldiers roaring a battle cry, an oath, a mass charge on foot"),
            new Kind("marching", "Quân hành tiến", "an army marching, feet and armour in rhythm, troops on the road"),
            new Kind("victory_cheer", "Reo mừng chiến thắng", "a crowd cheering a victory, celebration, welcoming the heroes"),
            new Kind("river", "Nước sông chảy", "a flowing river or stream, a riverbank, crossing a ford"),
            new Kind("oars_boats", "Mái chèo, thuyền chiến", "oars and wooden war boats on the water, a fleet moving"),
            new Kind("waves", "Sóng biển", "sea waves, the coast, an estuary at high tide, ships at sea"),
            new Kind("storm", "Mưa giông, sấm", "heavy rain and thunder, a storm"),
            new Kind("wind", "Gió thổi", "wind over mountains, a pass, a desolate or tense moment"),
            new Kind("fire", "Lửa cháy", "fire burning: a camp, torches, a burning fort or ships"),
            new Kind("wood_crash", "Gỗ gãy, thuyền vỡ, thành đổ", "timber breaking, boats smashing on stakes, gates or walls collapsing"),
            new Kind("cannon", "Đại bác, súng thần công", "cannon or old gunpowder artillery firing (only eras that had it)"),
            new Kind("explosion", "Tiếng nổ", "explosions, shells landing, gunpowder blasts (only eras that had it)"),
            new Kind("gunfire", "Súng trường, súng máy", "rifle and machine-gun fire (modern wars only)"),
            new Kind("aircraft", "Máy bay", "aircraft engines, planes flying over or diving (modern wars only)"),
            new Kind("village_day", "Làng quê yên bình", "a peaceful village or countryside by day: birds, roosters, distant voices"),
            new Kind("night", "Đêm vắng, côn trùng", "a quiet night: crickets, frogs, a camp or a village at night"),
            new Kind("crowd", "Đám đông, triều đình", "a crowd murmuring: a market, a royal court, a gathering"),
            new Kind("shout_charge", "Hô \"Xông lên!\"", "soldiers yelling \"Xông lên!\" (charge!): the moment an attack is launched"),
            new Kind("shout_attack", "Hô \"Tiến công!\"", "a commander and troops yelling \"Tiến công!\" (attack!): an order to advance"),
            new Kind("shout_slash", "Hô \"Chém!\"", "fighters yelling \"Chém!\" (strike!) as they cut down the enemy in close combat"),
            new Kind("shout_retreat", "Hô \"Rút lui!\"", "an order yelled \"Rút lui!\" (fall back!): an army withdrawing on purpose"),
            new Kind("shout_flee", "Hô \"Chạy đi!\"", "panicked voices yelling \"Chạy đi!\" (run!): a rout, people fleeing in fear"));

    public static final Set<String> KEYS = KINDS.stream().map(Kind::key).collect(java.util.stream.Collectors.toUnmodifiableSet());

    public static final Set<String> AUDIO_EXT = Set.of(".mp3", ".wav", ".m4a", ".aac", ".ogg", ".flac", ".opus");

    /** Most sound kinds one scene plays at once. */
    public static final int MAX_PER_SCENE = 2;

    private final SettingsService settings;

    public SfxLibrary(SettingsService settings) {
        this.settings = settings;
    }

    public Path dir() throws IOException {
        Path d = settings.get().workspace().resolve("sfx");
        Files.createDirectories(d);
        return d;
    }

    /** The file stored for this kind, or null when none is in the library yet. */
    public Path file(String key) {
        if (key == null || !KEYS.contains(key)) return null;
        try (Stream<Path> files = Files.list(dir())) {
            return files.filter(f -> {
                String n = f.getFileName().toString().toLowerCase();
                int dot = n.lastIndexOf('.');
                return dot > 0 && n.substring(0, dot).equals(key) && AUDIO_EXT.contains(n.substring(dot));
            }).findFirst().orElse(null);
        } catch (IOException e) {
            return null;
        }
    }

    /** Every kind with whether a file is stored for it: [{key, label, file}]. */
    public List<Map<String, Object>> list() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Kind k : KINDS) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", k.key());
            m.put("label", k.label());
            Path f = file(k.key());
            m.put("file", f == null ? null : f.getFileName().toString());
            out.add(m);
        }
        return out;
    }

    /** Stores (or replaces) the file of one kind. */
    public void save(String key, String originalName, InputStream in) throws IOException {
        if (!KEYS.contains(key)) throw new IllegalArgumentException("Không có loại âm thanh " + key);
        String n = originalName == null ? "" : originalName.toLowerCase();
        String ext = n.contains(".") ? n.substring(n.lastIndexOf('.')) : "";
        if (!AUDIO_EXT.contains(ext)) throw new IllegalArgumentException("Chỉ nhận file âm thanh MP3, WAV, M4A, AAC, OGG, FLAC");
        delete(key);
        Files.copy(in, dir().resolve(key + ext), StandardCopyOption.REPLACE_EXISTING);
    }

    public void delete(String key) throws IOException {
        Path f;
        while ((f = file(key)) != null) Files.deleteIfExists(f);
    }

    /** Keeps only known kinds, without duplicates, at most {@link #MAX_PER_SCENE}. */
    public static List<String> clean(List<String> keys) {
        List<String> out = new ArrayList<>();
        if (keys == null) return out;
        for (String k : keys) {
            String t = k == null ? "" : k.trim().toLowerCase();
            if (KEYS.contains(t) && !out.contains(t) && out.size() < MAX_PER_SCENE) out.add(t);
        }
        return out;
    }

    /** Cues of known kinds (each kind once, at most {@link #MAX_PER_SCENE}); blank words dropped, length clamped. */
    public static List<SfxCue> cleanCues(List<SfxCue> cues) {
        List<SfxCue> out = new ArrayList<>();
        if (cues == null) return out;
        List<String> seen = new ArrayList<>();
        for (SfxCue c : cues) {
            if (c == null || c.key == null) continue;
            String k = c.key.trim().toLowerCase();
            if (!KEYS.contains(k) || seen.contains(k) || out.size() >= MAX_PER_SCENE) continue;
            seen.add(k);
            String at = c.at == null || c.at.isBlank() ? null : c.at.strip();
            Double len = c.length == null || c.length.isNaN() ? null
                    : Math.max(SfxCue.MIN_LENGTH, Math.min(SfxCue.MAX_LENGTH, c.length));
            out.add(new SfxCue(k, at, len));
        }
        return out;
    }

    /** Loudness of a scene's effects: soft (night, a distant river), normal, loud (the clash itself, a charge). */
    public static final List<String> LEVELS = List.of("soft", "normal", "loud");

    /** "soft" / "loud" as given (any case), anything else null = normal. */
    public static String cleanLevel(String level) {
        String t = level == null ? "" : level.trim().toLowerCase();
        return "soft".equals(t) || "loud".equals(t) ? t : null;
    }

    /** Multiplier on the project's effect volume for a scene level. */
    public static double gain(String level) {
        String t = cleanLevel(level);
        return "soft".equals(t) ? 0.55 : "loud".equals(t) ? 1.6 : 1.0;
    }

    /** The list of kinds for the script prompt: "key: hint" per line. */
    public static String promptList() {
        StringBuilder b = new StringBuilder();
        for (Kind k : KINDS) b.append("      ").append(k.key()).append(": ").append(k.hint()).append('\n');
        return b.toString();
    }
}
