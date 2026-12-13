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

    /** A topic the library is grouped by (in the settings and in the script prompt). */
    public record Group(String key, String label) {}

    public static final List<Group> GROUPS = List.of(
            new Group("battle", "Chiến trận"),
            new Group("shouts", "Hô lệnh"),
            new Group("weather", "Thời tiết & thiên nhiên"),
            new Group("animals", "Con vật"),
            new Group("places", "Nơi chốn & không khí"),
            new Group("edit", "Hiệu ứng dựng video"));

    /** One kind of sound: key used in scripts, topic group, Vietnamese label for the UI, English hint for the script writer. */
    public record Kind(String key, String group, String label, String hint) {}

    public static final List<Kind> KINDS = List.of(
            new Kind("battle_clash", "battle", "Giáp chiến đông người", "a big melee: many weapons clashing, shouts, chaos of a battle"),
            new Kind("sword_clash", "battle", "Kiếm chém, binh khí va nhau", "a few blades or spears striking each other, a duel, close combat"),
            new Kind("arrows", "battle", "Mưa tên bay", "volleys of arrows or crossbow bolts whistling through the air"),
            new Kind("horse_gallop", "battle", "Ngựa phi", "horses galloping, riders on the move, a messenger riding"),
            new Kind("cavalry_charge", "battle", "Kỵ binh xung phong", "a cavalry charge: thundering hooves, neighing, battle cries"),
            new Kind("war_drums", "battle", "Trống trận", "war drums beating: before or during a battle, an army gathering"),
            new Kind("war_horn", "battle", "Tù và, kèn lệnh", "horns or conch signals: an order to attack, an army arriving"),
            new Kind("army_shout", "battle", "Quân reo hò xung phong", "soldiers roaring a battle cry, an oath, a mass charge on foot"),
            new Kind("marching", "battle", "Quân hành tiến", "an army marching, feet and armour in rhythm, troops on the road"),
            new Kind("victory_cheer", "battle", "Reo mừng chiến thắng", "a crowd cheering a victory, celebration, welcoming the heroes"),
            new Kind("oars_boats", "battle", "Mái chèo, thuyền chiến", "oars and wooden war boats on the water, a fleet moving"),
            new Kind("wood_crash", "battle", "Gỗ gãy, thuyền vỡ, thành đổ", "timber breaking, boats smashing on stakes, gates or walls collapsing"),
            new Kind("cannon", "battle", "Đại bác, súng thần công", "cannon or old gunpowder artillery firing (only eras that had it)"),
            new Kind("explosion", "battle", "Tiếng nổ", "explosions, shells landing, gunpowder blasts (only eras that had it)"),
            new Kind("gunfire", "battle", "Súng trường, súng máy", "rifle and machine-gun fire (modern wars only)"),
            new Kind("aircraft", "battle", "Máy bay", "aircraft engines, planes flying over or diving (modern wars only)"),
            new Kind("shout_charge", "shouts", "Hô \"Xông lên!\"", "soldiers yelling \"Xông lên!\" (charge!): the moment an attack is launched"),
            new Kind("shout_attack", "shouts", "Hô \"Tiến công!\"", "a commander and troops yelling \"Tiến công!\" (attack!): an order to advance"),
            new Kind("shout_slash", "shouts", "Hô \"Chém!\"", "fighters yelling \"Chém!\" (strike!) as they cut down the enemy in close combat"),
            new Kind("shout_retreat", "shouts", "Hô \"Rút lui!\"", "an order yelled \"Rút lui!\" (fall back!): an army withdrawing on purpose"),
            new Kind("shout_flee", "shouts", "Hô \"Chạy đi!\"", "panicked voices yelling \"Chạy đi!\" (run!): a rout, people fleeing in fear"),
            new Kind("rain", "weather", "Mưa rơi", "steady rain without thunder: a rainy day, rain on a roof or on leaves"),
            new Kind("storm", "weather", "Mưa giông, sấm", "heavy rain and thunder, a storm"),
            new Kind("thunder", "weather", "Sấm sét", "a thunderclap or rolling thunder alone: a dramatic moment, a storm coming"),
            new Kind("wind", "weather", "Gió thổi", "wind over mountains, a pass, a desolate or tense moment"),
            new Kind("blizzard", "weather", "Bão tuyết", "a howling snowstorm, freezing wind and snow: bitter cold, a winter march"),
            new Kind("summer_heat", "weather", "Trưa hè ve kêu", "a hot summer day: cicadas buzzing, heat, drought"),
            new Kind("forest", "weather", "Rừng sâu", "a deep forest or jungle: rustling leaves, distant birds, insects"),
            new Kind("river", "weather", "Nước sông chảy", "a flowing river or stream, a riverbank, crossing a ford"),
            new Kind("waves", "weather", "Sóng biển", "sea waves, the coast, an estuary at high tide, ships at sea"),
            new Kind("fire", "weather", "Lửa cháy", "fire burning: a camp, a hearth, torches, a burning fort or ships"),
            new Kind("cow", "animals", "Bò kêu", "cows or oxen mooing: a farm, a stable, a herd, an ox cart"),
            new Kind("horse_neigh", "animals", "Ngựa hí", "a horse neighing or snorting (not galloping): a stable, a rider stopping"),
            new Kind("sheep_goat", "animals", "Dê, cừu kêu", "sheep or goats bleating: a flock, a pasture, herders"),
            new Kind("rooster", "animals", "Gà gáy, gà cục tác", "a rooster crowing at dawn, hens clucking in a yard"),
            new Kind("dog_bark", "animals", "Chó sủa", "dogs barking: a guard dog, a hunt, a village at night"),
            new Kind("wolf_howl", "animals", "Sói hú", "wolves howling: a wild night, the cold north, danger"),
            new Kind("birds", "animals", "Chim hót", "birds singing: a calm morning, a garden, spring"),
            new Kind("crows", "animals", "Quạ kêu", "crows or ravens cawing: a battlefield after the fight, a grim omen"),
            new Kind("elephant", "animals", "Voi rống", "elephants trumpeting: war elephants, a royal procession, a jungle"),
            new Kind("tiger_roar", "animals", "Hổ gầm", "a tiger roaring or growling: the jungle, a hunt, a threat"),
            new Kind("village_day", "places", "Làng quê yên bình", "a peaceful village or countryside by day: birds, roosters, distant voices"),
            new Kind("night", "places", "Đêm vắng, côn trùng", "a quiet night: crickets, frogs, a camp or a village at night"),
            new Kind("crowd", "places", "Đám đông, triều đình", "a crowd murmuring: a market, a royal court, a gathering"),
            new Kind("hit", "edit", "Tiếng nhấn (cú twist)", "a deep cinematic hit: the twist or surprising reveal, the one key fact landing"),
            new Kind("whoosh", "edit", "Vút chuyển cảnh", "a fast whoosh: a quick cut or movement (added at every cut of a Short by itself)"));

    /** Animals, weather and places set the scene, so they play longer than a hit or a shout (up to SfxCue.MAX_LENGTH). */
    public static boolean ambient(String key) {
        return KINDS.stream().anyMatch(k -> k.key().equals(key)
                && ("animals".equals(k.group()) || "weather".equals(k.group()) || "places".equals(k.group())));
    }

    /** false for animals: a call is played once, never repeated to fill its length. */
    public static boolean loops(String key) {
        return KINDS.stream().noneMatch(k -> k.key().equals(key) && "animals".equals(k.group()));
    }

    /** The kind of a library file (stored as key.ext). */
    public static String keyOf(Path file) {
        String n = file.getFileName().toString();
        int dot = n.lastIndexOf('.');
        return (dot > 0 ? n.substring(0, dot) : n).toLowerCase();
    }

    /** Kinds the app makes itself with ffmpeg when the library has no file for them (the user can replace them). */
    static final Map<String, List<String>> BUILTIN = Map.of(
            "whoosh", List.of("-f", "lavfi", "-i", "anoisesrc=d=0.8:c=pink:a=1:r=44100", "-af",
                    "highpass=f=350,lowpass=f=4500,volume='pow(sin(PI*t/0.8),3)':eval=frame,volume=4,alimiter=limit=0.7,"
                            + "aformat=channel_layouts=stereo"),
            "hit", List.of("-f", "lavfi", "-i", "aevalsrc='0.9*sin(2*PI*(50*t+(90/14)*(1-exp(-14*t))))*exp(-3.5*t)':d=1.4:s=44100",
                    "-f", "lavfi", "-i", "anoisesrc=d=0.25:c=brown:a=0.8:r=44100", "-filter_complex",
                    "[1]lowpass=f=900,afade=t=out:st=0:d=0.25[n];[0][n]amix=inputs=2:normalize=0,alimiter=limit=0.85,"
                            + "aformat=channel_layouts=stereo"));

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
            m.put("group", k.group());
            Path f = file(k.key());
            m.put("file", f == null ? null : f.getFileName().toString());
            out.add(m);
        }
        return out;
    }

    /** Makes the built-in sounds that have no file yet (a failure only leaves that kind without a file). */
    public void ensureBuiltins(FfmpegService ffmpeg) {
        for (var e : BUILTIN.entrySet()) {
            if (file(e.getKey()) != null) continue;
            try {
                List<String> args = new ArrayList<>(List.of("-y"));
                args.addAll(e.getValue());
                args.addAll(List.of("-ar", "44100", dir().resolve(e.getKey() + ".wav").toString()));
                ffmpeg.runQuiet(args, dir());
            } catch (IOException ex) {
                // no file: the cue is reported as missing like any other
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            }
        }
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

    /** The list of kinds for the script prompt, by group: "key: hint" per line. */
    public static String promptList() {
        StringBuilder b = new StringBuilder();
        for (Group g : GROUPS) {
            b.append("    ").append(PROMPT_GROUPS.get(g.key())).append(":\n");
            for (Kind k : KINDS) {
                if (k.group().equals(g.key())) b.append("      ").append(k.key()).append(": ").append(k.hint()).append('\n');
            }
        }
        return b.toString();
    }

    private static final Map<String, String> PROMPT_GROUPS = Map.of("battle", "Battle", "shouts", "Shouted orders",
            "weather", "Weather and nature", "animals", "Animals", "places", "Places and atmosphere", "edit", "Editing");
}
