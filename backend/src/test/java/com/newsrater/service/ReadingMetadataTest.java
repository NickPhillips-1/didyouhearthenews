package com.newsrater.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.newsrater.dto.EditorialNoteDto;
import com.newsrater.dto.EditorialNoteDto.Kind;
import com.newsrater.dto.ReadingDto;
import com.newsrater.model.Article;
import com.newsrater.model.Bias;
import com.newsrater.model.Outlet;
import com.newsrater.model.Story;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.test.util.ReflectionTestUtils;

class ReadingMetadataTest {

    @Test
    void distinctPublishersSkipFailedFetchesAndFutureDates() {
        Story story = new Story("Event", Story.Origin.CLUSTERED);
        Article first = new Article("https://one.test/a", "one.test");
        first.setOutlet(new Outlet("one.test", "Desk", Bias.LEAN_LEFT));
        first.setPublishedAt(Instant.parse("2025-01-01T01:00:00Z"));
        first.setTitle("Event");
        first.setExcerpt("The council approved the plan after a long debate.");
        Article copy = new Article("https://one.test/b", "one.test");
        copy.setOutlet(first.getOutlet());
        copy.setTitle("Event again");
        copy.setExcerpt("A second Desk report.");
        copy.setPublishedAt(Instant.parse("2025-01-01T02:00:00Z"));
        Article proposed = new Article("https://two.test/a", "two.test");
        proposed.setTitle("Another headline");
        proposed.setExcerpt("Another headline");
        Article failed = new Article("https://three.test/a", "three.test");
        failed.setFetchStatus(Article.FetchStatus.FAILED);
        failed.setOutlet(new Outlet("three.test", "Failed Desk", Bias.RIGHT));
        failed.setPublishedAt(Instant.now());
        Article future = new Article("https://four.test/a", "four.test");
        future.setTitle("Later");
        future.setExcerpt("A later report.");
        future.setPublishedAt(Instant.now().plusSeconds(3600));

        ReadingDto row = ReadingMetadata.from(
                story, List.of(first, copy, proposed, failed, future), List.of(), null, Map.of("two.test", Bias.RIGHT));

        assertThat(row.publicationCount()).isEqualTo(3);
        assertThat(row.ratedPublicationCount()).isEqualTo(2);
        assertThat(row.latestReportAt()).isEqualTo(copy.getPublishedAt());
        assertThat(row.headlineOnly()).isFalse();
        assertThat(row.summary()).isEqualTo("The council approved the plan after a long debate.");
        assertThat(row.source()).isEqualTo("Desk");
        assertThat(row.url()).isEqualTo(first.getUrl());
        assertThat(row.developmentAt()).isNull();
    }

    @Test
    void headlineOnlyWhenEveryExcerptEqualsTheArticleTitle() {
        Story story = new Story("Event", Story.Origin.CLUSTERED);
        Article first = new Article("https://one.test/a", "one.test");
        first.setTitle("Event");
        first.setExcerpt("Event");
        Article second = new Article("https://two.test/a", "two.test");
        second.setTitle("Another headline");
        second.setExcerpt("Another headline");

        ReadingDto row = ReadingMetadata.from(story, List.of(first, second), List.of(), null, Map.of());

        assertThat(row.headlineOnly()).isTrue();
        assertThat(row.summary()).isNull();
        assertThat(row.publicationCount()).isEqualTo(2);
    }

    @Test
    void reviewedSummaryAndDevelopmentNotesFillReading() {
        Story story = new Story("Event", Story.Origin.MANUAL);
        Article article = new Article("https://one.test/a", "one.test");
        article.setTitle("Event");
        article.setExcerpt("Event");
        Instant updated = Instant.parse("2026-01-03T00:00:00Z");
        Instant corrected = Instant.parse("2026-01-04T00:00:00Z");
        List<EditorialNoteDto> notes = List.of(
                new EditorialNoteDto(Kind.SUMMARY, "Reviewed dek.", "Desk", "https://one.test/a",
                        null, false, null, null),
                new EditorialNoteDto(Kind.IMPACT, "Homes lost power.", "Desk", "https://one.test/a",
                        null, false, null, null),
                new EditorialNoteDto(Kind.FACT, "The vote was 5-2.", "Record", "https://record.test/item",
                        null, true, null, null),
                new EditorialNoteDto(Kind.UPDATE, "Crews restored power.", "Desk", "https://one.test/a",
                        updated, false, null, null),
                new EditorialNoteDto(Kind.CORRECTION, "The earlier count was wrong.", "Desk", "https://one.test/a",
                        corrected, false, null, null),
                new EditorialNoteDto(Kind.PHOTO, "Harbor at dusk.", "Desk", "https://one.test/a",
                        null, false, "https://cdn.test/harbor.jpg", "Harbor lights"));

        ReadingDto row = ReadingMetadata.from(story, List.of(article), notes, null, Map.of());

        assertThat(row.summary()).isEqualTo("Reviewed dek.");
        assertThat(row.source()).isEqualTo("Desk");
        assertThat(row.url()).isEqualTo("https://one.test/a");
        assertThat(row.hasImpact()).isTrue();
        assertThat(row.hasEvidence()).isTrue();
        assertThat(row.headlineOnly()).isFalse();
        assertThat(row.developmentAt()).isEqualTo(corrected);
        assertThat(row.photo()).extracting(EditorialNoteDto::kind).isEqualTo(Kind.PHOTO);
    }

    @Test
    void bindReviewedCopyAndWithholdItAfterAChangeInTheEdition() {
        Story story = new Story("Event", Story.Origin.CLUSTERED);
        ReflectionTestUtils.setField(story, "id", 9L);
        Article first = new Article("https://one.test/a", "one.test");
        String root = "news-rater.editorial.stories[9].";
        String note = root + "notes[0].";
        EditorialNotes copy = new EditorialNotes();
        new Binder(new MapConfigurationPropertySource(Map.of(
                root + "title", story.getTitle(), root + "article-urls[0]", first.getUrl(),
                note + "kind", "FACT", note + "text", "A documented finding.",
                note + "source", "Record", note + "url", "https://record.test/item", note + "primary", "true")))
                .bind("news-rater.editorial", Bindable.ofInstance(copy));
        assertThat(copy.forStory(story, List.of(first))).extracting(EditorialNoteDto::kind).containsExactly(Kind.FACT);
        assertThat(copy.forStory(story, List.of(first, first))).isEmpty();
        story.setTitle("Other");
        assertThat(copy.forStory(story, List.of(first))).isEmpty();
    }

    @Test
    void noUndatedCorrectionsOrUnattributedPhotos() {
        Story story = new Story("Event", Story.Origin.CLUSTERED);
        ReflectionTestUtils.setField(story, "id", 9L);
        Article a = new Article("https://one.test/a", "one.test");
        EditorialNotes copy = new EditorialNotes();
        List<EditorialNoteDto> notes = List.of(
                new EditorialNoteDto(Kind.CORRECTION, "Change", "Desk", a.getUrl(), null, false, null, null),
                new EditorialNoteDto(Kind.UPDATE, "Later", "Desk", a.getUrl(), null, false, null, null),
                new EditorialNoteDto(Kind.PHOTO, "Photo", "Desk", a.getUrl(), null, false, a.getUrl(), null),
                new EditorialNoteDto(Kind.FACT, "Text", "Desk", "javascript:invalid", null, false, null, null),
                new EditorialNoteDto(Kind.FACT, "Future", "Desk", a.getUrl(), Instant.now().plusSeconds(60),
                        false, null, null));
        copy.setStories(Map.of(9L, new EditorialNotes.Edition("Event", List.of(a.getUrl()), notes)));
        assertThat(copy.forStory(story, List.of(a))).isEmpty();
    }
}
