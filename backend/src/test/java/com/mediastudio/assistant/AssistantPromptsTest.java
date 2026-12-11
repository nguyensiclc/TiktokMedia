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
        // YouTube videos are vertical too: "đăng YouTube" must not switch to 16:9
        assertTrue(AssistantPrompts.SYSTEM.contains("KỂ CẢ video đăng YouTube"));
        assertFalse(AssistantPrompts.SYSTEM.contains("thường để 16:9"));
        // a new post starts with the user picking one of the three kinds
        assertTrue(AssistantPrompts.SYSTEM.contains("PHẢI xác nhận đúng 1 trong 3 loại")
                && AssistantPrompts.SYSTEM.contains("\"tiktok-slides\"")
                && AssistantPrompts.SYSTEM.contains("target:\"tiktok\"|\"youtube\" (BẮT BUỘC"));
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

    @Test
    void oneSentenceGivesKindTopicAndChannel() {
        String s = AssistantPrompts.SYSTEM;
        assertTrue(s.contains("MỘT CÂU: LOẠI – CHỦ ĐỀ – KÊNH"));
        assertTrue(s.contains("GET /api/channels"));
        assertTrue(s.contains("POST /api/projects {name, kind, channelId?}"));
        // each kind is posted its own way, on the chosen channel
        assertTrue(s.contains("tiktok/studio-video"));
        assertTrue(s.contains("Anh đã NÓI RÕ loại thì coi như đã xác nhận"));
        // the plan still comes first
        assertTrue(s.contains("KÊNH ĐĂNG: tên kênh"));
    }
}
