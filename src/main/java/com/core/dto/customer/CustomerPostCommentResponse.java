package com.core.dto.customer;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "A comment on a customer post")
public class CustomerPostCommentResponse {

    private Long commentId;

    @Schema(description = "null = top-level comment · set = reply to that top-level comment")
    private Long parentCommentId;

    @Schema(description = "Deleted comment kept only because it has replies — body / author are empty")
    private boolean deleted;

    private String body;

    @Schema(description = "First + last name of the author", example = "มาลัย ใจดี")
    private String authorName;

    @Schema(description = "CUSTOMER (the post's customer) / OWNER (เจ้าของรถ) / DRIVER / ADMIN", example = "OWNER")
    private String authorType;

    @Schema(description = "Written by the caller — can delete it")
    private boolean mine;

    private LocalDateTime createdAt;
}
