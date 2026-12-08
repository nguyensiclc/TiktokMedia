package com.mediastudio.system;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

class UiEtagFilterTest {
    private static MockHttpServletResponse get(String path, String body, String ifNoneMatch) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", path);
        if (ifNoneMatch != null) req.addHeader("If-None-Match", ifNoneMatch);
        MockHttpServletResponse res = new MockHttpServletResponse();
        HttpServlet page = new HttpServlet() {
            @Override
            protected void doGet(HttpServletRequest rq, HttpServletResponse rs) throws IOException {
                rs.setContentType("text/html");
                rs.getWriter().write(body);
            }
        };
        new UiEtagFilter().doFilter(req, res, new MockFilterChain(page));
        return res;
    }

    @Test
    void unchangedPageIs304AndRebuiltPageIsSentAgain() throws Exception {
        MockHttpServletResponse first = get("/index.html", "<script src=assets/index-old.js>", null);
        String etag = first.getHeader("ETag");
        assertNotNull(etag);
        assertEquals(304, get("/index.html", "<script src=assets/index-old.js>", etag).getStatus());

        MockHttpServletResponse rebuilt = get("/index.html", "<script src=assets/index-new.js>", etag);
        assertEquals(200, rebuilt.getStatus());
        assertTrue(rebuilt.getContentAsString().contains("index-new.js"));
    }

    @Test
    void apiCallsAreNotBuffered() throws Exception {
        assertNull(get("/api/jobs/1/stream", "data: x", null).getHeader("ETag"));
        assertNotNull(get("/", "<html>", null).getHeader("ETag"));
    }
}
