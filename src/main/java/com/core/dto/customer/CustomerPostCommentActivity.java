package com.core.dto.customer;

public record CustomerPostCommentActivity(Long postId, String postStatus, Long latestExternalCommentId) {
}
