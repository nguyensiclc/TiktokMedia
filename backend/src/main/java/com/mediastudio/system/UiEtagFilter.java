package com.mediastudio.system;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.ShallowEtagHeaderFilter;

/**
 * Gives the UI files (index.html, assets/*) an ETag computed from their content, so a browser revalidating
 * them gets 304 only while they are unchanged and the new UI as soon as the jar is rebuilt. Last-Modified is off
 * (spring.web.resources.cache.use-last-modified) because every file in the jar has the same 1980 date.
 * API calls are left alone: buffering the response would break the SSE job streams and large downloads.
 */
@Component
public class UiEtagFilter extends ShallowEtagHeaderFilter {
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return path.startsWith("/api/") || path.equals("/api");
    }
}
