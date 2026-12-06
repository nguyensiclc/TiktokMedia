package com.mediastudio.render;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;

/**
 * Bottom subtitles: a scene's narration cut into short phrases, shown one at a time at the bottom centre while the
 * voice reads them, as white text on a soft dark box (like TV subtitles). Each phrase is a transparent PNG the size of
 * the frame; {@link #timings} spreads the phrases over the scene by their length.
 */
final class SubtitleCard {
    private SubtitleCard() {}

    /** Bump when the look changes, so cached subtitle images are rebuilt. */
    static final int VERSION = 1;

    /** Longest phrase in characters: about one line on a 16:9 frame, two short lines on 9:16. */
    static final int MAX_CHARS = 48;

    /**
     * Cuts the narration into phrases of at most maxChars, at sentence ends first, then at commas / semicolons, then
     * between words (a phrase never ends on a one-word stub when it can be avoided).
     */
    static List<String> phrases(String text, int maxChars) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        String t = Normalizer.normalize(text, Normalizer.Form.NFC).replaceAll("\\s+", " ").trim();
        if (t.isEmpty()) return out;
        for (String sentence : t.split("(?<=[.!?…])\\s+")) {
            for (String clause : sentence.split("(?<=[,;:])\\s+")) {
                splitWords(clause.trim(), maxChars, out);
            }
        }
        // Glue very short pieces (a lone "Nhưng," or "Vì sao?") to their neighbour when they still fit.
        List<String> merged = new ArrayList<>();
        for (String p : out) {
            if (!merged.isEmpty()) {
                String last = merged.get(merged.size() - 1);
                boolean tiny = p.length() <= 12 || last.length() <= 12;
                if (tiny && last.length() + 1 + p.length() <= maxChars) {
                    merged.set(merged.size() - 1, last + " " + p);
                    continue;
                }
            }
            merged.add(p);
        }
        return merged;
    }

    private static void splitWords(String clause, int maxChars, List<String> out) {
        if (clause.isEmpty()) return;
        if (clause.length() <= maxChars) {
            out.add(clause);
            return;
        }
        String[] words = clause.split(" ");
        // Even pieces: n parts of about the same length rather than one full line and a stub.
        int parts = (int) Math.ceil(clause.length() / (double) maxChars);
        int target = (int) Math.ceil(clause.length() / (double) parts);
        StringBuilder cur = new StringBuilder();
        for (String w : words) {
            int next = cur.length() + 1 + w.length();
            if (cur.length() > 0 && (next > maxChars || cur.length() >= target)) {
                out.add(cur.toString());
                cur.setLength(0);
            }
            if (cur.length() > 0) cur.append(' ');
            cur.append(w);
        }
        if (cur.length() > 0) out.add(cur.toString());
    }

    /**
     * Start and end second of each phrase inside a scene of the given length: time is shared by the number of
     * characters (plus a little for the pause at each break), so the words follow the voice closely enough.
     */
    static List<double[]> timings(List<String> phrases, double dur) {
        List<double[]> out = new ArrayList<>();
        if (phrases.isEmpty()) return out;
        double total = 0;
        for (String p : phrases) total += p.length() + 4;
        double t = 0;
        for (int i = 0; i < phrases.size(); i++) {
            double len = dur * (phrases.get(i).length() + 4) / total;
            double end = i == phrases.size() - 1 ? dur : t + len;
            out.add(new double[]{t, end});
            t = end;
        }
        return out;
    }

    /** Draws one phrase as a bottom subtitle on a transparent PNG of w x h. */
    static void render(String phrase, int w, int h, Path out) throws IOException {
        ImageIO.write(draw(phrase, w, h), "png", out.toFile());
    }

    static BufferedImage draw(String phrase, int w, int h) {
        System.setProperty("java.awt.headless", "true");
        String text = Normalizer.normalize(phrase == null ? "" : phrase.trim(), Normalizer.Form.NFC);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        if (text.isEmpty()) return img;
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        FontRenderContext frc = g.getFontRenderContext();

        // 16:9 / 1:1: near the bottom edge, like TV subtitles. 9:16: just above TikTok's caption area, so the
        // account name and description never cover it (see PhoneSafeArea).
        boolean portrait = h > w * 1.2;
        double maxW = w * (portrait ? 2 * (PhoneSafeArea.RIGHT - 0.5) : 0.84);
        double bottomY = h * (portrait ? PhoneSafeArea.BOTTOM : 0.92);
        float size = Math.round(Math.min(w, h) * (portrait ? 0.040 : 0.042));

        Font font = ScriptOverlay.pickFont(text).deriveFont(Font.PLAIN, size);
        List<String> lines = ScriptOverlay.wrap(text, font, frc, maxW);
        // A phrase is cut to fit one line; if the frame is narrow it may take two, never more.
        while (lines.size() > 2 && size > Math.min(w, h) * 0.026) {
            size -= 2;
            font = font.deriveFont(size);
            lines = ScriptOverlay.wrap(text, font, frc, maxW);
        }
        double lineH = size * 1.32;
        double padX = size * 0.6, padY = size * 0.28;
        double textW = 0;
        for (String l : lines) textW = Math.max(textW, font.createGlyphVector(frc, l).getLogicalBounds().getWidth());
        double boxW = textW + 2 * padX, boxH = lines.size() * lineH + 2 * padY;
        double boxX = (w - boxW) / 2, boxY = bottomY - boxH;

        g.setColor(new Color(0, 0, 0, 150));
        float r = size * 0.35f;
        g.fill(new RoundRectangle2D.Double(boxX, boxY, boxW, boxH, r, r));

        double y = boxY + padY;
        for (String l : lines) {
            GlyphVector gv = font.createGlyphVector(frc, l);
            double lw = gv.getLogicalBounds().getWidth();
            float x = (float) ((w - lw) / 2);
            float base = (float) (y + (lineH + size * 0.72) / 2);
            g.setColor(new Color(0, 0, 0, 140));
            g.fill(gv.getOutline(x, base + size * 0.04f));
            g.setColor(Color.WHITE);
            g.fill(gv.getOutline(x, base));
            y += lineH;
        }
        g.dispose();
        return img;
    }
}
