package products.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HtmlSanitizerTest {

    @Test
    void removesEverythingThatCanRunScript() {
        String clean = HtmlSanitizer.sanitize("<p onclick=\"x()\">Hi</p><script>steal()</script>"
            + "<img src=\"x\" onerror=\"steal()\"><a href=\"javascript:steal()\">a</a><iframe src=\"https://e.vil\"></iframe>");

        assertFalse(clean.contains("steal"), clean);
        assertFalse(clean.contains("onclick"), clean);
        assertFalse(clean.contains("iframe"), clean);
        assertTrue(clean.contains("<p>Hi</p>"), clean);
    }

    @Test
    void keepsWhatTheEditorProduces() {
        String html = "<p><b>Bold</b> <i>it</i> <u>un</u></p><ul><li>one</li></ul><blockquote>q</blockquote>"
            + "<img src=\"https://example.com/a.png\">";
        assertEquals(html, HtmlSanitizer.sanitize(html));
        assertTrue(HtmlSanitizer.sanitize("<a href=\"https://example.com\">l</a>").contains("href=\"https://example.com\""));
        assertNull(HtmlSanitizer.sanitize(null));
    }
}
