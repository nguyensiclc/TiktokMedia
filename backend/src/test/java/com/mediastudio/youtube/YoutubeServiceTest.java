package com.mediastudio.youtube;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class YoutubeServiceTest {
    @Test
    void timestampsUseYoutubeFormat() {
        assertEquals("0:00", YoutubeService.timestamp(0));
        assertEquals("1:05", YoutubeService.timestamp(65.9));
        assertEquals("1:02:03", YoutubeService.timestamp(3723));
    }

    @Test
    void chaptersStartAtZeroDropCloseOnesAndNeedThree() {
        List<Double> starts = List.of(0.0, 4.0, 30.0, 35.0, 70.0, 100.0); // 5 scenes + total
        List<String> lines = YoutubeService.chapterLines(List.of(
                new String[]{"2", "Mở đầu"}, new String[]{"3", "Phần A"}, new String[]{"4", "Quá gần"},
                new String[]{"5", "Kết"}), starts);
        assertEquals(List.of("0:00 Mở đầu", "0:30 Phần A", "1:10 Kết"), lines);
        assertTrue(YoutubeService.chapterLines(List.of(new String[]{"1", "A"}, new String[]{"3", "B"}), starts).isEmpty());
    }

    @Test
    void descriptionHasSectionsAndNoAngleBrackets() {
        String d = YoutubeService.description("🌀 Mở <đầu>", List.of("0:00 A", "0:30 B", "1:10 C"), "", List.of("Hang Lascaux"),
                "🎨 Ghi chú.", "🔔 Đăng ký kênh.", List.of("#xuyenkhongcungque", "#lichsu"));
        assertTrue(d.startsWith("🌀 Mở ‹đầu›"));
        assertTrue(d.contains("⏱️ Nội dung:\n0:00 A\n0:30 B"));
        assertTrue(d.contains("📍 Nhắc đến trong video:\n• Hang Lascaux"));
        assertTrue(d.endsWith("#xuyenkhongcungque #lichsu"));
    }

    @Test
    void tagsAreDedupedAndCommaFree() {
        assertEquals("người tiền sử, kỷ băng hà", YoutubeService.joinTags(List.of("người tiền sử", "kỷ băng hà", "người tiền sử", " ")));
    }

    @Test
    void postPromptNeverSolvesChecksAndSchedulesInVietnamTime() {
        String p = YoutubeService.postPrompt("/v.mp4", null, "/v.srt", "T", "D", "a, b", "SCHEDULE", "2026-12-08 19:00", true);
        assertTrue(p.contains("do NOT try to solve it"));
        assertTrue(p.contains("08/12/2026"));
        assertTrue(p.contains("leave YouTube's automatic one"));
        assertTrue(p.contains("Never upload the video more than once"));
    }
}
