package com.newsrater.management;

import static org.assertj.core.api.Assertions.assertThat;

import com.newsrater.dto.ManagementActivityItemDto;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class ActivityPresentationTest {

    private static final Instant AT = Instant.parse("2026-12-18T15:00:00Z");

    @Test
    void groupsOnlyRowsThatShareARecordedRelationship() {
        ManagementActivityItemDto first = join("audit-1", "e7", "c-1", null, AT);
        ManagementActivityItemDto second = join("audit-2", "e7", "c-1", null, AT.plusSeconds(1));
        ManagementActivityItemDto third = join("audit-3", "e7", "c-1", null, AT.plusSeconds(2));
        ManagementActivityItemDto otherStory = join("audit-4", "e8", "c-1", null, AT.plusSeconds(3));
        ManagementActivityItemDto unlinked = join("audit-5", "e9", null, null, AT.plusSeconds(4));
        ManagementActivityItemDto alsoUnlinked = join("audit-6", "e9", null, null, AT.plusSeconds(5));
        ManagementActivityItemDto sameRun = join("audit-7", "e10", null, "44", AT.plusSeconds(6));
        ManagementActivityItemDto sameRunToo = join("audit-8", "e10", null, "44", AT.plusSeconds(7));

        List<ManagementActivityItemDto> grouped = ActivityPresentation.group(List.of(
                first, second, third, otherStory, unlinked, alsoUnlinked, sameRun, sameRunToo));

        ManagementActivityItemDto story = grouped.stream().filter(item -> "e7".equals(item.storyRef())).findFirst().orElseThrow();
        assertThat(story.related()).isEqualTo(3);
        assertThat(story.count()).isEqualTo(3);
        assertThat(story.id()).startsWith("g-");
        assertThat(grouped.stream().filter(item -> "e8".equals(item.storyRef()))).hasSize(1);
        assertThat(grouped.stream().filter(item -> "e9".equals(item.storyRef())).map(ManagementActivityItemDto::id))
                .containsExactlyInAnyOrder("audit-5", "audit-6");
        ManagementActivityItemDto run = grouped.stream().filter(item -> "e10".equals(item.storyRef())).findFirst().orElseThrow();
        assertThat(run.related()).isEqualTo(2);
        assertThat(grouped).hasSize(5);
    }

    @Test
    void foldsACoverageChangeIntoTheStoryGroupAndLeavesIdenticalSnapshotsOut() {
        String same = ActivityCoverage.encode(0, 0, 0, 0, 0, 0, 0, 0, 0, 0);
        String before = ActivityCoverage.encode(50, 50, 0, 1, 0, 1, 0, 0, 0, 2);
        String after = ActivityCoverage.encode(50, 50, 0, 2, 0, 2, 0, 0, 1, 4);
        assertThat(ActivityCoverage.unchanged(same, same)).isTrue();
        assertThat(ActivityCoverage.unchanged(before, after)).isFalse();
        assertThat(ActivityCoverage.unchanged("0/0/0", "0/0/0")).isFalse();

        ManagementActivityItemDto join = join("audit-1", "e7", "c-1", null, AT);
        ManagementActivityItemDto coverage = coverage("coverage-9", "e7", "c-1", before, after, AT.plusSeconds(1));
        List<ManagementActivityItemDto> grouped = ActivityPresentation.group(List.of(join, coverage));
        assertThat(grouped).hasSize(1);
        assertThat(grouped.get(0).updatedValue()).isEqualTo(after);
        assertThat(grouped.get(0).previousValue()).isEqualTo(before);
        assertThat(ActivityPresentation.important(grouped.get(0))).isTrue();
        assertThat(ActivityPresentation.important(join)).isFalse();
    }

    @Test
    void groupsCollectedRunsThatShareAPollAndKeepsFailuresSeparate() {
        ManagementActivityItemDto reuters = collected("run-1", "i-9", "Reuters", 3, AT);
        ManagementActivityItemDto ap = collected("run-2", "i-9", "Associated Press", 9, AT.plusSeconds(1));
        ManagementActivityItemDto failed = item("run-3", "COLLECTION_FAILED", "ERRORS", null, null, null, true, AT);
        List<ManagementActivityItemDto> grouped = ActivityPresentation.group(List.of(reuters, ap, failed));
        assertThat(grouped).hasSize(2);
        ManagementActivityItemDto batch = grouped.stream().filter(row -> "ARTICLES_COLLECTED".equals(row.type())).findFirst().orElseThrow();
        assertThat(batch.count()).isEqualTo(12);
        assertThat(batch.sources()).isEqualTo(2);
        assertThat(batch.related()).isEqualTo(2);
        assertThat(grouped).anyMatch(row -> "run-3".equals(row.id()));
    }

    private static ManagementActivityItemDto join(String id, String story, String correlation, String job, Instant at) {
        return item(id, "ARTICLE_JOINED", "GROUPING", story, correlation, job, true, at);
    }

    private static ManagementActivityItemDto collected(String id, String correlation, String source, long count, Instant at) {
        return ManagementActivityItemDto.of(
                id, "ARTICLES_COLLECTED", "COLLECTION", at.toString(), true, null,
                null, null, null, null, null, source, count, null, null)
                .with(null, null, correlation, null, null, null, null, "SOURCE", "COLLECTION", null);
    }

    private static ManagementActivityItemDto coverage(
            String id, String story, String correlation, String previous, String updated, Instant at) {
        return ManagementActivityItemDto.of(
                id, "COVERAGE_UPDATED", "COVERAGE", at.toString(), true, null,
                story, null, "A story", null, null, null, null, previous, updated)
                .with(null, "PUBLISH", correlation, null, null, null, null, "STORY", "COVERAGE", null);
    }

    private static ManagementActivityItemDto item(
            String id, String type, String category, String story, String correlation, String job, boolean automatic, Instant at) {
        return ManagementActivityItemDto.of(
                id, type, category, at.toString(), automatic, null,
                story, null, "A story", 1L, "Headline", "Reuters", null, null, null)
                .with(null, null, correlation, job, null, null, null, "STORY", category, null);
    }
}
