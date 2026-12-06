package com.mediastudio.youtube;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.*;
import java.awt.font.GlyphVector;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;

/**
 * A YouTube thumbnail: the picture filled to 1280x720 and up to two lines of big text (a short number / word in white,
 * a short question in yellow) with thick dark outlines, in the top half of one side. The text is drawn here, never by
 * the image model, so Vietnamese accents are always right. Saved as JPG (well under YouTube's 2 MB limit).
 */
final class YoutubeThumbnail {
    private YoutubeThumbnail() {}

    static final int W = 1280, H = 720;
    /** Rounded heavy fonts first (friendly look), then anything with Vietnamese accents. */
    private static final String[] FONT_FILES = {
            "/System/Library/Fonts/SFNSRounded.ttf",
            "C:\\Windows\\Fonts\\arialbd.ttf",
            "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"};

    static BufferedImage draw(BufferedImage picture, String big, String small, String side) {
        System.setProperty("java.awt.headless", "true");
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        // cover-fit the picture
        double sc = Math.max((double) W / picture.getWidth(), (double) H / picture.getHeight());
        int pw = (int) Math.round(picture.getWidth() * sc), ph = (int) Math.round(picture.getHeight() * sc);
        g.drawImage(picture, (W - pw) / 2, (H - ph) / 2, pw, ph, null);

        String a = clean(big), b = clean(small);
        double cx = "left".equals(side) ? W * 0.27 : W * 0.73;
        double maxW = W * 0.44;
        Font base = font(a + b);
        int y = 165;
        if (!a.isEmpty()) {
            Font f = fit(g, base, a, 170f, maxW);
            text(g, f, a, cx, y, Color.WHITE, new Color(0x0b, 0x1a, 0x3a), f.getSize2D() * 0.15f);
            y += Math.round(f.getSize2D() * 0.62f);
        }
        if (!b.isEmpty()) {
            Font f = fit(g, base, b, 84f, maxW);
            text(g, f, b, cx, a.isEmpty() ? y : y + Math.round(f.getSize2D() * 0.62f), new Color(0xff, 0xd2, 0x2e),
                    new Color(0x2a, 0x10, 0x00), f.getSize2D() * 0.21f);
        }
        g.dispose();
        return img;
    }

    static void render(Path picture, String big, String small, String side, Path out) throws IOException {
        BufferedImage src = ImageIO.read(picture.toFile());
        if (src == null) throw new IOException("không đọc được ảnh nền " + picture.getFileName());
        BufferedImage img = draw(src, big, small, side);
        ImageWriter w = ImageIO.getImageWritersByFormatName("jpg").next();
        ImageWriteParam p = w.getDefaultWriteParam();
        p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        p.setCompressionQuality(0.9f);
        Files.deleteIfExists(out);
        try (ImageOutputStream os = ImageIO.createImageOutputStream(out.toFile())) {
            w.setOutput(os);
            w.write(null, new IIOImage(img, null, null), p);
        } finally {
            w.dispose();
        }
    }

    static String clean(String s) {
        return s == null ? "" : Normalizer.normalize(s.replace('\n', ' ').trim(), Normalizer.Form.NFC).toUpperCase(java.util.Locale.ROOT);
    }

    private static Font font(String text) {
        for (String f : FONT_FILES) {
            File file = new File(f);
            if (!file.isFile()) continue;
            try {
                Font font = Font.createFont(Font.TRUETYPE_FONT, file).deriveFont(Font.BOLD, 100f);
                if (font.canDisplayUpTo(text) == -1) return font;
            } catch (Exception ignored) {
            }
        }
        return new Font(Font.SANS_SERIF, Font.BOLD, 100);
    }

    /** The given size, smaller when the line would be wider than maxW. */
    private static Font fit(Graphics2D g, Font base, String t, float size, double maxW) {
        Font f = base.deriveFont(Font.BOLD, size);
        double w = f.createGlyphVector(g.getFontRenderContext(), t).getLogicalBounds().getWidth();
        return w <= maxW ? f : base.deriveFont(Font.BOLD, (float) Math.max(36, size * maxW / w));
    }

    private static void text(Graphics2D g, Font f, String t, double cx, int baseline, Color fill, Color edge, float sw) {
        GlyphVector gv = f.createGlyphVector(g.getFontRenderContext(), t);
        Rectangle2D b = gv.getLogicalBounds();
        Shape s = gv.getOutline((float) (cx - b.getWidth() / 2), baseline);
        BasicStroke stroke = new BasicStroke(sw, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
        g.setColor(new Color(0, 0, 0, 110));
        g.fill(AffineTransform.getTranslateInstance(6, 8).createTransformedShape(stroke.createStrokedShape(s)));
        g.setStroke(stroke);
        g.setColor(edge);
        g.draw(s);
        g.setStroke(new BasicStroke(sw * 0.22f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.setColor(fill);
        g.draw(s);
        g.fill(s);
    }
}
