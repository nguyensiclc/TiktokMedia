package com.mediastudio.render;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class BoldCaptionTest {

    /** Pixels whose colour is the highlight yellow. */
    private static int yellow(BufferedImage im) {
        int n = 0;
        int hy = ScriptOverlay.HIGHLIGHT.getRGB() & 0xffffff;
        for (int y = 0; y < im.getHeight(); y++) for (int x = 0; x < im.getWidth(); x++) {
            int p = im.getRGB(x, y);
            if ((p >>> 24) == 255 && (p & 0xffffff) == hy) n++;
        }
        return n;
    }

    @Test
    void numbersAndKeyWordsAreYellowTheRestIsNot(@TempDir Path dir) throws Exception {
        Path plain = dir.resolve("a.png"), keyed = dir.resolve("b.png"), number = dir.resolve("c.png");
        ScriptOverlay.renderBold("So the family moved in with the animals.", null, 540, 960, null, plain);
        ScriptOverlay.renderBold("So the family cows moved in.", "cows", 540, 960, null, keyed);
        ScriptOverlay.renderBold("Winters hit minus 22°F for months.", null, 540, 960, null, number);
        assertEquals(0, yellow(ImageIO.read(plain.toFile())), "no key word, no yellow");
        assertTrue(yellow(ImageIO.read(keyed.toFile())) > 50, "the key word is yellow");
        assertTrue(yellow(ImageIO.read(number.toFile())) > 50, "numbers are yellow");
    }

    @Test
    void keyWordsMatchWithoutPunctuationOrCase() {
        assertEquals("cows", ScriptOverlay.norm("Cows,"));
        assertEquals("22°", ScriptOverlay.norm("22°!"));
    }

    @Test
    void boldCaptionsSitLowAndSmall(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        java.nio.file.Path out = dir.resolve("low.png");
        ScriptOverlay.renderBold("Over 2,000 years ago, the poet Catullus mocked a man for rinsing with urine.",
                null, 1080, 1920, null, out);
        java.awt.image.BufferedImage im = ImageIO.read(out.toFile());
        int top = im.getHeight(), bottom = 0;
        for (int y = 0; y < im.getHeight(); y++)
            for (int x = 0; x < im.getWidth(); x += 2)
                if ((im.getRGB(x, y) >>> 24) > 0) { top = Math.min(top, y); bottom = Math.max(bottom, y); }
        assertTrue(top > 1920 * 0.60, "the words stay in the lower part, off the picture: top " + top);
        assertTrue(bottom < 1920 * 0.80, "above the Shorts title and buttons: bottom " + bottom);
    }

    @Test
    void keyPhrasesAreMatchedAsAWhole() {
        boolean[] h = ScriptOverlay.highlights("The builders weren't slaves. They got paid, in beer.", "weren't slaves, in beer");
        assertArrayEquals(new boolean[]{false, false, true, true, false, false, false, true, true}, h);
        boolean[] lone = ScriptOverlay.highlights("Sail in with a book, leave in a hurry.", "in beer");
        for (boolean b : lone) assertFalse(b, "a lone \"in\" is not yellow");
        assertTrue(ScriptOverlay.highlights("about 10,000 workers", null)[1], "numbers are yellow");
    }
}
