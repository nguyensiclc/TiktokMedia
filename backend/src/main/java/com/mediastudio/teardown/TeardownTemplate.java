package com.mediastudio.teardown;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * One object of the structure-video library ("teardown"): a Blender script that builds and animates it, the facts the
 * script writer may use, the 3D shots it can render and, when there is one, the original patent drawing.
 * Stored as resources/teardown/&lt;id&gt;/template.json next to model.py and the patent image.
 */
public class TeardownTemplate {
    public String id;
    /** Display name per language: {"vi": "...", "en": "..."}. */
    public Map<String, String> name = Map.of();
    /** What the object is, in English (for the script writer). */
    public String object;
    public Integer year;
    public Patent patent;
    /** True facts about the object, in English; the script writer builds the narration from them. */
    public List<String> facts = new ArrayList<>();
    public List<Shot> shots = new ArrayList<>();
    /** Ideas for the few side scenes drawn with Google Flow (people, places, history around the object). */
    public List<String> flowIdeas = new ArrayList<>();

    public static class Patent {
        public String number;
        public String title;
        public String inventor;
        public String date;
        /** Page the image comes from (public domain). */
        public String source;
        /** Drawing page image inside the template folder. */
        public String file;
        /** Where the page scene zooms in: fx/fy = point as a fraction of the page, zoom = final zoom. */
        public Focus page;
        /** One figure cut out of the page: crop = [x, y, w, h] in page pixels, rotate = turn it 90° clockwise. */
        public Figure figure;
    }

    public static class Focus {
        public double fx = 0.5;
        public double fy = 0.5;
        public double zoom = 1.5;
    }

    public static class Figure extends Focus {
        public int[] crop;
        public boolean rotate;
    }

    /** A 3D shot: what it shows (told to the script writer) and how long it runs. */
    public static class Shot {
        public String id;
        public double seconds;
        public String shows;
        /** Made from another shot instead of rendered: "from" played backwards when reverse is set. */
        public String from;
        public boolean reverse;
    }

    /** Scene sources besides the 3D shots. */
    public static final String PATENT_PAGE = "patent-page";
    public static final String PATENT_FIGURE = "patent-figure";
    public static final String FLOW = "flow";

    public String name(boolean english) {
        String n = name.get(english ? "en" : "vi");
        return n == null || n.isBlank() ? id : n;
    }

    public Shot shot(String shotId) {
        return shots.stream().filter(s -> s.id.equals(shotId)).findFirst().orElse(null);
    }

    /** Every value a scene's "shot" may take: the 3D shots, the patent scenes (if a patent is drawn) and "flow". */
    public List<String> sources() {
        List<String> out = new ArrayList<>(shots.stream().map(s -> s.id).toList());
        if (patent != null && patent.file != null) {
            out.add(PATENT_PAGE);
            if (patent.figure != null && patent.figure.crop != null) out.add(PATENT_FIGURE);
        }
        out.add(FLOW);
        return out;
    }
}
