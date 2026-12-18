package com.newsrater.management;

import static org.assertj.core.api.Assertions.assertThat;

import com.newsrater.dto.ManagementBriefDto;
import com.newsrater.dto.ManagementLeanSliceDto;
import com.newsrater.model.DateKeys;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "spring.datasource.url=jdbc:h2:mem:management-brief;DB_CLOSE_DELAY=-1",
        "spring.task.scheduling.enabled=false",
        "news-rater.flags.image-backfill=false",
        "news-rater.flags.ingest=false",
        "news-rater.flags.cluster=false",
        "news-rater.flags.office=false",
        "news-rater.flags.office-seed=false",
        "news-rater.flags.management-writes=false",
        "server.port=0"
})
class ManagementBriefTest {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ManagementService management;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM PUBLIC.fact_article");
        jdbc.update("DELETE FROM PUBLIC.dim_story");
        jdbc.update("DELETE FROM PUBLIC.dim_outlet WHERE domain LIKE 'brief-%.example'");
    }

    @Test
    void trackedPercentsSumToOneHundredAndUntrackedStaysOut() {
        List<ManagementLeanSliceDto> even = ManagementService.leanSlices(Map.of(
                "LEFT", 1L,
                "LEAN_LEFT", 1L,
                "CENTER", 1L,
                "RIGHT", 1L,
                "UNTRACKED", 9L));
        assertThat(even).extracting(ManagementLeanSliceDto::id)
                .containsExactly("LEFT", "LEAN_LEFT", "CENTER", "LEAN_RIGHT", "RIGHT", "UNTRACKED");
        assertThat(even).extracting(ManagementLeanSliceDto::pct).containsExactly(25, 25, 25, 0, 25, null);
        assertThat(even.get(5).count()).isEqualTo(9);

        List<ManagementLeanSliceDto> remainder = ManagementService.leanSlices(Map.of(
                "LEFT", 1L, "LEAN_LEFT", 1L, "CENTER", 1L));
        assertThat(remainder.stream().limit(5).mapToInt(slice -> slice.pct()).sum()).isEqualTo(100);
        assertThat(remainder.get(3).count()).isZero();
        assertThat(remainder.get(3).pct()).isZero();
        assertThat(remainder.get(4).pct()).isZero();
        assertThat(remainder.get(5).pct()).isNull();

        List<ManagementLeanSliceDto> none = ManagementService.leanSlices(Map.of("UNTRACKED", 2L));
        assertThat(none.stream().limit(5).mapToInt(slice -> slice.pct()).sum()).isZero();
        assertThat(none.get(5).pct()).isNull();
        assertThat(none.get(5).count()).isEqualTo(2);
    }

    @Test
    void pipelineStateFollowsTheSchedulerHeartbeat() {
        Instant now = Instant.parse("2026-12-17T22:00:00Z");
        Duration poll = Duration.ofMinutes(1);
        assertThat(ManagementService.runState(false, true, now, now, poll, Duration.ofHours(1))).isEqualTo("off");
        assertThat(ManagementService.runState(true, false, now, now, poll, Duration.ofHours(1))).isEqualTo("down");
        assertThat(ManagementService.runState(true, true, now.minusSeconds(30), now, poll, Duration.ofHours(1)))
                .isEqualTo("running");
        assertThat(ManagementService.runState(true, true, now.minus(Duration.ofMinutes(10)), now, poll, Duration.ofHours(1)))
                .isEqualTo("down");
        assertThat(ManagementService.runState(true, true, null, now, poll, Duration.ofSeconds(30)))
                .isEqualTo("starting");
        assertThat(ManagementService.runState(true, true, null, now, poll, Duration.ofMinutes(5)))
                .isEqualTo("down");
    }

    @Test
    void emptyClusteredStoryIsHiddenAndTheMixUsesArticlesOnStories() {
        Instant now = Instant.parse("2026-12-17T22:00:00Z");
        long manual = story("Manual with articles", "MANUAL", now.minus(2, ChronoUnit.MINUTES));
        long clustered = story("Clustered with a story", "CLUSTERED", now.minus(1, ChronoUnit.MINUTES));
        story("Empty manual", "MANUAL", now);
        story("Empty clustered", "CLUSTERED", now.minus(3, ChronoUnit.MINUTES));

        long left = outlet("brief-left.example", "LEFT");
        long leanLeft = outlet("brief-lean-left.example", "LEAN_LEFT");
        long center = outlet("brief-center.example", "CENTER");
        long right = outlet("brief-right.example", "RIGHT");

        article(manual, "https://brief-left.example/a", left, "brief-left.example");
        article(manual, "https://brief-center.example/a", center, "brief-center.example");
        article(manual, "https://brief-right.example/a", right, "brief-right.example");
        article(manual, "https://brief-unknown.example/a", null, "brief-unknown.example");
        article(clustered, "https://brief-lean-left.example/a", leanLeft, "brief-lean-left.example");

        ManagementBriefDto brief = management.overview().brief();

        assertThat(brief.articlesOnSite()).isEqualTo(5);
        assertThat(brief.storiesShown()).isEqualTo(3);
        assertThat(brief.shown()).extracting(story -> story.title())
                .containsExactly("Empty manual", "Clustered with a story", "Manual with articles");
        assertThat(brief.shown()).extracting(story -> story.articleCount()).containsExactly(0L, 1L, 4L);
        assertThat(brief.lean()).extracting(ManagementLeanSliceDto::id)
                .containsExactly("LEFT", "LEAN_LEFT", "CENTER", "LEAN_RIGHT", "RIGHT", "UNTRACKED");
        assertThat(brief.lean()).extracting(ManagementLeanSliceDto::count)
                .containsExactly(1L, 1L, 1L, 0L, 1L, 1L);
        assertThat(brief.lean()).extracting(ManagementLeanSliceDto::pct)
                .containsExactly(25, 25, 25, 0, 25, null);
        assertThat(brief.clustering().enabled()).isFalse();
        assertThat(brief.clustering().runState()).isEqualTo("off");
        assertThat(brief.clustering().accuracy()).isEqualTo("Insufficient evaluation data");
        assertThat(brief.clustering().joined()).isZero();
        assertThat(brief.clustering().waiting()).isZero();
    }

    private long story(String title, String origin, Instant created) {
        jdbc.update("""
                INSERT INTO PUBLIC.dim_story (title, origin, created_at, created_date_key)
                VALUES (?, ?, ?, ?)
                """, title, origin, Timestamp.from(created), DateKeys.toKey(created));
        Long id = jdbc.queryForObject(
                "SELECT story_key FROM PUBLIC.dim_story WHERE title = ?", Long.class, title);
        assertThat(id).isNotNull();
        return id;
    }

    private long outlet(String domain, String bias) {
        jdbc.update(
                "INSERT INTO PUBLIC.dim_outlet (domain, name, bias) VALUES (?, ?, ?)",
                domain, domain, bias);
        Long id = jdbc.queryForObject(
                "SELECT outlet_key FROM PUBLIC.dim_outlet WHERE domain = ?", Long.class, domain);
        assertThat(id).isNotNull();
        return id;
    }

    private void article(long storyId, String url, Long outletId, String domain) {
        jdbc.update(
                """
                INSERT INTO PUBLIC.fact_article (url, title, story_key, fetch_status, domain, outlet_key)
                VALUES (?, 'Headline', ?, 'OK', ?, ?)
                """,
                new Object[] {url, storyId, domain, outletId},
                new int[] {Types.VARCHAR, Types.BIGINT, Types.VARCHAR, Types.BIGINT});
    }
}
