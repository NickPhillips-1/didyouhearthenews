package com.newsrater.dto;

import java.util.List;

/**
 * Which administrative actions the server will accept for this story right now. blockedReasons lists
 * ManagementBlockedReason codes that explain disabled actions; READ_ONLY disables every story change.
 */
public record ManagementStoryActionsDto(
        boolean readOnly,
        boolean canAddArticle,
        boolean canRemoveArticle,
        boolean canMoveArticle,
        boolean canCombine,
        boolean canSeparate,
        boolean canEditHeadline,
        boolean canPublish,
        boolean canHide,
        List<String> blockedReasons
) {
}
