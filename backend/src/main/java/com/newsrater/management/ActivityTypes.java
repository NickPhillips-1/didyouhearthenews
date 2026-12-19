package com.newsrater.management;

/** Activity type and category codes for a {@code cluster.fact_audit} action. The UI writes the sentence. */
final class ActivityTypes {

    private ActivityTypes() {
    }

    /** Null for an action that is not shown as activity. */
    static String type(String action, String actor) {
        boolean automatic = "cluster".equals(actor);
        if (action == null) {
            return null;
        }
        return switch (action) {
            case "CREATE" -> "STORY_STARTED";
            case "ASSIGN" -> "ARTICLE_JOINED";
            case "DEDUPE" -> "DUPLICATE_JOINED";
            case "REVIEW" -> automatic ? "ARTICLE_HELD" : null;
            case "APPROVE" -> "ARTICLE_APPROVED";
            case "REJECT" -> "ARTICLE_REJECTED";
            case "MERGE" -> "STORIES_COMBINED";
            case "SPLIT" -> "STORY_SEPARATED";
            case "REASSIGN" -> "ARTICLE_MOVED";
            case "PURGE" -> "HEADLINE_WITHDRAWN";
            case "UNPUBLISH" -> "STORY_UNPUBLISHED";
            case "BRIEFING" -> "STORY_UPDATED";
            default -> null;
        };
    }

    static String category(String type, boolean automatic) {
        if (type == null) {
            return null;
        }
        return switch (type) {
            case "ARTICLES_COLLECTED" -> "COLLECTION";
            case "COLLECTION_FAILED", "SOURCE_STOPPED" -> "ERRORS";
            case "STORY_STARTED", "ARTICLE_JOINED", "DUPLICATE_JOINED", "ARTICLE_HELD" -> "GROUPING";
            case "ARTICLE_APPROVED", "ARTICLE_REJECTED", "STORIES_COMBINED", "STORY_SEPARATED", "ARTICLE_MOVED",
                    "HEADLINE_EDITED", "STORY_HIDDEN", "STORY_SHOWN" -> automatic ? "GROUPING" : "CORRECTIONS";
            case "HEADLINE_WITHDRAWN", "STORY_UPDATED", "STORY_UNPUBLISHED" -> "PUBLISHING";
            case "COVERAGE_UPDATED" -> "COVERAGE";
            case "LEAN_CHANGED", "SOURCE_APPROVAL_CHANGED", "SOURCE_REGISTERED", "SOURCE_EDITED" -> "SOURCES";
            case "ALGORITHM_CHANGED", "PERFORMANCE_ALERT", "PERFORMANCE_ALERT_CLEARED" -> "ALGORITHM";
            case "EVALUATION_RECORDED" -> "CORRECTIONS";
            case "JOB_FAILED" -> "ERRORS";
            case "CONFIG_CHANGED" -> "CONFIG";
            default -> null;
        };
    }
}
