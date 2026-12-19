package com.newsrater.management;

import com.newsrater.dto.ManagementActivityItemDto;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Presentation grouping. Rows that share a recorded correlation id, or a recorded ingest run and the
 * same story, become one timeline entry. Rows with neither stay separate. Time proximity is not a key.
 */
final class ActivityPresentation {

    private static final Comparator<ManagementActivityItemDto> NEWEST = Comparator
            .comparing((ManagementActivityItemDto item) -> Instant.parse(item.at())).reversed()
            .thenComparing(ManagementActivityItemDto::id, Comparator.reverseOrder());

    private ActivityPresentation() {
    }

    static List<ManagementActivityItemDto> group(List<ManagementActivityItemDto> items) {
        Map<String, List<ManagementActivityItemDto>> buckets = new LinkedHashMap<>();
        List<ManagementActivityItemDto> alone = new ArrayList<>();
        for (ManagementActivityItemDto item : items) {
            String key = groupKey(item);
            if (key == null) {
                alone.add(item);
            } else {
                buckets.computeIfAbsent(key, ignored -> new ArrayList<>()).add(item);
            }
        }
        List<ManagementActivityItemDto> grouped = new ArrayList<>(alone);
        for (Map.Entry<String, List<ManagementActivityItemDto>> entry : buckets.entrySet()) {
            List<ManagementActivityItemDto> members = entry.getValue();
            grouped.add(members.size() == 1 ? members.get(0) : collapse(entry.getKey(), members));
        }
        grouped.sort(NEWEST);
        return List.copyOf(grouped);
    }

    static boolean noopCoverage(ManagementActivityItemDto item) {
        return item != null && "COVERAGE_UPDATED".equals(item.type())
                && ActivityCoverage.unchanged(item.previousValue(), item.updatedValue());
    }

    /** Null when this row must stay on its own. */
    static String groupKey(ManagementActivityItemDto item) {
        if (item == null || item.type() == null) {
            return null;
        }
        if ("ARTICLES_COLLECTED".equals(item.type())) {
            return item.correlationId() == null || item.correlationId().isBlank() ? null : "collect:" + item.correlationId();
        }
        if (!storyEvent(item.type()) || item.storyRef() == null || item.storyRef().isBlank()) {
            return null;
        }
        if (item.correlationId() != null && !item.correlationId().isBlank()) {
            return "story:" + item.storyRef() + ":c:" + item.correlationId();
        }
        if (item.jobId() != null && !item.jobId().isBlank()) {
            return "story:" + item.storyRef() + ":j:" + item.jobId();
        }
        return null;
    }

    static String groupId(String key) {
        return "g-" + Base64.getUrlEncoder().withoutPadding().encodeToString(key.getBytes(StandardCharsets.UTF_8));
    }

    /** Null when {@code id} is not a grouped entry. */
    static String keyOf(String id) {
        if (id == null || !id.startsWith("g-")) {
            return null;
        }
        try {
            return new String(Base64.getUrlDecoder().decode(id.substring(2)), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    static boolean important(ManagementActivityItemDto item) {
        if (item == null) {
            return false;
        }
        if (!item.automatic()) {
            return true;
        }
        if ("ERROR".equals(item.severity()) || "WARNING".equals(item.severity())) {
            return true;
        }
        String category = item.category();
        if ("PUBLISHING".equals(category) || "CORRECTIONS".equals(category) || "SOURCES".equals(category)
                || "ALGORITHM".equals(category) || "ERRORS".equals(category) || "CONFIG".equals(category)) {
            return true;
        }
        if ("COVERAGE_UPDATED".equals(item.type())) {
            return true;
        }
        return item.previousValue() != null || item.updatedValue() != null;
    }

    private static boolean storyEvent(String type) {
        return switch (type) {
            case "STORY_STARTED", "ARTICLE_JOINED", "DUPLICATE_JOINED", "ARTICLE_HELD", "COVERAGE_UPDATED" -> true;
            default -> false;
        };
    }

    private static ManagementActivityItemDto collapse(String key, List<ManagementActivityItemDto> members) {
        List<ManagementActivityItemDto> ordered = new ArrayList<>(members);
        ordered.sort(NEWEST);
        ManagementActivityItemDto newest = ordered.get(0);
        if (key.startsWith("collect:")) {
            return collapseCollected(key, ordered, newest);
        }
        return collapseStory(key, ordered, newest);
    }

    private static ManagementActivityItemDto collapseCollected(
            String key, List<ManagementActivityItemDto> ordered, ManagementActivityItemDto newest) {
        long articles = 0;
        boolean counted = true;
        List<String> sources = new ArrayList<>();
        for (ManagementActivityItemDto member : ordered) {
            if (member.count() == null) {
                counted = false;
            } else {
                articles += member.count();
            }
            if (member.sourceName() != null && !member.sourceName().isBlank() && !sources.contains(member.sourceName())) {
                sources.add(member.sourceName());
            }
        }
        String source = sources.size() == 1 ? sources.get(0) : null;
        return copy(newest, groupId(key), "ARTICLES_COLLECTED", "COLLECTION", newest.at(), true, null,
                null, null, null, null, null, source,
                counted ? articles : null, null, null,
                null, null, newest.correlationId(), null, null, ordered.size(),
                sources.isEmpty() ? null : sources.size(), "SOURCE", "COLLECTION",
                sources.size() == 1 ? newest.sourceCode() : null);
    }

    private static ManagementActivityItemDto collapseStory(
            String key, List<ManagementActivityItemDto> ordered, ManagementActivityItemDto newest) {
        int placed = 0;
        int held = 0;
        int started = 0;
        List<String> sources = new ArrayList<>();
        ManagementActivityItemDto coverage = null;
        ManagementActivityItemDto story = null;
        boolean automatic = true;
        String actor = null;
        boolean mixedActor = false;
        String version = null;
        boolean mixedVersion = false;
        String severity = null;
        for (ManagementActivityItemDto member : ordered) {
            switch (member.type()) {
                case "STORY_STARTED" -> started++;
                case "ARTICLE_JOINED", "DUPLICATE_JOINED" -> placed++;
                case "ARTICLE_HELD" -> held++;
                case "COVERAGE_UPDATED" -> {
                    if (coverage == null) {
                        coverage = member;
                    }
                }
                default -> {
                }
            }
            if (member.storyRef() != null && story == null) {
                story = member;
            }
            if (member.sourceName() != null && !member.sourceName().isBlank() && !sources.contains(member.sourceName())) {
                sources.add(member.sourceName());
            }
            if (!member.automatic()) {
                automatic = false;
                if (actor == null) {
                    actor = member.actor();
                } else if (member.actor() != null && !member.actor().equals(actor)) {
                    mixedActor = true;
                }
            }
            if (member.algorithmVersion() != null) {
                if (version == null) {
                    version = member.algorithmVersion();
                } else if (!member.algorithmVersion().equals(version)) {
                    mixedVersion = true;
                }
            }
            severity = worse(severity, member.severity());
        }
        String type = placed > 0 || started > 0
                ? (placed == 0 && started > 0 ? "STORY_STARTED" : "ARTICLE_JOINED")
                : held > 0 ? "ARTICLE_HELD" : "COVERAGE_UPDATED";
        int articleCount = "ARTICLE_HELD".equals(type) ? held : placed + started;
        String category = ActivityTypes.category(type, automatic);
        ManagementActivityItemDto basis = story == null ? newest : story;
        String source = sources.size() == 1 ? sources.get(0) : null;
        return copy(basis, groupId(key), type, category, newest.at(), automatic, mixedActor ? null : actor,
                basis.storyRef(), basis.storyId(), basis.storyHeadline(),
                articleCount == 1 ? basis.articleId() : null,
                articleCount == 1 ? basis.articleHeadline() : null,
                source,
                articleCount > 0 ? (long) articleCount : null,
                coverage == null ? null : coverage.previousValue(),
                coverage == null ? null : coverage.updatedValue(),
                severity, coverage == null ? null : coverage.reason(),
                basis.correlationId(), basis.jobId(), mixedVersion ? null : version, ordered.size(),
                sources.isEmpty() ? null : sources.size(),
                "STORY", category, sources.size() == 1 ? basis.sourceCode() : null);
    }

    private static String worse(String current, String next) {
        if ("ERROR".equals(current) || "ERROR".equals(next)) {
            return "ERROR";
        }
        if ("WARNING".equals(current) || "WARNING".equals(next)) {
            return "WARNING";
        }
        return null;
    }

    private static ManagementActivityItemDto copy(
            ManagementActivityItemDto basis,
            String id,
            String type,
            String category,
            String at,
            boolean automatic,
            String actor,
            String storyRef,
            Long storyId,
            String storyHeadline,
            Long articleId,
            String articleHeadline,
            String sourceName,
            Long count,
            String previous,
            String updated,
            String severity,
            String reason,
            String correlationId,
            String jobId,
            String algorithmVersion,
            Integer related,
            Integer sources,
            String entityType,
            String service,
            String sourceCode) {
        return new ManagementActivityItemDto(
                id, type, category, at, automatic, actor, storyRef, storyId, storyHeadline,
                articleId, articleHeadline, sourceName, count, previous, updated,
                severity, reason, correlationId, jobId, algorithmVersion, related, sources, entityType, service, sourceCode);
    }
}
