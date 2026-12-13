package com.mediastudio.agent;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;

/**
 * Removes the small "✦" sparkle that Google Flow / Gemini stamps in the bottom-right corner of generated pictures.
 * The mark is white blended with a fixed alpha mask at a fixed place (centre 97 px from the right and bottom edges,
 * ~48 px wide), so the original pixels are recovered exactly by reversing the blend:
 * original = (seen - alpha * 255) / (1 - alpha). Pictures without the mark are left untouched.
 */
public final class GeminiWatermark {
    private GeminiWatermark() {}

    static final int SIZE = 72;   // mask box, centred on the sparkle
    static final int OFFSET = 97; // centre distance from the right / bottom edge
    /** The newer, stronger and slightly bigger mark sits 128 px from the edges and has its own mask. */
    static final int OFFSET_768 = 128;
    private static final String RESOURCE = "/gemini-sparkle-alpha.png", RESOURCE_768 = "/gemini-sparkle-alpha-768.png";
    private static volatile float[][] mask, mask768;

    /** Cleans a picture file saved from Google Flow in place; a video or a picture without the mark is left alone. */
    public static void cleanFile(Path f) {
        String n = f.getFileName().toString().toLowerCase();
        if (!(n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".webp"))) return;
        try {
            byte[] in = Files.readAllBytes(f), out = clean(in);
            if (out != in) Files.write(f, out);
        } catch (IOException ignored) {
        }
    }

    /** For pictures downloaded from Google Flow: the cleaned image bytes in the same format, or the input. */
    public static byte[] clean(byte[] data) {
        try {
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(data));
            if (img == null || !remove(img, true)) return data;
            String fmt = data.length > 3 && (data[0] & 0xff) == 0x89 && data[1] == 'P' ? "png" : "jpg";
            ByteArrayOutputStream out = new ByteArrayOutputStream(data.length);
            if ("jpg".equals(fmt)) {
                var writer = ImageIO.getImageWritersByFormatName("jpg").next();
                var param = writer.getDefaultWriteParam();
                param.setCompressionMode(javax.imageio.ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(0.95f);
                try (var ios = ImageIO.createImageOutputStream(out)) {
                    writer.setOutput(ios);
                    writer.write(null, new javax.imageio.IIOImage(rgb(img), null, null), param);
                } finally {
                    writer.dispose();
                }
            } else {
                ImageIO.write(img, "png", out);
            }
            return out.toByteArray();
        } catch (Exception e) {
            return data; // never lose a picture over this
        }
    }

    /** Reverses the blend in place. @return false when the picture does not carry the mark */
    static boolean remove(BufferedImage img, boolean fromFlow) throws IOException {
        // two marks are known: the older one 97 px from the edges, and a stronger one 128 px in (Flow, late 2026);
        // the mark can also sit a pixel or two off: use the mask and placement where reversing it works best
        // On dark, busy corners the wrong mask can fit the outline test better, so each mask's best placement is
        // found on its own; among those that pass, the one with the brightest lift wins (the mark is white: the
        // real one always brightens what is under it, a wrong placement does not).
        double limit = fromFlow ? 1.3 : 0.8, bestLift = -Double.MAX_VALUE;
        int x0 = -1, y0 = -1;
        float[][] a = null;
        for (int v = 0; v < 2; v++) {
            float[][] m = v == 0 ? mask() : mask768();
            int off = v == 0 ? OFFSET : OFFSET_768;
            int bx = img.getWidth() - off - SIZE / 2, by = img.getHeight() - off - SIZE / 2;
            double vb = Double.MAX_VALUE;
            int vx = -1, vy = -1;
            for (int dy = -3; dy <= 3; dy++) {
                for (int dx = -3; dx <= 3; dx++) {
                    int x = bx + dx, y = by + dy;
                    if (x < 0 || y < 0 || x + SIZE > img.getWidth() || y + SIZE > img.getHeight()) continue;
                    double r = edgeRatio(img, m, x, y);
                    if (r < vb) { vb = r; vx = x; vy = y; }
                }
            }
            // Flow pictures always carry the mark, so a lenient limit is used (on light, busy corners the outline
            // test is weak: 0.84-1.17 for real marks). Pictures from elsewhere measured 1.16-5.8 with no mark.
            if (vx < 0 || !(vb < limit)) continue;
            double lift = lift(img, m, vx, vy);
            if (lift > bestLift) { bestLift = lift; x0 = vx; y0 = vy; a = m; }
        }
        if (x0 < 0) return false;
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                float al = a[y][x];
                if (al <= 0) continue;
                int p = img.getRGB(x0 + x, y0 + y);
                float k = Math.max(1 - al, 0.05f);
                int r = fix((p >> 16) & 255, al, k), g = fix((p >> 8) & 255, al, k), b = fix(p & 255, al, k);
                img.setRGB(x0 + x, y0 + y, (p & 0xff000000) | (r << 16) | (g << 8) | b);
            }
        }
        // A picture made from a marked reference picture can carry a second sparkle painted into the picture itself:
        // that one is not a blend, so it cannot be reversed. If the spot is still clearly brighter, fill it from
        // its surroundings instead.
        if (fromFlow && lift(img, a, x0, y0) > RESIDUAL_LIFT) fill(img, a, x0, y0);
        return true;
    }

    /** Brightness left under the mask after reversing (in levels of 255) that means a painted-in sparkle remains. */
    static final double RESIDUAL_LIFT = 20;

    /** Paints over the mask's shape (grown by 2 px) by smoothing in the colours around it. */
    static void fill(BufferedImage img, float[][] a, int x0, int y0) {
        boolean[][] hole = new boolean[SIZE][SIZE];
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                if (a[y][x] <= 0.02f) continue;
                for (int dy = -2; dy <= 2; dy++) {
                    for (int dx = -2; dx <= 2; dx++) {
                        int yy = y + dy, xx = x + dx;
                        if (yy > 0 && xx > 0 && yy < SIZE - 1 && xx < SIZE - 1) hole[yy][xx] = true;
                    }
                }
            }
        }
        double[][][] c = new double[3][SIZE][SIZE];
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                int p = img.getRGB(x0 + x, y0 + y);
                for (int k = 0; k < 3; k++) c[k][y][x] = (p >> (16 - 8 * k)) & 255;
            }
        }
        for (int it = 0; it < 400; it++) {
            for (int y = 1; y < SIZE - 1; y++) {
                for (int x = 1; x < SIZE - 1; x++) {
                    if (!hole[y][x]) continue;
                    for (int k = 0; k < 3; k++) {
                        c[k][y][x] = (c[k][y - 1][x] + c[k][y + 1][x] + c[k][y][x - 1] + c[k][y][x + 1]) / 4;
                    }
                }
            }
        }
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                if (!hole[y][x]) continue;
                int p = img.getRGB(x0 + x, y0 + y);
                int r = (int) Math.round(c[0][y][x]), g = (int) Math.round(c[1][y][x]), b = (int) Math.round(c[2][y][x]);
                img.setRGB(x0 + x, y0 + y, (p & 0xff000000) | (r << 16) | (g << 8) | b);
            }
        }
    }

    /** Mean brightness under the mask's solid part minus the mean around it, in the box at (x0, y0). */
    static double lift(BufferedImage img, float[][] a, int x0, int y0) {
        double in = 0, out = 0;
        int ni = 0, no = 0;
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                int p = img.getRGB(x0 + x, y0 + y);
                double l = 0.299 * ((p >> 16) & 255) + 0.587 * ((p >> 8) & 255) + 0.114 * (p & 255);
                if (a[y][x] > 0.15f) { in += l; ni++; } else if (a[y][x] < 0.01f) { out += l; no++; }
            }
        }
        return ni == 0 || no == 0 ? 0 : in / ni - out / no;
    }

    private static int fix(int seen, float al, float k) {
        return Math.max(0, Math.min(255, Math.round((seen - al * 255f) / k)));
    }

    /**
     * The mark is there when reversing it makes the sparkle's outline disappear: brightness steps measured across
     * the mask's edges must drop clearly (ratio after / before well under 1). Without a mark, reversing would draw a
     * dark sparkle, so the steps grow (ratio over 1).
     */
    private static double edgeRatio(BufferedImage img, float[][] a, int x0, int y0) {
        double[][] seen = new double[SIZE][SIZE], fixed = new double[SIZE][SIZE];
        for (int y = 0; y < SIZE; y++) {
            for (int x = 0; x < SIZE; x++) {
                int p = img.getRGB(x0 + x, y0 + y);
                double l = 0.299 * ((p >> 16) & 255) + 0.587 * ((p >> 8) & 255) + 0.114 * (p & 255);
                double al = a[y][x];
                seen[y][x] = l;
                fixed[y][x] = Math.max(0, Math.min(255, (l - al * 255) / Math.max(1 - al, 0.05)));
            }
        }
        double before = 0, after = 0;
        for (int y = 0; y < SIZE - 1; y++) {
            for (int x = 0; x < SIZE - 1; x++) {
                double ga = Math.abs(a[y][x + 1] - a[y][x]) + Math.abs(a[y + 1][x] - a[y][x]);
                if (ga < 0.02) continue;
                before += ga * (Math.abs(seen[y][x + 1] - seen[y][x]) + Math.abs(seen[y + 1][x] - seen[y][x]));
                after += ga * (Math.abs(fixed[y][x + 1] - fixed[y][x]) + Math.abs(fixed[y + 1][x] - fixed[y][x]));
            }
        }
        return before > 1e-6 ? after / before : Double.MAX_VALUE;
    }

    private static float[][] mask() throws IOException {
        float[][] m = mask;
        return m != null ? m : (mask = load(RESOURCE));
    }

    private static float[][] mask768() throws IOException {
        float[][] m = mask768;
        return m != null ? m : (mask768 = load(RESOURCE_768));
    }

    private static float[][] load(String resource) throws IOException {
        try (InputStream in = GeminiWatermark.class.getResourceAsStream(resource)) {
            if (in == null) throw new IOException("thiếu " + resource);
            BufferedImage im = ImageIO.read(in);
            float[][] m = new float[SIZE][SIZE];
            for (int y = 0; y < SIZE; y++) for (int x = 0; x < SIZE; x++) m[y][x] = im.getRaster().getSample(x, y, 0) / 255f;
            return m;
        }
    }

    private static BufferedImage rgb(BufferedImage img) {
        if (img.getType() == BufferedImage.TYPE_INT_RGB) return img;
        BufferedImage r = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_RGB);
        var g = r.createGraphics();
        g.drawImage(img, 0, 0, null);
        g.dispose();
        return r;
    }

    /**
     * Builds the alpha mask from a picture whose corner behind the sparkle is plain and dark (run once):
     * java GeminiWatermark.java build &lt;dark.jpg&gt; &lt;mask.png&gt;  |  java GeminiWatermark.java test &lt;mask.png&gt; &lt;in&gt; &lt;out.png&gt;
     */
    public static void main(String[] args) throws Exception {
        if ("build".equals(args[0])) {
            // several dark samples: per-pixel median of their alpha estimates drops stars and JPEG noise
            int nImg = args.length - 2;
            double[][][] all = new double[nImg][SIZE][SIZE];
            double bg = 0;
            for (int k = 0; k < nImg; k++) {
                BufferedImage im = ImageIO.read(Path.of(args[1 + k]).toFile());
                int x0 = im.getWidth() - OFFSET - SIZE / 2, y0 = im.getHeight() - OFFSET - SIZE / 2;
                double[][] lum = new double[SIZE][SIZE];
                java.util.List<Double> ring = new java.util.ArrayList<>();
                for (int y = 0; y < SIZE; y++) for (int x = 0; x < SIZE; x++) {
                    int p = im.getRGB(x0 + x, y0 + y);
                    lum[y][x] = (((p >> 16) & 255) + ((p >> 8) & 255) + (p & 255)) / 3.0;
                    if (x < 4 || y < 4 || x >= SIZE - 4 || y >= SIZE - 4) ring.add(lum[y][x]);
                }
                ring.sort(null);
                double b = ring.get(ring.size() / 2);
                bg += b / nImg;
                for (int y = 0; y < SIZE; y++) for (int x = 0; x < SIZE; x++) all[k][y][x] = (lum[y][x] - b) / (255 - b);
            }
            double[][] al = new double[SIZE][SIZE];
            for (int y = 0; y < SIZE; y++) for (int x = 0; x < SIZE; x++) {
                double[] v = new double[nImg];
                for (int k = 0; k < nImg; k++) v[k] = all[k][y][x];
                java.util.Arrays.sort(v);
                double med = nImg % 2 == 1 ? v[nImg / 2] : (v[nImg / 2 - 1] + v[nImg / 2]) / 2;
                al[y][x] = Math.max(0, Math.min(1, med));
            }
            // keep the sparkle only: region connected to the centre (> 0.08) plus a 1 px soft edge
            boolean[][] keep = new boolean[SIZE][SIZE];
            ArrayDeque<int[]> q = new ArrayDeque<>();
            q.add(new int[]{SIZE / 2, SIZE / 2});
            while (!q.isEmpty()) {
                int[] c = q.poll();
                int y = c[0], x = c[1];
                if (y < 0 || x < 0 || y >= SIZE || x >= SIZE || keep[y][x] || al[y][x] <= 0.08) continue;
                keep[y][x] = true;
                q.add(new int[]{y + 1, x}); q.add(new int[]{y - 1, x}); q.add(new int[]{y, x + 1}); q.add(new int[]{y, x - 1});
            }
            BufferedImage out = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_BYTE_GRAY);
            int count = 0;
            double max = 0;
            for (int y = 0; y < SIZE; y++) for (int x = 0; x < SIZE; x++) {
                boolean near = keep[y][x];
                for (int dy = -1; dy <= 1 && !near; dy++) for (int dx = -1; dx <= 1 && !near; dx++) {
                    int yy = y + dy, xx = x + dx;
                    near = yy >= 0 && xx >= 0 && yy < SIZE && xx < SIZE && keep[yy][xx];
                }
                double v = near ? al[y][x] : 0;
                if (v > 0) count++;
                max = Math.max(max, v);
                int g = (int) Math.round(v * 255);
                out.getRaster().setSample(x, y, 0, g);
            }
            ImageIO.write(out, "png", Path.of(args[args.length - 1]).toFile());
            System.out.printf("bg=%.1f maxAlpha=%.3f pixels=%d%n", bg, max, count);
        } else {
            BufferedImage m = ImageIO.read(Path.of(args[1]).toFile());
            float[][] a = new float[SIZE][SIZE];
            for (int y = 0; y < SIZE; y++) for (int x = 0; x < SIZE; x++) a[y][x] = m.getRaster().getSample(x, y, 0) / 255f;
            mask = a;
            BufferedImage img = ImageIO.read(Path.of(args[2]).toFile());
            boolean done = remove(img, true);
            int x0 = img.getWidth() - OFFSET - SIZE / 2 - 64, y0 = img.getHeight() - OFFSET - SIZE / 2 - 64;
            BufferedImage crop = img.getSubimage(x0, y0, img.getWidth() - x0, img.getHeight() - y0);
            BufferedImage big = new BufferedImage(600, 600, BufferedImage.TYPE_INT_RGB);
            var g = big.createGraphics();
            g.drawImage(crop, 0, 0, 600, 600, null);
            g.dispose();
            ImageIO.write(big, "png", Path.of(args[3]).toFile());
            System.out.println("removed=" + done);
            Files.size(Path.of(args[3]));
        }
    }
}
