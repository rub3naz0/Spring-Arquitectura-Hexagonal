package com.rubenazo.buscaConciertos.scraper.application.parsers;

import com.rubenazo.buscaConciertos.scraper.application.SlugUtils;
import com.rubenazo.buscaConciertos.scraper.domain.Discrepancy;
import com.rubenazo.buscaConciertos.scraper.domain.DiscrepancyType;
import com.rubenazo.buscaConciertos.scraper.domain.ScrapedVenue;
import com.rubenazo.buscaConciertos.scraper.domain.Severity;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.springframework.stereotype.Component;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class VenueDetailParser {

    private static final String BASE_URL = "https://conciertos.club";
    private static final Pattern Q_PARAM = Pattern.compile("[?&]q=([^&]+)");
    private static final Pattern LAT_PATTERN = Pattern.compile("lat:\\s*'?(-?\\d+\\.\\d+)'?");
    private static final Pattern LNG_PATTERN = Pattern.compile("lng:\\s*'?(-?\\d+\\.\\d+)'?");

    public Optional<ScrapedVenue> parse(String html, String provinceSlug, String venueSlug,
                                        String sourceUrl, List<Discrepancy> discrepancies) {
        Document doc = Jsoup.parse(html);

        // Name: article h2
        Element nameEl = doc.selectFirst("article h2");
        if (nameEl == null || nameEl.text().isBlank()) {
            discrepancies.add(new Discrepancy(
                DiscrepancyType.PARSE_ERROR,
                Severity.ERROR,
                "venue",
                provinceSlug + "-" + venueSlug,
                "name",
                "non-empty",
                "missing",
                doc.outerHtml().substring(0, Math.min(500, doc.outerHtml().length())),
                Instant.now()
            ));
            return Optional.empty();
        }
        String name = nameEl.text().strip();

        // Image: div.fotog_movil img src (prefix with base URL if relative)
        String imageUrl = null;
        Element imgEl = doc.selectFirst("div.fotog_movil img");
        if (imgEl != null) {
            String src = imgEl.attr("src");
            if (!src.isBlank()) {
                imageUrl = src.startsWith("http") ? src : BASE_URL + src;
            }
        }

        // City and province: <p> containing span.icon_place
        // The text after the SVG span contains: City<br/>Province<br/>
        String city = null;
        String province = null;
        Element placeParagraph = findParagraphWithClass(doc, "icon_place");
        if (placeParagraph != null) {
            String[] lines = splitByBr(placeParagraph);
            if (lines.length >= 1) city = lines[0].strip();
            if (lines.length >= 2) province = lines[1].strip();
        }

        // Address: <p> containing strong with "Dirección:"
        String address = null;
        Element addressParagraph = findParagraphWithDireccion(doc);
        if (addressParagraph != null) {
            address = extractAddressText(addressParagraph);
        }

        // Description: div.texto text content
        String description = null;
        Element textoEl = doc.selectFirst("div.texto");
        if (textoEl != null) {
            String text = textoEl.text().strip();
            if (!text.isBlank()) {
                description = text;
            }
        }

        // Lat/lng: Google Maps iframe primary; Stay22 script fallback
        Double lat = null;
        Double lng = null;
        Element mapDiv = doc.selectFirst("div.map");
        if (mapDiv != null) {
            Element iframe = mapDiv.selectFirst("iframe");
            if (iframe != null) {
                String iframeSrc = iframe.attr("src");
                double[] coords = parseLatLng(iframeSrc);
                if (coords != null) {
                    lat = coords[0];
                    lng = coords[1];
                }
            }
        }
        if (lat == null) {
            double[] stay22Coords = parseStay22LatLng(doc);
            if (stay22Coords != null) {
                lat = stay22Coords[0];
                lng = stay22Coords[1];
            }
        }

        String id = SlugUtils.venueId(
            province != null ? province : provinceSlug,
            name
        );

        return Optional.of(new ScrapedVenue(id, name, address, city, province,
            lat, lng, imageUrl, description, sourceUrl));
    }

    /**
     * Finds a &lt;p&gt; element that contains a span with the given icon class.
     */
    private Element findParagraphWithClass(Document doc, String iconClass) {
        Elements paragraphs = doc.select("p");
        for (Element p : paragraphs) {
            if (p.selectFirst("span." + iconClass) != null) {
                return p;
            }
        }
        return null;
    }

    /**
     * Finds a &lt;p&gt; element whose strong child text contains "Dirección:".
     */
    private Element findParagraphWithDireccion(Document doc) {
        Elements paragraphs = doc.select("p");
        for (Element p : paragraphs) {
            Element strong = p.selectFirst("strong");
            if (strong != null && strong.text().contains("Dirección")) {
                return p;
            }
        }
        return null;
    }

    /**
     * Splits paragraph inner HTML by &lt;br&gt; and returns non-blank, non-tag text lines.
     * Strips any child elements (e.g. SVG spans) so we get only text content.
     */
    private String[] splitByBr(Element p) {
        String inner = p.html();
        // Split on <br> variants
        String[] rawParts = inner.split("(?i)<br\\s*/?>\\s*");
        return java.util.Arrays.stream(rawParts)
            .map(part -> Jsoup.parse(part).text().strip())
            .filter(s -> !s.isBlank())
            .toArray(String[]::new);
    }

    /**
     * Extracts address text from the Dirección paragraph.
     * Skips the strong element and any icon spans; joins remaining text lines.
     */
    private String extractAddressText(Element p) {
        String inner = p.html();
        // Remove the strong element (Dirección: label)
        String withoutStrong = inner.replaceAll("(?s)<strong>[^<]*</strong>", "");
        // Split by <br>
        String[] parts = withoutStrong.split("(?i)<br\\s*/?>\\s*");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            String text = Jsoup.parse(part).text().strip();
            if (!text.isBlank()) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(text);
            }
        }
        return sb.length() > 0 ? sb.toString() : null;
    }

    /**
     * Parses the q= parameter from a Google Maps iframe src.
     * Format: q=40.4190502, -3.7038533
     */
    private double[] parseLatLng(String iframeSrc) {
        if (iframeSrc == null || iframeSrc.isBlank()) return null;
        Matcher m = Q_PARAM.matcher(iframeSrc);
        if (!m.find()) return null;
        String qValue;
        try {
            qValue = URLDecoder.decode(m.group(1), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
        String[] parts = qValue.split(",", 2);
        if (parts.length < 2) return null;
        try {
            double latVal = Double.parseDouble(parts[0].strip());
            double lngVal = Double.parseDouble(parts[1].strip());
            return new double[]{latVal, lngVal};
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Attempts to extract lat/lng from Stay22 widget script blocks.
     * Searches {@code <script>} elements for {@code lat: <value>} and {@code lng: <value>}.
     * Returns null if no match is found in any script block.
     */
    private double[] parseStay22LatLng(Document doc) {
        Elements scripts = doc.select("script");
        for (Element script : scripts) {
            String data = script.data();
            Matcher latM = LAT_PATTERN.matcher(data);
            Matcher lngM = LNG_PATTERN.matcher(data);
            if (latM.find() && lngM.find()) {
                try {
                    double latVal = Double.parseDouble(latM.group(1));
                    double lngVal = Double.parseDouble(lngM.group(1));
                    return new double[]{latVal, lngVal};
                } catch (NumberFormatException e) {
                    // continue to next script block
                }
            }
        }
        return null;
    }
}
