package com.mediastudio.render;

import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SubjectCropTest {

    @Test
    void theMainFacesMakeTheBandAndCrowdFacesDoNot() {
        List<SubjectFinder.Box> boxes = SubjectFinder.parse("""
                face 0.4278 0.1951 0.1248 0.0702 0.827
                face 0.1000 0.7000 0.0200 0.0150 0.700
                human 0.2970 0.1610 0.6948 0.7356 0.637
                """);
        double[] band = SubjectFinder.keepBand(boxes);
        assertEquals(0.1951 - 0.0702 * 0.7, band[0], 1e-6);
        assertEquals(0.1951 + 0.0702 * 1.25, band[1], 1e-6);
    }

    @Test
    void withoutFacesThePersonsHeadThenTheSalientObjectIsKept() {
        double[] person = SubjectFinder.keepBand(SubjectFinder.parse("human 0.3 0.20 0.4 0.6 0.7"));
        assertEquals(0.18, person[0], 1e-6);
        double[] object = SubjectFinder.keepBand(SubjectFinder.parse("object 0.41 0.17 0.53 0.62 0.63"));
        assertEquals(0.15, object[0], 1e-6);
        assertNull(SubjectFinder.keepBand(SubjectFinder.parse("object 0.4 0.2 0.5 0.6 0.3")));
    }

    @Test
    void theCropNeverCutsTheFaceOff() {
        // tall picture whose detail (lots of edges) is all at the bottom: plain cropping would trim the top away
        BufferedImage im = new BufferedImage(100, 400, BufferedImage.TYPE_INT_RGB);
        for (int y = 200; y < 400; y++) for (int x = 0; x < 100; x++) im.setRGB(x, y, ((x + y) % 2) == 0 ? 0xFFFFFF : 0);
        int plain = SlideCard.bestCrop(im, 1.0, 250, 150);
        assertTrue(plain > 100, "detail pulls the crop down: " + plain);
        double[] face = {0.15, 0.30}; // rows 60..120
        int off = SlideCard.bestCrop(im, 1.0, 250, 150, face, 10);
        assertTrue(off <= 60 - 10 && off + 150 >= 120, "face in view: " + off);
    }
}
