package com.core.dto.customer;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "A new comment on a customer post")
public class CustomerPostCommentRequest {

    @Schema(description = "Trimmed, 1–500 characters", example = "ทางเข้าบ้านอยู่ข้างร้านกาแฟ")
    @Size(max = 600)
    private String body;

    @Schema(description = "Optional — the comment being replied to (a reply to a reply is stored under its top-level comment)")
    private Long parentCommentId;
}
