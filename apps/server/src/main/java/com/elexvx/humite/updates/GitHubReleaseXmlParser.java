package com.elexvx.humite.updates;

import com.elexvx.humite.updates.GitHubReleaseClient.RemoteRelease;
import com.elexvx.humite.updates.SystemUpdateModels.UpdateChannel;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/** Securely parses GitHub release and commit Atom feeds without external DTD/entity resolution. */
final class GitHubReleaseXmlParser {
    private static final int MAX_TAG_LENGTH = 100;
    private static final Pattern TAG_IN_URL_PATTERN = Pattern.compile("/releases/tag/([^/?#]+)");
    private static final Pattern COMMIT_ID_SHA_PATTERN = Pattern.compile("/([0-9a-fA-F]{7,40})$");

    record CommitEntry(String id, String summary, String shortSha, String href) {}

    private GitHubReleaseXmlParser() {}

    static List<CommitEntry> parseCommitAtomFeed(byte[] xmlBytes)
            throws ParserConfigurationException, SAXException, IOException {
        Document doc = createSecureXmlFactory().newDocumentBuilder().parse(new ByteArrayInputStream(xmlBytes));
        Element root = doc.getDocumentElement();
        if (root == null) {
            return List.of();
        }
        List<CommitEntry> entries = new ArrayList<>();
        NodeList children = root.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (!(node instanceof Element entry) || !"entry".equals(localOrTagName(entry))) {
                continue;
            }
            parseCommitEntry(entry).ifPresent(entries::add);
        }
        return entries;
    }

    static Optional<RemoteRelease> parseAtomFeed(byte[] xmlBytes, UpdateChannel channel)
            throws ParserConfigurationException, SAXException, IOException {
        Document doc = createSecureXmlFactory().newDocumentBuilder().parse(new ByteArrayInputStream(xmlBytes));
        Element root = doc.getDocumentElement();
        if (root == null) {
            throw new SAXException("Missing XML root element");
        }
        if (!"feed".equals(localOrTagName(root))) {
            throw new SAXException("Expected Atom <feed> root element");
        }

        Optional<RemoteRelease> best = Optional.empty();
        NodeList children = root.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (!(node instanceof Element entry) || !"entry".equals(localOrTagName(entry))) {
                continue;
            }
            best = GitHubReleaseJsonParser.pickHigher(best, parseAtomEntry(entry, channel));
        }
        return best;
    }

    private static Optional<CommitEntry> parseCommitEntry(Element entry) {
        String id = childElementText(entry, "id")
                .flatMap(GitHubReleaseJsonParser::blankToOptional)
                .orElse(null);
        String href = extractAtomLinkHref(entry).orElse(null);
        String contentSummary = childElementText(entry, "content")
                .map(GitHubReleaseXmlParser::atomHtmlToMarkdown)
                .map(GitHubReleaseXmlParser::firstNonBlankLine)
                .flatMap(GitHubReleaseJsonParser::blankToOptional)
                .orElse(null);
        String titleSummary = childElementText(entry, "title")
                .map(GitHubReleaseXmlParser::firstNonBlankLine)
                .flatMap(GitHubReleaseJsonParser::blankToOptional)
                .orElse(null);
        String summary = contentSummary != null ? contentSummary : titleSummary;
        if (summary == null) {
            return Optional.empty();
        }
        return Optional.of(new CommitEntry(id, summary, extractShortSha(id), href));
    }

    private static String extractShortSha(String id) {
        if (id == null) {
            return null;
        }
        Matcher shaMatcher = COMMIT_ID_SHA_PATTERN.matcher(id);
        if (!shaMatcher.find()) {
            return null;
        }
        String fullSha = shaMatcher.group(1);
        return fullSha.length() > 7 ? fullSha.substring(0, 7) : fullSha;
    }

    private static Optional<RemoteRelease> parseAtomEntry(Element entry, UpdateChannel channel) {
        String href = extractAtomLinkHref(entry).orElse(null);
        String idText = childElementText(entry, "id").orElse(null);
        String tagName = extractTagFromUrlOrId(href, idText).orElse(null);
        if (tagName == null || tagName.isEmpty() || tagName.length() > MAX_TAG_LENGTH) {
            return Optional.empty();
        }
        Optional<SemVer> parsed = SemVer.tryParse(tagName);
        if (parsed.isEmpty()) {
            return Optional.empty();
        }
        SemVer version = parsed.get();
        if (version.normalized().length() > MAX_TAG_LENGTH) {
            return Optional.empty();
        }
        boolean prerelease = version.isPrerelease();
        if (channel == UpdateChannel.STABLE && prerelease) {
            return Optional.empty();
        }

        String title = childElementText(entry, "title")
                .flatMap(GitHubReleaseJsonParser::blankToOptional)
                .orElse(null);
        String body = childElementText(entry, "content")
                .map(GitHubReleaseXmlParser::atomHtmlToMarkdown)
                .flatMap(GitHubReleaseJsonParser::blankToOptional)
                .orElse(null);
        OffsetDateTime publishedAt = childElementText(entry, "updated")
                .flatMap(GitHubReleaseJsonParser::parsePublishedAt)
                .orElse(null);
        return Optional.of(new RemoteRelease(tagName, version, title, body, href, prerelease, publishedAt));
    }

    private static DocumentBuilderFactory createSecureXmlFactory() throws ParserConfigurationException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        factory.setNamespaceAware(true);
        return factory;
    }

    private static Optional<String> extractAtomLinkHref(Element entry) {
        NodeList children = entry.getChildNodes();
        String fallback = null;
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (!(node instanceof Element el) || !"link".equals(localOrTagName(el))) {
                continue;
            }
            String href = GitHubReleaseJsonParser.blankToOptional(el.getAttribute("href")).orElse(null);
            if (href == null || (!href.startsWith("https://") && !href.startsWith("http://"))) {
                continue;
            }
            String rel = el.getAttribute("rel");
            if (rel == null || rel.isBlank() || "alternate".equalsIgnoreCase(rel.strip())) {
                return Optional.of(href);
            }
            if (fallback == null) {
                fallback = href;
            }
        }
        return Optional.ofNullable(fallback);
    }

    private static Optional<String> childElementText(Element parent, String targetName) {
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node instanceof Element el && targetName.equals(localOrTagName(el))) {
                return Optional.ofNullable(el.getTextContent());
            }
        }
        return Optional.empty();
    }

    private static String localOrTagName(Element element) {
        return element.getLocalName() != null ? element.getLocalName() : element.getTagName();
    }

    private static Optional<String> extractTagFromUrlOrId(String href, String idText) {
        if (href != null) {
            Matcher matcher = TAG_IN_URL_PATTERN.matcher(href);
            if (matcher.find()) {
                try {
                    return GitHubReleaseJsonParser.blankToOptional(
                            URLDecoder.decode(matcher.group(1), StandardCharsets.UTF_8));
                } catch (IllegalArgumentException ignored) {
                    return GitHubReleaseJsonParser.blankToOptional(matcher.group(1));
                }
            }
        }
        if (idText != null) {
            int lastSlash = idText.lastIndexOf('/');
            if (lastSlash >= 0 && lastSlash + 1 < idText.length()) {
                return GitHubReleaseJsonParser.blankToOptional(idText.substring(lastSlash + 1));
            }
        }
        return Optional.empty();
    }

    private static String firstNonBlankLine(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        for (String line : raw.split("\\R")) {
            String stripped = line.strip();
            if (!stripped.isEmpty()) {
                return stripped;
            }
        }
        return "";
    }

    private static String atomHtmlToMarkdown(String rawHtml) {
        if (rawHtml == null || rawHtml.isBlank()) {
            return "";
        }
        String text = rawHtml
                .replaceAll("(?i)<h[1-6][^>]*>", "\n## ")
                .replaceAll("(?i)</h[1-6]>", "\n\n")
                .replaceAll("(?i)<li[^>]*>", "\n- ")
                .replaceAll("(?i)</li>", "")
                .replaceAll("(?i)<br\\s*/?>", "\n")
                .replaceAll("(?i)</p>", "\n\n")
                .replaceAll("(?i)</(?:ul|ol|pre|blockquote|div)>", "\n\n")
                .replaceAll("(?is)<code[^>]*>(.*?)</code>", "`$1`")
                .replaceAll("<[^>]+>", "")
                .replace("&nbsp;", " ")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&amp;", "&");
        return text.replaceAll("\\n{3,}", "\n\n").strip();
    }
}
