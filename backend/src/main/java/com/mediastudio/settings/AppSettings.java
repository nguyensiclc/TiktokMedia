package com.mediastudio.settings;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** User-editable settings, persisted to ~/.mediastudio/settings.json. */
public class AppSettings {
    /** Where projects, assets and renders live. */
    public String workspaceDir = Path.of(System.getProperty("user.home"), "MediaStudio").toString();

    // --- TikTok (Login Kit for Desktop + Content Posting API) ---
    /** From developers.tiktok.com → your app. */
    public String tiktokClientKey = "";
    public String tiktokClientSecret = "";
    /** Request video.upload (send to TikTok inbox as draft). */
    public boolean tiktokScopeUpload = true;
    /** Request video.publish (direct post; app must be approved for this scope). */
    public boolean tiktokScopePublish = false;
    /** PKCE code_challenge encoding. TikTok's desktop doc says hex SHA-256; "base64url" is RFC 7636. */
    public String tiktokPkceEncoding = "hex";

    // --- Local tools ---
    public String ffmpegPath = "ffmpeg";
    public String ffprobePath = "ffprobe";
    public String claudePath = "claude";
    /** Optional model override for Claude CLI (empty = CLI default). */
    public String claudeModel = "";
    /** Model for image analysis + storyboard writing (quality matters most here). Empty = claudeModel. */
    public String claudeModelWriting = "opus";
    /** Model of the chat assistant that drives the app (empty = claudeModel). */
    public String claudeModelAssistant = "sonnet";
    /** Telegram bot (from @BotFather) that talks to the assistant; empty = off. Env TELEGRAM_BOT_TOKEN wins. */
    public String telegramBotToken = "";
    /** Telegram user ids allowed to use the bot, comma separated. Env TELEGRAM_ALLOWED_IDS is added. */
    public String telegramAllowedIds = "";
    /** Node.js executable that runs the assistant's app tool (MCP server). */
    public String nodePath = "node";
    /** Which CLI does the writing jobs (TikTok caption, image analysis, storyboard): "claude" or "agy". */
    public String aiWriting = "claude";
    /** Antigravity CLI executable and model (see `agy models`). */
    public String agyPath = "agy";
    public String agyModel = "gemini-3.8-flash-high";

    // --- VieNeu-TTS 3.x (OpenAI-compatible server: python -m apps.openai_speech) ---
    public String vieneuUrl = "http://127.0.0.1:8100";
    /** python.exe of the venv where `vieneu` is installed; used to auto-start the server. */
    public String vieneuPython = "";
    public boolean vieneuAutoStart = true;
    /** Preset or enrolled voice name (empty = VieNeu default "Hải Đăng"). */
    public String vieneuVoice = "";
    /** Default Kokoro voice for English projects (see KokoroService.VOICES). */
    public String kokoroVoice = "am_michael";
    /** auto, cpu, cuda */
    public String vieneuDevice = "auto";

    /** Narration tempo (0.5–2.0, 1 = unchanged); applied with ffmpeg atempo, pitch kept. */
    public double voiceSpeed = 1.0;

    // --- Canva (remote MCP, OAuth via Claude CLI /mcp) ---
    public boolean enableCanva = true;
    public String canvaMcpUrl = "https://mcp.canva.com/mcp";

    // --- Google Flow (browser automation through Playwright MCP) ---
    public boolean enableFlow = true;
    /**
     * Chrome extension: also attach reference images (style anchor + characters) in Flow. Off = prompt only, which is
     * much faster; the prompt then carries every character's full description so scenes still match.
     */
    public boolean flowExtUseRefs = false;
    /**
     * How the "Flow" buttons make pictures: "api" = the local image service (POST {flowApiUrl}/api/v1/generate),
     * "extension" = the Chrome extension queue.
     */
    public String flowEngine = "api";
    /** Image service: delete a project's Flow project once all its pictures are on disk (keeps Flow light). */
    public boolean flowApiDeleteWhenDone = true;
    public String flowApiUrl = "http://localhost:8080";
    /** Minimum wait for one generate call; the client waits max(this, 120, prompts × 60) s (service recommendation). */
    public int flowApiTimeoutSec = 120;
    /** Prompts sent per generate call. */
    public int flowApiBatch = 4;
    /** Chrome extension: seconds to wait between scenes (a short random extra is added). */
    public int flowExtPauseSeconds = 5;

    /**
     * PostgreSQL shared by every computer (e.g. a free Neon / Supabase database), as its connection string
     * postgresql://user:password@host/db. Holds post names and states only (no pictures) to warn about duplicate
     * topics; the schema is created by the migrations in db/migration. Empty = off. Secret.
     */
    public String syncDbUrl = "";
    /** Name shown to the other computers. Empty = this computer's host name. */
    public String machineName = "";

    /** Let phones / other devices on the same Wi-Fi open this app (needs the PIN). Off = this computer only. */
    public boolean lanAccess = false;
    /** PIN other devices must enter once; generated automatically when LAN access is switched on. */
    public String lanPin = "";
    public String flowUrl = "https://labs.google/fx/tools/flow";
    public String playwrightMcpPackage = "@playwright/mcp@latest";
    /** Browser channel passed to Playwright MCP --browser (chrome, msedge, chromium). */
    public String playwrightBrowser = "chrome";
    /** Persistent profile so the Google login survives between runs. Empty = <workspace>/browser-profile. */
    public String browserProfileDir = "";
    /** YouTube channel name, used when Claude writes video titles / descriptions (e.g. "Xuyên Không Cùng Que"). */
    public String youtubeChannel = "";
    /** Name of the YouTube channel for English videos (used in their titles, descriptions and hashtags). */
    public String youtubeChannelEn = "";
    /** Path to chrome.exe used by "open Flow to sign in". Empty = auto-detect. */
    public String chromePath = "";

    public Path workspace() {
        return Path.of(workspaceDir);
    }

    /** Chrome profile for uploading English videos (signed in to the English channel). Empty = <workspace>/browser-profile-en. */
    public String browserProfileEnDir = "";

    /** The Chrome profile YouTube uploads use: English videos go to the English channel's own profile. */
    public Path youtubeProfile(boolean english) {
        if (!english) return browserProfile();
        return browserProfileEnDir == null || browserProfileEnDir.isBlank()
                ? workspace().resolve("browser-profile-en")
                : Path.of(browserProfileEnDir);
    }

    /**
     * The YouTube / TikTok accounts posts go to. Empty = the built-in three, matching the profiles used before this
     * list existed: YouTube Vietnamese and TikTok in the Flow profile, YouTube English in browser-profile-en.
     */
    public List<Channel> channels = new ArrayList<>();

    static final String YT_VI = "youtube-vi", YT_EN = "youtube-en", TT_MAIN = "tiktok";

    /** The channels in use: the saved list, or the built-in ones while none is saved. */

    public List<Channel> channelList() {
        if (channels != null && !channels.isEmpty()) return channels;
        return List.of(new Channel(YT_VI, "youtube", youtubeChannel, "vi", "Que"),
                new Channel(YT_EN, "youtube", youtubeChannelEn, "en", ""),
                new Channel(TT_MAIN, "tiktok", "TikTok", "vi", "Que"));
    }

    /**
     * Fills in the built-in channels when none is saved (so the list can be edited), gives new channels an id, and
     * drops entries without a valid platform. Ids are unique and safe as a folder name.
     */
    public void normalizeChannels() {
        List<Channel> in = channels == null || channels.isEmpty() ? channelList() : channels;
        List<Channel> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Channel c : in) {
            if (c == null || !Channel.PLATFORMS.contains(c.platform)) continue;
            String id = c.id == null ? "" : c.id.toLowerCase().replaceAll("[^a-z0-9-]", "");
            if (id.isEmpty() || !seen.add(id)) {
                do {
                    id = c.platform + "-" + Long.toString(java.util.concurrent.ThreadLocalRandom.current().nextLong(1L << 30, 1L << 40), 36);
                } while (!seen.add(id));
            }
            c.id = id;
            if (c.name == null) c.name = "";
            c.name = c.name.trim();
            if (!"en".equals(c.language)) c.language = "vi";
            if (c.profileDir == null) c.profileDir = "";
            c.host = c.host == null ? "" : c.host.trim();
            out.add(c);
        }
        channels = out;
    }

    /**
     * Host-figure name for a project posted on this platform: its own channel's, else the default channel of its
     * language. Empty when there is none (Claude then names one).
     */
    public String hostFor(String platform, String language, String channelId) {
        try {
            Channel c = channelFor(platform, language, channelId);
            return c.host == null ? "" : c.host;
        } catch (IllegalStateException e) {
            return "";
        }
    }

    public Channel channel(String id) {
        if (id == null) return null;
        return channelList().stream().filter(c -> id.equals(c.id)).findFirst().orElse(null);
    }

    /**
     * The channel a post goes to: the one picked (wantedId) if it is a channel of that platform, else the first one
     * in the post's language, else the first one of the platform.
     */
    public Channel channelFor(String platform, String language, String wantedId) {
        Channel w = channel(wantedId);
        if (w != null && platform.equals(w.platform)) return w;
        List<Channel> of = channelList().stream().filter(c -> platform.equals(c.platform)).toList();
        if (of.isEmpty()) {
            throw new IllegalStateException("Chưa có kênh " + ("youtube".equals(platform) ? "YouTube" : "TikTok")
                    + " nào: thêm kênh trong Cài đặt → Đăng bài");
        }
        String lang = language == null ? "vi" : language;
        return of.stream().filter(c -> lang.equals(c.language)).findFirst().orElse(of.get(0));
    }

    /** The channel's Chrome profile. The built-in ids keep the folders they used before; others get their own. */
    public Path profile(Channel c) {
        if (c.profileDir != null && !c.profileDir.isBlank()) return Path.of(c.profileDir);
        return switch (c.id) {
            case YT_VI, TT_MAIN -> browserProfile();
            case YT_EN -> youtubeProfile(true);
            default -> workspace().resolve("browser-profile-" + c.id);
        };
    }

    public Path browserProfile() {
        return browserProfileDir == null || browserProfileDir.isBlank()
                ? workspace().resolve("browser-profile")
                : Path.of(browserProfileDir);
    }
}
