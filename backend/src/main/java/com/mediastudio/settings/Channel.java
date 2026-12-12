package com.mediastudio.settings;

import java.util.Set;

/**
 * A YouTube or TikTok account the app posts to. Each one has its own Chrome profile, signed in once to that account,
 * so several channels can be used side by side (Playwright drives the profile of the channel a post goes to).
 */
public class Channel {
    public static final Set<String> PLATFORMS = Set.of("youtube", "tiktok");

    /** Stable id, also the profile folder name (browser-profile-&lt;id&gt;) unless profileDir is set. */
    public String id;
    /** youtube | tiktok */
    public String platform;
    /** Channel name: used in YouTube titles, descriptions and hashtags. */
    public String name = "";
    /** Language of the videos posted here: vi | en. Picks the default channel for a project of that language. */
    public String language = "vi";
    /**
     * Name of the recurring host figure in this channel's explainer videos (e.g. "Que"). Empty = Claude names one in
     * the channel's language.
     */
    public String host = "";
    /** Chrome profile folder. Empty = the default for this id (see AppSettings.profile). */
    public String profileDir = "";

    public Channel() {
    }

    public Channel(String id, String platform, String name, String language) {
        this.id = id;
        this.platform = platform;
        this.name = name == null ? "" : name;
        this.language = language;
    }

    public Channel(String id, String platform, String name, String language, String host) {
        this(id, platform, name, language);
        this.host = host;
    }

    public boolean youtube() {
        return "youtube".equals(platform);
    }
}
