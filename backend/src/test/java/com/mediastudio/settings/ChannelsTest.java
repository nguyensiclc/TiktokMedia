package com.mediastudio.settings;

import com.mediastudio.agent.AgentPromptsAccess;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ChannelsTest {

    private static AppSettings settings() {
        AppSettings s = new AppSettings();
        s.workspaceDir = "/ws";
        s.youtubeChannel = "Xuyên Không Cùng Que";
        s.youtubeChannelEn = "Time Travel with Que";
        return s;
    }

    @Test
    void builtInChannelsKeepTheProfilesUsedBefore() {
        AppSettings s = settings();
        s.normalizeChannels();
        assertEquals(List.of("youtube-vi", "youtube-en", "tiktok"), s.channels.stream().map(c -> c.id).toList());
        assertEquals("Xuyên Không Cùng Que", s.channel("youtube-vi").name);
        assertEquals(Path.of("/ws/browser-profile"), s.profile(s.channel("youtube-vi")));
        assertEquals(Path.of("/ws/browser-profile"), s.profile(s.channel("tiktok")));
        assertEquals(Path.of("/ws/browser-profile-en"), s.profile(s.channel("youtube-en")));
    }

    @Test
    void picksTheChosenChannelElseOneInTheProjectLanguage() {
        AppSettings s = settings();
        s.normalizeChannels();
        Channel second = new Channel("tt2", "tiktok", "Que English", "en");
        s.channels.add(second);
        assertEquals("youtube-en", s.channelFor("youtube", "en", null).id);
        assertEquals("youtube-vi", s.channelFor("youtube", "vi", "nope").id);
        assertEquals("tt2", s.channelFor("tiktok", "vi", "tt2").id);
        assertEquals("tt2", s.channelFor("tiktok", "en", null).id);
        // a channel of the other platform is not used
        assertEquals("youtube-vi", s.channelFor("youtube", "vi", "tt2").id);
        assertEquals(Path.of("/ws/browser-profile-tt2"), s.profile(second));
    }

    @Test
    void newChannelsGetSafeUniqueIds() {
        AppSettings s = settings();
        s.channels = new ArrayList<>();
        Channel a = new Channel(null, "tiktok", " Kênh A ", "fr");
        Channel b = new Channel("../Evil", "youtube", "B", "en");
        Channel dup = new Channel("evil", "youtube", "C", "vi");
        Channel bad = new Channel("x", "facebook", "D", "vi");
        s.channels.addAll(List.of(a, b, dup, bad));
        s.normalizeChannels();
        assertEquals(3, s.channels.size());
        assertTrue(a.id.startsWith("tiktok-"));
        assertEquals("Kênh A", a.name);
        assertEquals("vi", a.language);
        assertEquals("evil", b.id);
        assertNotEquals("evil", dup.id);
        assertTrue(dup.id.matches("[a-z0-9-]+"));
    }

    @Test
    void noChannelOfAPlatformIsAClearError() {
        AppSettings s = settings();
        s.channels = new ArrayList<>(List.of(new Channel("yt", "youtube", "Y", "vi")));
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> s.channelFor("tiktok", "vi", null));
        assertTrue(e.getMessage().contains("TikTok"));
    }

    @Test
    void eachChannelHasItsOwnHost() {
        AppSettings s = new AppSettings();
        assertEquals("Que", s.hostFor("youtube", "vi", null));
        assertEquals("", s.hostFor("youtube", "en", null));
        s.channels = new java.util.ArrayList<>(s.channelList());
        s.channels.get(1).host = " Pip ";
        s.normalizeChannels();
        assertEquals("Pip", s.hostFor("youtube", "en", null));
        assertEquals("Pip", s.hostFor("youtube", "vi", "youtube-en"));
        assertTrue(AgentPromptsAccess.rule("Pip", true).contains("always called \"Pip\""));
        assertTrue(AgentPromptsAccess.rule("", true).contains("never \"Que\""));
        assertEquals("", AgentPromptsAccess.rule("", false));
    }
}
