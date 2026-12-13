package com.elexvx.humite.updates;

import com.elexvx.humite.updates.GitHubReleaseClient.RemoteRelease;
import com.elexvx.humite.updates.SystemUpdateModels.UpdateChannel;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import tools.jackson.databind.JsonNode;

/** Parses static update manifests and GitHub Releases REST API JSON payloads. */
final class GitHubReleaseJsonParser {
    private static final int MAX_TAG_LENGTH = 100;

    private GitHubReleaseJsonParser() {}

    static Optional<Optional<RemoteRelease>> parseManifestNode(JsonNode root, UpdateChannel channel) {
        if (root == null) {
            return Optional.empty();
        }
        if (root.isArray()) {
            return Optional.of(selectLatestRelease(root, channel));
        }
        if (!root.isObject()) {
            return Optional.empty();
        }
        boolean hasReleases = root.has("releases");
        boolean hasStable = root.has("stable");
        boolean hasPrerelease = root.has("prerelease");
        if (!hasReleases && !hasStable && !hasPrerelease) {
            return Optional.empty();
        }
        Optional<RemoteRelease> best = Optional.empty();
        if (hasReleases) {
            JsonNode releasesNode = root.get("releases");
            if (releasesNode != null && !releasesNode.isNull()) {
                if (!releasesNode.isArray()) {
                    return Optional.empty();
                }
                best = pickHigher(best, selectLatestRelease(releasesNode, channel));
            }
        }
        if (hasStable) {
            best = pickHigher(best, parseReleaseObject(root.get("stable"), channel));
        }
        if (channel == UpdateChannel.PRERELEASE && hasPrerelease) {
            best = pickHigher(best, parseReleaseObject(root.get("prerelease"), channel));
        }
        return Optional.of(best);
    }

    static Optional<RemoteRelease> selectLatestRelease(JsonNode arrayNode, UpdateChannel channel) {
        Optional<RemoteRelease> best = Optional.empty();
        for (JsonNode item : arrayNode) {
            best = pickHigher(best, parseReleaseObject(item, channel));
        }
        return best;
    }

    static Optional<RemoteRelease> parseReleaseObject(JsonNode item, UpdateChannel channel) {
        if (item == null || !item.isObject() || item.path("draft").asBoolean(false)) {
            return Optional.empty();
        }
        String tagName = textField(item, "tag_name", "tagName").orElse("");
        if (tagName.isEmpty() || tagName.length() > MAX_TAG_LENGTH) {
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
        boolean jsonPrerelease = item.path("prerelease").asBoolean(false);
        boolean effectivePrerelease = jsonPrerelease || version.isPrerelease();
        if (channel == UpdateChannel.STABLE && effectivePrerelease) {
            return Optional.empty();
        }

        String name = textField(item, "name", "title").orElse(null);
        String body = rawTextField(item, "body");
        String htmlUrl = textField(item, "html_url", "htmlUrl").orElse(null);
        OffsetDateTime publishedAt = textField(item, "published_at", "publishedAt")
                .flatMap(GitHubReleaseJsonParser::parsePublishedAt)
                .orElse(null);
        return Optional.of(new RemoteRelease(tagName, version, name, body, htmlUrl, effectivePrerelease, publishedAt));
    }

    static Optional<RemoteRelease> pickHigher(Optional<RemoteRelease> first, Optional<RemoteRelease> second) {
        if (first.isEmpty()) {
            return second;
        }
        if (second.isEmpty()) {
            return first;
        }
        return second.get().version().isNewerThan(first.get().version()) ? second : first;
    }

    static Optional<OffsetDateTime> parsePublishedAt(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(OffsetDateTime.parse(raw.strip()));
        } catch (DateTimeParseException ex) {
            return Optional.empty();
        }
    }

    static Optional<String> blankToOptional(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String trimmed = raw.strip();
        return trimmed.isEmpty() ? Optional.empty() : Optional.of(trimmed);
    }

    private static Optional<String> textField(JsonNode node, String primary, String fallback) {
        JsonNode field = node.path(primary);
        if (field.isMissingNode() || field.isNull()) {
            field = node.path(fallback);
        }
        return blankToOptional(field.asString(null));
    }

    private static String rawTextField(JsonNode node, String name) {
        JsonNode field = node.path(name);
        return field.isMissingNode() || field.isNull() ? null : field.asString(null);
    }
}
