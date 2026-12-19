package com.newsrater.management;

import static org.assertj.core.api.Assertions.assertThat;

import com.newsrater.dto.ManagementReviewItemDto;
import com.newsrater.dto.ManagementReviewSideDto;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Priority follows the documented impact rules and does not rank a similarity score. */
class ReviewPriorityTest {

    @Test
    void publishedMistakesComeBeforeHeldArticlesAndRatings() {
        ManagementReviewItemDto mistake = item("borderline-1", "MAY_BE_WRONG", "s4", ReviewPriority.HIGH);
        ManagementReviewItemDto held = item("held-2", "MAY_BELONG_TOGETHER", "e9", ReviewPriority.LOW);
        ManagementReviewItemDto rating = item("rating-wesa", "NEEDS_RATING", null, ReviewPriority.LOW);
        assertThat(ReviewPriority.of("MAY_BE_WRONG", null, "s4")).isEqualTo(ReviewPriority.HIGH);
        assertThat(ReviewPriority.of("MAY_BE_WRONG", null, "e4")).isEqualTo(ReviewPriority.MEDIUM);
        assertThat(ReviewPriority.of("POSSIBLE_DUPLICATES", "s1", "e2")).isEqualTo(ReviewPriority.HIGH);
        assertThat(ReviewPriority.of("POSSIBLE_DUPLICATES", "e1", "e2")).isEqualTo(ReviewPriority.MEDIUM);
        assertThat(ReviewPriority.of("MAY_BELONG_TOGETHER", null, "s3")).isEqualTo(ReviewPriority.MEDIUM);
        assertThat(ReviewPriority.of("MAY_BELONG_TOGETHER", null, "e3")).isEqualTo(ReviewPriority.LOW);
        assertThat(ReviewPriority.of("WAITING_FOR_APPROVAL", null, null)).isEqualTo(ReviewPriority.MEDIUM);
        assertThat(ReviewPriority.of("NEEDS_RATING", null, null)).isEqualTo(ReviewPriority.LOW);
        assertThat(ReviewPriority.published("s12")).isTrue();
        assertThat(ReviewPriority.published("e12")).isFalse();
        assertThat(ReviewPriority.published("story")).isFalse();
        assertThat(ManagementReviewService.sortKey(mistake)).isLessThan(ManagementReviewService.sortKey(held));
        assertThat(ManagementReviewService.sortKey(held)).isLessThan(ManagementReviewService.sortKey(rating).replace("rating-wesa", "held-9"));
    }

    @Test
    void theSameIssueIsListedOnce() {
        ManagementReviewItemDto first = item("held-1", "MAY_BELONG_TOGETHER", "s1", ReviewPriority.MEDIUM);
        ManagementReviewItemDto again = item("held-1", "MAY_BELONG_TOGETHER", "s1", ReviewPriority.HIGH);
        assertThat(ManagementReviewService.dedupe(List.of(first, again))).containsExactly(first);
    }

    @Test
    void historyCategoriesFollowTheStoredItemId() {
        assertThat(ManagementReviewService.categoryOf("borderline-4", "REMOVE_ARTICLE")).isEqualTo("MAY_BE_WRONG");
        assertThat(ManagementReviewService.categoryOf(null, "COMBINE_STORIES")).isEqualTo("POSSIBLE_DUPLICATES");
        assertThat(ManagementReviewService.categoryOf(null, "HIDE_STORY")).isNull();
    }

    private static ManagementReviewItemDto item(String id, String category, String storyRef, String priority) {
        ManagementReviewSideDto right = storyRef == null
                ? null
                : new ManagementReviewSideDto("STORY", null, storyRef, "Headline", null, null, null, null, 1);
        return new ManagementReviewItemDto(
                id, category, "BORDERLINE_MATCH", "2026-12-18T12:00:00Z",
                new ManagementReviewSideDto("ARTICLE", 1L, null, "Article", "Reuters", null, null, null, null),
                right, List.of(), null, null, 1L, null, null, List.of("BELONG_TOGETHER"), priority);
    }
}
