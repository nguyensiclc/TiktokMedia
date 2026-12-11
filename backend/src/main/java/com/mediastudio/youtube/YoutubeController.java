package com.mediastudio.youtube;

import com.mediastudio.job.Job;
import com.mediastudio.project.ProjectService;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class YoutubeController {
    private final YoutubeService youtube;
    private final ProjectService projects;

    public YoutubeController(YoutubeService youtube, ProjectService projects) {
        this.youtube = youtube;
        this.projects = projects;
    }

    /** Claude writes the title, description (with chapters), tags and the thumbnail idea. */
    @PostMapping("/projects/{id}/youtube/meta")
    public Job meta(@PathVariable String id) {
        return youtube.meta(id);
    }

    /** Flow draws the thumbnail picture, the app letters it. */
    @PostMapping("/projects/{id}/youtube/thumbnail")
    public Job thumbnail(@PathVariable String id) {
        return youtube.thumbnail(id);
    }

    /** Re-letters the last thumbnail picture with the saved texts (quick, no new drawing). */
    @PostMapping("/projects/{id}/youtube/reletter")
    public Object reletter(@PathVariable String id) throws IOException {
        youtube.reletter(id);
        return projects.get(id);
    }

    /** Uploads the last render through YouTube Studio: {visibility, scheduleAt, endScreen}. */
    @PostMapping("/projects/{id}/youtube/post")
    public Job post(@PathVariable String id, @RequestBody Map<String, Object> body) {
        Object end = body.get("endScreen");
        youtube.useChannel(id, str(body.get("channelId")));
        return youtube.post(id, str(body.get("visibility")), str(body.get("scheduleAt")),
                end == null || Boolean.parseBoolean(String.valueOf(end)));
    }

    /**
     * One click: title / description and thumbnail when missing, then the upload. {visibility, scheduleAt, endScreen}
     */
    @PostMapping("/projects/{id}/youtube/auto")
    public Job auto(@PathVariable String id, @RequestBody Map<String, Object> body) {
        Object end = body.get("endScreen");
        youtube.useChannel(id, str(body.get("channelId")));
        return youtube.auto(id, str(body.get("visibility")), str(body.get("scheduleAt")),
                end == null || Boolean.parseBoolean(String.valueOf(end)));
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o).trim();
    }
}
