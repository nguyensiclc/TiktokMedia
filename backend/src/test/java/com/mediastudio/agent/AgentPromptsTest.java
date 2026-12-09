package com.mediastudio.agent;

import com.mediastudio.project.CharacterRef;
import com.mediastudio.project.Project;
import com.mediastudio.project.Scene;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentPromptsTest {

    private static CharacterRef c(String name) {
        CharacterRef r = new CharacterRef();
        r.name = name;
        r.file = "ref-" + r.id + ".png";
        return r;
    }

    private static List<String> names(Project p, String prompt) {
        Scene s = new Scene();
        s.imagePrompt = prompt;
        return AgentPrompts.sceneCharacters(p, s).stream().map(x -> x.name).toList();
    }

    @Test
    void everyImagePromptCarriesQualityRulesAndCheck() {
        Project p = new Project();
        p.name = "T";
        p.aspect = "9:16";
        p.styleBible = "STYLE: watercolour.";
        p.scenes = new java.util.ArrayList<>();
        Scene s = new Scene();
        s.imagePrompt = "Characters: Na. Setting: a field.";
        p.scenes.add(s);
        java.nio.file.Path dir = java.nio.file.Path.of("x");
        String flow = AgentPrompts.flow(p, s, "https://flow", "image", "assets/a.png", dir);
        String batch = AgentPrompts.flowBatch(p, List.of(s), java.util.Map.of(s.id, "assets/a.png"), "https://flow", dir);
        String canva = AgentPrompts.canva(p, s, "assets/a.png");
        for (String out : List.of(flow, batch, canva)) {
            org.junit.jupiter.api.Assertions.assertTrue(out.contains("QUALITY RULES"), out);
            org.junit.jupiter.api.Assertions.assertTrue(out.contains("QUALITY CHECK"), out);
        }
        org.junit.jupiter.api.Assertions.assertTrue(flow.contains("assets/a.png") && batch.contains(".flow-result.json"));
    }

    @Test
    void picksOnlyNamedCharactersAndHonoursNot() {
        Project p = new Project();
        p.characters.addAll(List.of(c("Bé Na"), c("Mẹ"), c("Ông Tư"), c("Miu")));

        assertEquals(List.of("Bé Na", "Mẹ"), names(p, "Characters: Bé Na, Mẹ. They walk in."));
        assertEquals(List.of("Bé Na"), names(p, "Characters: Bé Na. Mẹ is NOT in this scene. Close-up."));
        assertEquals(List.of("Ông Tư", "Miu"), names(p, "Characters: Ông Tư, Miu. bé na is NOT in this scene."));
        // explicit line naming nobody with a reference → no references
        assertEquals(List.of(), names(p, "Characters: none. Empty street at dawn."));
        // old prompt without a Characters line → first ones as fallback
        assertEquals(List.of("Bé Na", "Mẹ", "Ông Tư"), names(p, "A busy flower market at sunrise."));
    }

    @Test
    void wholeWordMatchOnly() {
        Project p = new Project();
        p.characters.addAll(List.of(c("An"), c("Lan")));
        // "An" must not match inside "Lan" or "Anh"
        assertEquals(List.of("Lan"), names(p, "Characters: Lan. Anh trai đứng xa."));
    }

    @Test
    void capsAtThreeReferences() {
        Project p = new Project();
        p.characters.addAll(List.of(c("A1"), c("B2"), c("C3"), c("D4")));
        assertEquals(3, names(p, "Characters: A1, B2, C3, D4.").size());
    }

    @Test
    void historyNicheHasSevenPartsRealFactsAndCapsScenes() {
        // A narrated TikTok video is capped at 18 scenes (3-minute limit), a YouTube explainer is not; a swipe-photo post at 34.
        String h = AgentPrompts.storyboard("Bạch Đằng 938", 50, "Vietnamese", "", "9:16", List.of(), false, "history");
        org.junit.jupiter.api.Assertions.assertEquals(18, com.mediastudio.project.Project.sceneCap(50, false, "history"));
        org.junit.jupiter.api.Assertions.assertEquals(15, com.mediastudio.project.Project.sceneCap(15, false, "story"));
        org.junit.jupiter.api.Assertions.assertEquals(90, com.mediastudio.project.Project.sceneCap(90, false, "explainer"));
        org.junit.jupiter.api.Assertions.assertEquals(34, com.mediastudio.project.Project.sceneCap(50, true, "explainer"));
        org.junit.jupiter.api.Assertions.assertEquals(12, com.mediastudio.project.Project.sceneCap(12, true, "history"));
        org.junit.jupiter.api.Assertions.assertTrue(h.contains("EXACTLY 50") && h.contains("HISTORICAL ACCURACY")
                && h.contains("PART 7") && h.contains("giả sử") && h.contains("the heart of the video")
                && h.contains("BATTLE SCENES ARE THE ONE EXCEPTION") && h.contains("THE TWO COMMANDERS")
                && h.contains("NUMBERS (very important)") && h.contains("ngày X tháng Y năm Z") && !h.contains("\"ngày 12/3/938\""));
        String a = AgentPrompts.storyboard("Bạch Đằng 938", 5, "Vietnamese", "", "9:16", List.of(), true, "history");
        org.junit.jupiter.api.Assertions.assertTrue(a.contains("HISTORICAL ACCURACY") && !a.contains("PART 1"));
        // every niche: digits + capitalised names, placeholders filled, "%" survives formatting
        for (String niche : List.of("story", "history")) {
            String s = AgentPrompts.storyboard("Bạch Đằng 938", 7, "Vietnamese", "", "9:16", List.of(), false, niche);
            org.junit.jupiter.api.Assertions.assertTrue(s.contains("WRITING RULES") && s.contains("\"40%\"")
                    && s.contains("Bạch Đằng 938") && !s.contains("%s") && !s.contains("%d"), niche);
        }
    }

    @Test
    void numbersAreSpelledOutForTheVoice() {
        org.junit.jupiter.api.Assertions.assertEquals("năm chín trăm ba mươi tám", com.mediastudio.voice.SpokenNumbers.vietnamese("năm 938"));
        org.junit.jupiter.api.Assertions.assertEquals("mười nghìn quân, một phẩy ba triệu, bốn mươi phần trăm",
                com.mediastudio.voice.SpokenNumbers.vietnamese("10.000 quân, 1,3 triệu, 40%"));
        org.junit.jupiter.api.Assertions.assertEquals("ngày mười hai tháng tư năm một nghìn không trăm lẻ năm",
                com.mediastudio.voice.SpokenNumbers.vietnamese("ngày 12/4/1005"));
        org.junit.jupiter.api.Assertions.assertEquals("lần thứ tư, hai mươi mốt, mười lăm, một trăm hai mươi tư nghìn",
                com.mediastudio.voice.SpokenNumbers.vietnamese("lần thứ 4, 21, 15, 124.000"));
        org.junit.jupiter.api.Assertions.assertEquals("Ngô Quyền", com.mediastudio.voice.SpokenNumbers.vietnamese("Ngô Quyền"));
    }

    @Test
    void storyIsTheDefaultPrompt() {
        org.junit.jupiter.api.Assertions.assertTrue(AgentPrompts.storyboard("t", 6, "Vietnamese", "", "9:16", List.of(), false).contains("moral"));
    }

    @Test
    void historyPromptAsksForRealPhotosOnlyForModernWars() {
        String full = AgentPrompts.storyboard("Điện Biên Phủ 1954", 34, "vi", "", "9:16", List.of(), false, "history");
        org.junit.jupiter.api.Assertions.assertTrue(full.contains("\"modern\"") && full.contains("photoPage") && !full.contains("photoQuery")
                && full.contains("REAL PHOTOS"));
        // Appending scenes keeps the photo instructions (they sit after the JSON schema).
        String more = AgentPrompts.storyboard("Điện Biên Phủ 1954", 5, "vi", "", "9:16", List.of(), true, "history");
        org.junit.jupiter.api.Assertions.assertTrue(more.contains("REAL PHOTOS"));
        // Other niches never ask for photos.
        String story = AgentPrompts.storyboard("Cô bé quàng khăn đỏ", 10, "vi", "", "9:16", List.of(), false, "story");
        org.junit.jupiter.api.Assertions.assertFalse(story.contains("REAL PHOTOS"));
    }

    @Test
    void scenePhotoOnlyWhenFileExists(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        Scene s = new Scene();
        org.junit.jupiter.api.Assertions.assertNull(AgentPrompts.scenePhoto(dir, s));
        s.refPhoto = "scene-" + s.id + "-ref.jpg";
        org.junit.jupiter.api.Assertions.assertNull(AgentPrompts.scenePhoto(dir, s));
        java.nio.file.Files.createDirectories(dir.resolve("assets"));
        java.nio.file.Files.write(dir.resolve("assets").resolve(s.refPhoto), new byte[]{1});
        org.junit.jupiter.api.Assertions.assertNotNull(AgentPrompts.scenePhoto(dir, s));
    }

    @Test
    void refPhotoUrlsMustBePublic() {
        org.junit.jupiter.api.Assertions.assertFalse(RefPhotoService.isWebUrl("http://localhost:8080/x.jpg"));
        org.junit.jupiter.api.Assertions.assertFalse(RefPhotoService.isWebUrl("http://192.168.1.5/x.jpg"));
        org.junit.jupiter.api.Assertions.assertFalse(RefPhotoService.isWebUrl("file:///C:/x.jpg"));
        org.junit.jupiter.api.Assertions.assertFalse(RefPhotoService.isWebUrl(""));
    }

    @Test
    void refPhotosOnlyFromReputablePagesThatShowThem() {
        org.junit.jupiter.api.Assertions.assertTrue(RefPhotoService.trusted("https://en.wikipedia.org/wiki/Battle_of_Dien_Bien_Phu"));
        org.junit.jupiter.api.Assertions.assertTrue(RefPhotoService.trusted("https://commons.wikimedia.org/wiki/File:X.jpg"));
        org.junit.jupiter.api.Assertions.assertTrue(RefPhotoService.trusted("https://vnexpress.net/abc.html"));
        org.junit.jupiter.api.Assertions.assertFalse(RefPhotoService.trusted("https://www.pinterest.com/pin/1"));
        org.junit.jupiter.api.Assertions.assertFalse(RefPhotoService.trusted("https://fakewikipedia.org/x"));
        org.junit.jupiter.api.Assertions.assertFalse(RefPhotoService.trusted("https://wikipedia.org.evil.com/x"));
        String html = "<img src=\"//upload.wikimedia.org/wikipedia/commons/thumb/a/ae/Victory_in_Battle_of_Dien_Bien_Phu.jpg/"
                + "220px-Victory_in_Battle_of_Dien_Bien_Phu.jpg\">";
        org.junit.jupiter.api.Assertions.assertTrue(RefPhotoService.pageShows(html,
                "https://upload.wikimedia.org/wikipedia/commons/a/ae/Victory_in_Battle_of_Dien_Bien_Phu.jpg"));
        org.junit.jupiter.api.Assertions.assertFalse(RefPhotoService.pageShows(html,
                "https://upload.wikimedia.org/wikipedia/commons/1/11/Some_other_photo_1954.jpg"));
        org.junit.jupiter.api.Assertions.assertFalse(RefPhotoService.pageShows("<img src=\"/1.jpg\">", "https://vnexpress.net/1.jpg"));
    }

    @Test
    void explainerNicheHasItsOwnStructureAndDoodleStyle() {
        String sb = AgentPrompts.storyboard("Tại sao người cổ đại sống sót giữa bão tuyết -50°C?", 60, "Vietnamese", "",
                "16:9", List.of(), false, "explainer");
        assertTrue(sb.contains("EXPLAINER"));
        assertTrue(sb.contains("EXACTLY 60"));
        assertTrue(sb.contains(AgentPrompts.EXPLAINER_STYLE));
        assertTrue(sb.contains("\"characters\""));
        assertFalse(sb.contains("about a war"));
        assertTrue(sb.contains("stick-figure"));
        assertTrue(sb.contains("Do NOT give them a Vietnamese look"));
        assertFalse(sb.contains("VIETNAMESE LOOK"));
        assertTrue(sb.contains("PERIOD ACCURACY"));
        assertTrue(sb.contains("no guns"));
        assertTrue(sb.contains("nothing modern"));
        assertTrue(sb.contains("NO gloves or mittens, NO boots or shoes"));
        assertTrue(sb.contains("one continuous stick body"));
        String append = AgentPrompts.storyboard("x", 10, "Vietnamese", "", "16:9", List.of(), true, "explainer");
        assertTrue(append.contains("appended to an existing video"));
        assertFalse(append.contains("PART 1 - HOOK"));
    }

    @Test
    void historySeriesTellsEachPartInFullWithCliffhangers() {
        String plan = "Phần 1: Nguyên nhân, trận Vạn Kiếp\nPhần 2: Chương Dương, Hàm Tử\nPhần 3: Bạch Đằng 1288";
        String single = AgentPrompts.storyboard("Chống Nguyên Mông", 18, "Vietnamese", "", "9:16", List.of(), false, "history");
        assertFalse(single.contains("SERIES (this overrides"));
        assertTrue(single.contains("about 160 seconds") && single.contains("Never skim") && single.contains("KEEP THEM WATCHING"));

        String first = AgentPrompts.storyboard("Chống Nguyên Mông", 18, "Vietnamese", "", "9:16", List.of(), false, "history",
                AgentPrompts.Series.of(1, 3, plan));
        assertTrue(first.contains("PART 1 OF 3") && first.contains("Phần 2: Chương Dương, Hàm Tử"));
        assertTrue(first.contains("CLIFFHANGER") && first.contains("phần 2"));
        assertFalse(first.contains("LAST PART:"));

        String middle = AgentPrompts.storyboard("Chống Nguyên Mông", 18, "Vietnamese", "", "9:16", List.of(), false, "history",
                AgentPrompts.Series.of(2, 3, plan));
        assertTrue(middle.contains("Ở phần trước") && middle.contains("CLIFFHANGER"));

        String last = AgentPrompts.storyboard("Chống Nguyên Mông", 18, "Vietnamese", "", "9:16", List.of(), false, "history",
                AgentPrompts.Series.of(3, 3, ""));
        assertTrue(last.contains("LAST PART:") && last.contains("split the whole war yourself into 3 parts"));
        assertFalse(last.contains("CLIFFHANGER"));

        assertEquals(null, AgentPrompts.Series.of(1, 1, plan));
        assertEquals(null, AgentPrompts.Series.of(null, null, null));
    }

    @Test
    void scriptsPickSoundEffectsPerSceneFromTheLibrary() {
        String h = AgentPrompts.storyboard("Bạch Đằng 938", 18, "Vietnamese", "", "9:16", List.of(), false, "history");
        assertTrue(h.contains("SOUND EFFECTS") && h.contains("\"sfx\"") && h.contains("cavalry_charge") && h.contains("war_drums")
                && h.contains("\"sfxLevel\"") && h.contains("about 1 scene in 3") && h.contains("\"at\"") && h.contains("shout_charge"));
        assertTrue(h.contains("Pick the moments of action"));
        String append = AgentPrompts.storyboard("Bạch Đằng 938", 4, "Vietnamese", "", "9:16", List.of(), true, "history");
        assertTrue(append.contains("SOUND EFFECTS"));
        String story = AgentPrompts.storyboard("Tấm Cám", 6, "Vietnamese", "", "9:16", List.of(), false, "story");
        assertTrue(story.contains("SOUND EFFECTS") && story.contains("most scenes get none"));
    }
}
