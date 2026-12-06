package com.mediastudio.assistant;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AssistantPromptsTest {

    @Test
    void asksForAPlanBeforeMakingAnything() {
        assertTrue(AssistantPrompts.SYSTEM.contains("LẬP KẾ HOẠCH TRƯỚC, ANH DUYỆT MỚI LÀM"));
        assertTrue(AssistantPrompts.SYSTEM.contains("chỉ chạy SAU KHI anh đã duyệt kế hoạch"));
    }

    @Test
    void oldTimeLifeIsAlwaysStickFiguresAndVideosAreVertical() {
        assertTrue(AssistantPrompts.SYSTEM.contains("NGƯỜI VIỆT xưa"));
        assertTrue(AssistantPrompts.SYSTEM.contains("mọi dự án mặc định aspect \"9:16\""));
        assertFalse(AssistantPrompts.SYSTEM.contains("mặc định aspect \"16:9\""));
    }

    @Test
    void knowsHowToPostToYoutubeAndAsksBeforePublic() {
        assertTrue(AssistantPrompts.SYSTEM.contains("/youtube/post"));
        assertTrue(AssistantPrompts.SYSTEM.contains("đăng YouTube công khai hoặc lên lịch"));
        assertTrue(AssistantPrompts.SYSTEM.contains("đăng PRIVATE"));
    }

    @Test
    void historyVideosAim160SecondsAndLongWarsBecomeSeries() {
        assertTrue(AssistantPrompts.SYSTEM.contains("160 GIÂY"));
        assertTrue(AssistantPrompts.SYSTEM.contains("VIDEO LỊCH SỬ NHIỀU PHẦN"));
        assertTrue(AssistantPrompts.SYSTEM.contains("part:k, parts:N, seriesPlan"));
    }
}
