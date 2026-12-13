package com.mediastudio.teardown;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.NoSuchElementException;

/** The structure-video templates shipped with the app: resources/teardown/&lt;id&gt;/template.json. */
@Component
public class TeardownLibrary {
    static final String ROOT = "teardown/";
    private final ObjectMapper mapper = new ObjectMapper().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    private volatile List<TeardownTemplate> cache;

    public List<TeardownTemplate> list() {
        List<TeardownTemplate> c = cache;
        if (c != null) return c;
        try {
            List<TeardownTemplate> out = new ArrayList<>();
            for (Resource r : new PathMatchingResourcePatternResolver().getResources("classpath*:" + ROOT + "*/template.json")) {
                try (InputStream in = r.getInputStream()) {
                    TeardownTemplate t = mapper.readValue(in, TeardownTemplate.class);
                    if (t.id != null && !t.id.isBlank()) out.add(t);
                }
            }
            out.sort(Comparator.comparing((TeardownTemplate t) -> t.year == null ? 0 : t.year).thenComparing(t -> t.id));
            cache = List.copyOf(out);
            return cache;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public TeardownTemplate get(String id) {
        return list().stream().filter(t -> t.id.equals(id)).findFirst()
                .orElseThrow(() -> new NoSuchElementException("Không có mẫu vật thể: " + id));
    }

    /** A file of a template's folder (model.py, the patent image, template.json). */
    public byte[] file(String id, String name) throws IOException {
        if (!id.matches("[a-z0-9-]+") || !name.matches("[A-Za-z0-9._-]+")) throw new IllegalArgumentException("Bad file");
        try (InputStream in = TeardownLibrary.class.getResourceAsStream("/" + ROOT + id + "/" + name)) {
            if (in == null) throw new NoSuchElementException("Mẫu " + id + " thiếu file " + name);
            return in.readAllBytes();
        }
    }
}
