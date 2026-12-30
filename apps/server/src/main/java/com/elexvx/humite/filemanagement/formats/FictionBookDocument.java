package com.elexvx.humite.filemanagement.formats;

import com.elexvx.humite.filemanagement.FileInspector;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Secure XML parser for FictionBook 2 (.fb2) e-books.
 */
public final class FictionBookDocument {
    private static final long MAX_FB2_BYTES = 100L * 1024 * 1024;

    public record ParsedFb2(
            String title,
            List<String> authors,
            List<String> translators,
            String description,
            String language,
            String publisher,
            String publishedDate,
            String isbn,
            String series,
            BigDecimal seriesIndex,
            List<String> genres,
            byte[] coverBytes,
            String coverExtension,
            List<String> chapters,
            String plainText) {}

    private FictionBookDocument() {}

    public static ParsedFb2 parse(Path path, boolean includeText) throws IOException {
        byte[] bytes;
        try (InputStream input = Files.newInputStream(path)) {
            bytes = input.readNBytes((int) MAX_FB2_BYTES + 1);
        }
        if (bytes.length == 0 || bytes.length > MAX_FB2_BYTES) {
            throw new IOException("FB2 file size is invalid");
        }
        try {
            Document doc = FileInspector.secureXmlFactory().newDocumentBuilder().parse(new ByteArrayInputStream(bytes));
            Element titleInfo = firstElement(doc, "title-info");
            Element publishInfo = firstElement(doc, "publish-info");

            String title = childText(titleInfo, "book-title");
            List<String> authors = contributors(titleInfo, "author");
            List<String> translators = contributors(titleInfo, "translator");
            String description = childText(titleInfo, "annotation");
            String language = childText(titleInfo, "lang");
            List<String> genres = childrenText(titleInfo, "genre");
            SequenceInfo sequence = extractSequence(titleInfo);
            String series = sequence.series();
            BigDecimal seriesIndex = sequence.index();
            String publisher = childText(publishInfo, "publisher");
            String publishedDate = childText(publishInfo, "year");
            String isbn = childText(publishInfo, "isbn");

            CoverData cover = extractCover(doc, titleInfo);
            byte[] coverBytes = cover.bytes();
            String coverExt = cover.extension();

            List<String> chapters = new ArrayList<>();
            String plainText = null;
            if (includeText) {
                Element body = firstElement(doc, "body");
                if (body != null) {
                    StringBuilder allText = new StringBuilder();
                    NodeList sections = body.getElementsByTagNameNS("*", "section");
                    if (sections.getLength() > 0) {
                        for (int i = 0; i < sections.getLength(); i++) {
                            Element section = (Element) sections.item(i);
                            Element secTitle = firstChild(section, "title");
                            if (secTitle != null) {
                                String t = normalize(secTitle.getTextContent());
                                if (!t.isBlank()) chapters.add(t);
                            }
                            String text = normalize(section.getTextContent());
                            if (!text.isBlank()) {
                                if (!allText.isEmpty()) allText.append("\n\n");
                                allText.append(text);
                            }
                        }
                    } else {
                        allText.append(normalize(body.getTextContent()));
                    }
                    plainText = blankToNull(allText.toString());
                }
            }
            return new ParsedFb2(blankToNull(title), List.copyOf(authors), List.copyOf(translators),
                    blankToNull(description), blankToNull(language), blankToNull(publisher),
                    blankToNull(publishedDate), blankToNull(isbn), series, seriesIndex,
                    List.copyOf(genres), coverBytes, coverExt, List.copyOf(chapters), plainText);
        } catch (Exception exception) {
            throw new IOException("Invalid FB2 file: " + exception.getMessage(), exception);
        }
    }

    private static List<String> contributors(Element parent, String tagName) {
        if (parent == null) return List.of();
        List<String> result = new ArrayList<>();
        NodeList nodes = parent.getElementsByTagNameNS("*", tagName);
        for (int i = 0; i < nodes.getLength(); i++) {
            Element el = (Element) nodes.item(i);
            String first = childText(el, "first-name");
            String middle = childText(el, "middle-name");
            String last = childText(el, "last-name");
            String nick = childText(el, "nickname");
            String full = String.join(" ", java.util.stream.Stream.of(first, middle, last)
                    .filter(s -> s != null && !s.isBlank()).toList()).strip();
            String resolved = !full.isBlank() ? full : nick;
            if (resolved != null && !resolved.isBlank() && !result.contains(resolved)) {
                result.add(resolved);
            }
        }
        return result;
    }

    private static Element firstElement(Document doc, String localName) {
        NodeList list = doc.getElementsByTagNameNS("*", localName);
        return list.getLength() == 0 ? null : (Element) list.item(0);
    }

    private static Element firstChild(Element parent, String localName) {
        if (parent == null) return null;
        NodeList list = parent.getElementsByTagNameNS("*", localName);
        return list.getLength() == 0 ? null : (Element) list.item(0);
    }

    private static String childText(Element parent, String localName) {
        Element el = firstChild(parent, localName);
        return el == null ? null : blankToNull(normalize(el.getTextContent()));
    }

    private static List<String> childrenText(Element parent, String localName) {
        if (parent == null) return List.of();
        List<String> values = new ArrayList<>();
        NodeList list = parent.getElementsByTagNameNS("*", localName);
        for (int i = 0; i < list.getLength(); i++) {
            String value = blankToNull(normalize(list.item(i).getTextContent()));
            if (value != null && !values.contains(value)) values.add(value);
        }
        return values;
    }

    private static String normalize(String raw) {
        return raw == null ? "" : raw.replaceAll("\\s+", " ").strip();
    }

    private record SequenceInfo(String series, BigDecimal index) {}

    private record CoverData(byte[] bytes, String extension) {}

    private static SequenceInfo extractSequence(Element titleInfo) {
        if (titleInfo == null) return new SequenceInfo(null, null);
        NodeList seqs = titleInfo.getElementsByTagNameNS("*", "sequence");
        if (seqs.getLength() == 0) return new SequenceInfo(null, null);
        Element seq = (Element) seqs.item(0);
        String series = blankToNull(seq.getAttribute("name"));
        BigDecimal index = parseDecimalOrNull(blankToNull(seq.getAttribute("number")));
        return new SequenceInfo(series, index);
    }

    private static BigDecimal parseDecimalOrNull(String value) {
        if (value == null) return null;
        try {
            return new BigDecimal(value);
        } catch (NumberFormatException invalidNumber) {
            return null;
        }
    }

    private static CoverData extractCover(Document doc, Element titleInfo) {
        if (titleInfo == null) return new CoverData(null, null);
        Element coverPage = firstChild(titleInfo, "coverpage");
        Element imageEl = coverPage == null ? null : firstChild(coverPage, "image");
        if (imageEl == null) return new CoverData(null, null);
        String href = firstNonBlank(
                imageEl.getAttributeNS("http://www.w3.org/1999/xlink", "href"),
                imageEl.getAttribute("href"),
                imageEl.getAttribute("l:href"));
        if (href == null || !href.startsWith("#")) return new CoverData(null, null);

        String binaryId = href.substring(1);
        NodeList binaries = doc.getElementsByTagNameNS("*", "binary");
        for (int i = 0; i < binaries.getLength(); i++) {
            Element bin = (Element) binaries.item(i);
            if (!binaryId.equals(bin.getAttribute("id"))) continue;
            String contentType = bin.getAttribute("content-type").toLowerCase(Locale.ROOT);
            String extension = contentType.contains("png") ? "png" : contentType.contains("webp") ? "webp" : "jpg";
            byte[] bytes = Base64.getMimeDecoder().decode(bin.getTextContent().strip());
            return new CoverData(bytes, extension);
        }
        return new CoverData(null, null);
    }

    private static String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) return candidate;
        }
        return null;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
