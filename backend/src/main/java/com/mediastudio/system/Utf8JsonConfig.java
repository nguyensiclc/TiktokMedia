package com.mediastudio.system;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * JSON answers say "application/json;charset=UTF-8". Without the charset some clients (Windows PowerShell 5.1's
 * Invoke-RestMethod among them) read the body as Latin-1, so a project fetched and saved back turns its
 * Vietnamese text into "NÄƒm 1258, Ä‘áº¡o quÃ¢n..." for good.
 */
@Configuration
public class Utf8JsonConfig implements WebMvcConfigurer {

    @Override
    public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
        for (HttpMessageConverter<?> c : converters) {
            if (c instanceof MappingJackson2HttpMessageConverter json) json.setDefaultCharset(StandardCharsets.UTF_8);
        }
    }
}
