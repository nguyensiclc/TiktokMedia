package com.mediastudio.system;

import com.mediastudio.agent.AgentService;
import com.mediastudio.settings.AppSettings;
import com.mediastudio.settings.Channel;
import com.mediastudio.settings.SettingsService;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * The YouTube / TikTok channels posts go to (the list itself is saved with the settings): each one's sign-in state,
 * and a Chrome window on its own profile to sign in.
 */
@RestController
@RequestMapping("/api/channels")
public class ChannelController {
    private final SettingsService settings;

    public ChannelController(SettingsService settings) {
        this.settings = settings;
    }

    /** [{id, platform, name, language, profile, signedIn: true|false|null (unknown), chromeOpen}] */
    @GetMapping
    public List<Map<String, Object>> list() {
        AppSettings s = settings.get();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Channel c : s.channelList()) {
            Path profile = s.profile(c);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.id);
            m.put("platform", c.platform);
            m.put("name", c.name);
            m.put("language", c.language);
            m.put("profile", profile.toString());
            m.put("signedIn", signedIn(c.platform, profile));
            m.put("chromeOpen", AgentService.profileInUse(profile));
            m.put("sharedWithFlow", profile.equals(s.browserProfile()));
            out.add(m);
        }
        return out;
    }

    /** Opens Chrome on the channel's profile at YouTube Studio / TikTok's login page. */
    @PostMapping("/{id}/login")
    public Map<String, Object> login(@PathVariable String id) throws IOException {
        AppSettings s = settings.get();
        Channel c = s.channel(id);
        if (c == null) throw new IllegalArgumentException("Không có kênh này: " + id);
        Path profile = s.profile(c);
        if (AgentService.profileInUse(profile)) {
            throw new IllegalStateException("Chrome đang mở với profile của kênh này rồi: đăng nhập trong cửa sổ đó");
        }
        Files.createDirectories(profile);
        String chrome = SystemController.findChrome(s);
        if (chrome == null) throw new IllegalStateException("Không tìm thấy Chrome: điền đường dẫn trong Cài đặt");
        String url = c.youtube() ? "https://studio.youtube.com"
                : "https://www.tiktok.com/login?redirect_url=https%3A%2F%2Fwww.tiktok.com%2Ftiktokstudio%2Fupload";
        new ProcessBuilder(SystemController.chromeArgs(chrome, profile, url)).start();
        String who = c.name == null || c.name.isBlank() ? c.id : c.name;
        return Map.of("profile", profile.toString(), "hint", c.youtube()
                ? "Đăng nhập Google và chọn đúng kênh " + who + " trong YouTube Studio, rồi THOÁT Chrome (Cmd+Q) trước khi đăng."
                : "Đăng nhập tài khoản TikTok " + who + ", rồi THOÁT Chrome (Cmd+Q) trước khi đăng.");
    }

    /** Session cookie that shows the profile is signed in, per platform. */
    static String cookieQuery(String platform) {
        return "youtube".equals(platform)
                ? "select count(*) from cookies where (host_key like '%.youtube.com' and name = 'LOGIN_INFO')"
                        + " or (host_key = '.google.com' and name in ('SID','__Secure-1PSID'));"
                : "select count(*) from cookies where host_key like '%tiktok.com' and name = 'sessionid';";
    }

    /**
     * Reads the profile's cookie database (a copy, Chrome may hold it) with the sqlite3 tool. null = cannot tell
     * (no sqlite3, e.g. on Windows, or no profile yet counts as false).
     */
    static Boolean signedIn(String platform, Path profile) {
        Path db = profile.resolve("Default").resolve("Cookies");
        if (!Files.exists(db)) return false;
        Path tmp = null;
        try {
            tmp = Files.createTempFile("cookies", ".db");
            Files.copy(db, tmp, StandardCopyOption.REPLACE_EXISTING);
            Process p = new ProcessBuilder("sqlite3", "-readonly", tmp.toString(), cookieQuery(platform))
                    .redirectErrorStream(true).start();
            if (!p.waitFor(5, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return null;
            }
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            if (p.exitValue() != 0) return null;
            return Integer.parseInt(out) > 0;
        } catch (IOException | NumberFormatException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException ignored) {
                }
            }
        }
    }
}
