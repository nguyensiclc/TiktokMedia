package com.mediastudio.voice;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class VoiceLibraryTest {
    @Test
    void namesFollowVieneuRules() {
        assertEquals("Giọng Duy", VoiceLibrary.cleanName("  Giọng   Duy "));
        assertEquals("duy_2.0-kể", VoiceLibrary.cleanName("duy_2.0-kể"));
        assertThrows(IllegalArgumentException.class, () -> VoiceLibrary.cleanName(""));
        assertThrows(IllegalArgumentException.class, () -> VoiceLibrary.cleanName("../x"));
        assertThrows(IllegalArgumentException.class, () -> VoiceLibrary.cleanName("a".repeat(65)));
    }

    @Test
    void slugIsAsciiAndDistinct() {
        String a = VoiceLibrary.slug("Giọng Đức");
        assertTrue(a.startsWith("giong-duc-"), a);
        assertNotEquals(a, VoiceLibrary.slug("Giong Duc"));
    }
}
