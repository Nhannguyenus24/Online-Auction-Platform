package products.service;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.safety.Safelist;

/**
 * Cleans the HTML sellers write in product descriptions: basic formatting,
 * links and images stay, anything that can run script is removed.
 */
final class HtmlSanitizer {
    private static final Safelist ALLOWED = Safelist.relaxed()
        .addEnforcedAttribute("a", "rel", "nofollow noopener noreferrer");
    private static final Document.OutputSettings OUTPUT = new Document.OutputSettings().prettyPrint(false);

    private HtmlSanitizer() {}

    static String sanitize(String html) {
        return html == null ? null : Jsoup.clean(html, "", ALLOWED, OUTPUT);
    }
}
