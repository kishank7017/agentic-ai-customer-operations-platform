package com.kishan.backend;

import com.kishan.backend.knowledge.KnowledgeService;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class KnowledgeSecurityTests {

    @Test
    void sanitizesPathTraversalFilenames() throws Exception {
        Method m = KnowledgeService.class.getDeclaredMethod("sanitizeFilename", String.class);
        m.setAccessible(true);
        assertEquals("passwd", m.invoke(null, "../../etc/passwd"));
        assertEquals("hotel_policy.pdf", m.invoke(null, "dir\\sub\\hotel policy.pdf"));
    }

    @Test
    void validatesPdfAndDocxMagicBytes() throws Exception {
        Method m = KnowledgeService.class.getDeclaredMethod("validateMagicBytes", String.class, byte[].class);
        m.setAccessible(true);

        // Valid PDF signature
        assertDoesNotThrow(() -> m.invoke(null, ".pdf", "%PDF-1.7 test content".getBytes(StandardCharsets.US_ASCII)));

        // Spoofed executable disguised as PDF
        assertThrows(Exception.class, () -> m.invoke(null, ".pdf", "MZ\u0090\u0000fake".getBytes(StandardCharsets.ISO_8859_1)));

        // Valid DOCX (ZIP) signature
        assertDoesNotThrow(() -> m.invoke(null, ".docx", new byte[]{0x50, 0x4B, 0x03, 0x04, 0x14, 0x00}));

        // Spoofed DOCX
        assertThrows(Exception.class, () -> m.invoke(null, ".docx", "not a zip file".getBytes(StandardCharsets.UTF_8)));

        // Binary inside TXT
        assertThrows(Exception.class, () -> m.invoke(null, ".txt", new byte[]{'h', 'i', 0x00, 'x'}));

        // Clean TXT
        assertDoesNotThrow(() -> m.invoke(null, ".txt", "Check-in is at 2 PM.".getBytes(StandardCharsets.UTF_8)));
    }
}
