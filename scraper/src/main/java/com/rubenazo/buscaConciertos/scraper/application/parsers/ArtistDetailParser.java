package com.rubenazo.buscaConciertos.scraper.application.parsers;

import com.rubenazo.buscaConciertos.scraper.domain.Discrepancy;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Comment;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.Elements;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Component
public class ArtistDetailParser {

    /**
     * Parses a concert detail page and extracts the artist description.
     * Collects content between the &lt;h3&gt; tag and the
     * {@code <!-- itemprop="description" -->} comment:
     * YouTube iframes are rendered as {@code [YouTube: <url>]},
     * all &lt;p&gt; tags are rendered as plain text joined with newlines.
     *
     * @param html           concert detail page HTML
     * @param discrepancies  accumulator (unused for now, reserved for future schema checks)
     * @return Optional description string, empty if no relevant content is found
     */
    public Optional<String> parseDescription(String html, List<Discrepancy> discrepancies) {
        Document doc = Jsoup.parse(html);

        // Find the h3 heading
        Element h3 = doc.selectFirst("h3");
        if (h3 == null) {
            return Optional.empty();
        }

        // Walk siblings after h3 until we hit the <!-- itemprop="description" --> comment
        List<String> parts = new ArrayList<>();

        Node current = h3.nextSibling();
        while (current != null) {
            if (current instanceof Comment comment) {
                if (comment.getData().trim().contains("itemprop=\"description\"")) {
                    break;
                }
            } else if (current instanceof Element el) {
                String tag = el.tagName().toLowerCase();
                if ("div".equals(tag) && el.hasClass("iframe_youtube")) {
                    Elements iframes = el.select("iframe");
                    if (!iframes.isEmpty()) {
                        String src = iframes.first().attr("src");
                        if (!src.isBlank()) {
                            parts.add("[YouTube: " + src + "]");
                        }
                    }
                } else if ("p".equals(tag)) {
                    String text = el.text().strip();
                    if (!text.isBlank()) {
                        parts.add(text);
                    }
                }
            }
            current = current.nextSibling();
        }

        if (parts.isEmpty()) {
            return Optional.empty();
        }

        return Optional.of(String.join("\n\n", parts));
    }
}
