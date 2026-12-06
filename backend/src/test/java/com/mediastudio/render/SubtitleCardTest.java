package com.mediastudio.render;

import com.mediastudio.project.Project;
import com.mediastudio.project.Scene;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SubtitleCardTest {

    @Test
    void phrasesStayShortAndKeepEveryWordInOrder() {
        String text = "Âm 50 độ C. Không điện, không lò sưởi, không quần áo giữ nhiệt hiện đại. Vậy mà người Inuit vẫn sống sót "
                + "qua những mùa đông dài hàng tháng trời trong những túp lều làm hoàn toàn bằng tuyết. Bằng cách nào?";
        List<String> ph = SubtitleCard.phrases(text, SubtitleCard.MAX_CHARS);
        assertTrue(ph.size() >= 4, ph.toString());
        for (String p : ph) assertTrue(p.length() <= SubtitleCard.MAX_CHARS, p);
        assertEquals(text.replaceAll("\\s+", " "), String.join(" ", ph));
    }

    @Test
    void shortNarrationIsOnePhraseAndTinyPiecesAreGlued() {
        assertEquals(List.of("Bằng cách nào?"), SubtitleCard.phrases("  Bằng cách nào? ", 48));
        assertEquals(List.of("Nhưng, họ đã làm được."), SubtitleCard.phrases("Nhưng, họ đã làm được.", 48));
        assertTrue(SubtitleCard.phrases("", 48).isEmpty());
        assertTrue(SubtitleCard.phrases(null, 48).isEmpty());
    }

    @Test
    void timingsCoverTheWholeSceneWithoutGaps() {
        List<String> ph = List.of("Một câu khá dài để đọc lâu hơn hẳn", "Ngắn");
        List<double[]> t = SubtitleCard.timings(ph, 6.0);
        assertEquals(0.0, t.get(0)[0], 1e-9);
        assertEquals(t.get(0)[1], t.get(1)[0], 1e-9);
        assertEquals(6.0, t.get(1)[1], 1e-9);
        assertTrue(t.get(0)[1] - t.get(0)[0] > t.get(1)[1] - t.get(1)[0]);
    }

    @Test
    void subtitleSitsAtTheBottomCentre() {
        BufferedImage img = SubtitleCard.draw("Người Inuit dựng lều tuyết trong hai giờ", 1920, 1080);
        int top = Integer.MAX_VALUE, bottom = -1, left = Integer.MAX_VALUE, right = -1;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                if ((img.getRGB(x, y) >>> 24) > 0) {
                    top = Math.min(top, y); bottom = Math.max(bottom, y);
                    left = Math.min(left, x); right = Math.max(right, x);
                }
            }
        }
        assertTrue(top > 1080 * 0.75, "top " + top);
        assertTrue(bottom <= 1080 * 0.93, "bottom " + bottom);
        assertEquals(1920 / 2.0, (left + right) / 2.0, 3);
    }

    @Test
    void portraitSubtitleStaysAboveTikToksCaption() {
        BufferedImage img = SubtitleCard.draw("Người Inuit dựng lều tuyết trong hai giờ đồng hồ", 1080, 1920);
        int bottom = -1;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x += 4) if ((img.getRGB(x, y) >>> 24) > 0) bottom = y;
        }
        assertTrue(bottom >= 0 && bottom <= 1920 * PhoneSafeArea.BOTTOM + 1, "bottom " + bottom);
    }

    @Test
    void srtFollowsThePhrasesWithBottomSubtitles() {
        Project p = new Project();
        Scene a = new Scene();
        a.narration = "Âm 50 độ C. Không điện, không lò sưởi, không quần áo giữ nhiệt hiện đại.";
        Scene b = new Scene();
        b.narration = "Bằng cách nào?";
        p.scenes.add(a);
        p.scenes.add(b);
        List<double[]> tl = List.of(new double[]{0, 5}, new double[]{5, 7});
        assertEquals(2, RenderService.srt(p, tl).split("\n\n").length);
        p.textStyle = "bottom";
        String srt = RenderService.srt(p, tl);
        assertTrue(srt.split("\n\n").length >= 3, srt);
        assertTrue(srt.contains("00:00:00,000 --> "), srt);
        assertTrue(srt.contains("00:00:05,000 --> 00:00:07,000\nBằng cách nào?"), srt);
    }

    @Test
    void sceneTextWithoutDotsForSubtitles() {
        Project p = new Project();
        p.scriptMode = true;
        Scene a = new Scene();
        a.narration = "Họ dựng lều bằng tuyết.";
        Scene b = new Scene();
        b.narration = "Cuối cùng.";
        p.scenes.add(a);
        p.scenes.add(b);
        assertEquals("Họ dựng lều bằng tuyết...", RenderService.sceneText(p, 0, false));
        p.textStyle = "bottom";
        assertEquals("Họ dựng lều bằng tuyết.", RenderService.sceneText(p, 0, false));
        p.scriptMode = false;
        assertEquals("", RenderService.sceneText(p, 0, false));
        assertEquals("Họ dựng lều bằng tuyết.", RenderService.sceneText(p, 0, true));
    }
}
