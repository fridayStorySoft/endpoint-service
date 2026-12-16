package com.core.controller;

import com.common.dto.ApiResponse;
import com.core.dto.customer.CustomerPostCommentActivity;
import com.core.dto.customer.CustomerPostCommentRequest;
import com.core.dto.customer.CustomerPostCommentResponse;
import com.core.dto.customer.CustomerPostRequest;
import com.core.dto.customer.CustomerPostResponse;
import com.core.service.customer.CustomerPostCommentService;
import com.core.service.customer.CustomerPostService;
import com.core.service.security.SecurityService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Job posts of a customer (role CUSTOMER — docs/task/enhanment/new-menu-customers/design.md §6.3). The paths and
 * path variable names are part of the permission rows in db/permissions-customer-data.sql.
 */
@RestController
@RequestMapping("/endpoint-core-service/api/customer-posts")
@RequiredArgsConstructor
@Tag(name = "Customer posts", description = "A customer posts what to send, from where to where, on which day")
public class CustomerPostController {

    private final CustomerPostService customerPostService;
    private final CustomerPostCommentService commentService;
    private final SecurityService securityService;

    @Operation(summary = "My posts", description = "CUSTOMER: every own post, newest first")
    @GetMapping(value = "/mine", params = "!activity")
    public ResponseEntity<ApiResponse<List<CustomerPostResponse>>> listMine(
            @Parameter(hidden = true) @RequestHeader("Authorization") String authHeader) {
        String username = securityService.extractUsernameFromToken(authHeader);
        return ResponseEntity.ok(ApiResponse.success(customerPostService.listMine(username)));
    }

    @Operation(summary = "Latest comment activity on my posts", description = "CUSTOMER: excludes own and deleted comments")
    @GetMapping(value = "/mine", params = "activity")
    public ResponseEntity<ApiResponse<List<CustomerPostCommentActivity>>> listActivity(
            @Parameter(hidden = true) @RequestHeader("Authorization") String authHeader) {
        String username = securityService.extractUsernameFromToken(authHeader);
        return ResponseEntity.ok(ApiResponse.success(commentService.listActivity(username)));
    }

    @Operation(summary = "One of my posts", description = "CUSTOMER: someone else's post = 404")
    @GetMapping("/{postId}")
    public ResponseEntity<ApiResponse<CustomerPostResponse>> getMine(
            @Parameter(hidden = true) @RequestHeader("Authorization") String authHeader,
            @PathVariable Long postId) {
        String username = securityService.extractUsernameFromToken(authHeader);
        return ResponseEntity.ok(ApiResponse.success(customerPostService.getMine(username, postId)));
    }

    @Operation(summary = "Post a job", description = "CUSTOMER: becomes OPEN · at most 10 OPEN posts")
    @PostMapping
    public ResponseEntity<ApiResponse<CustomerPostResponse>> create(
            @Parameter(hidden = true) @RequestHeader("Authorization") String authHeader,
            @Valid @RequestBody CustomerPostRequest request) {
        String username = securityService.extractUsernameFromToken(authHeader);
        CustomerPostResponse data = customerPostService.create(username, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.created(data, "Posted"));
    }

    @Operation(summary = "Edit my post", description = "CUSTOMER: OPEN posts only")
    @PutMapping("/{postId}")
    public ResponseEntity<ApiResponse<CustomerPostResponse>> update(
            @Parameter(hidden = true) @RequestHeader("Authorization") String authHeader,
            @PathVariable Long postId,
            @Valid @RequestBody CustomerPostRequest request) {
        String username = securityService.extractUsernameFromToken(authHeader);
        return ResponseEntity.ok(ApiResponse.success(customerPostService.update(username, postId, request)));
    }

    @Operation(summary = "Cancel my post", description = "CUSTOMER: OPEN → CANCELLED")
    @PatchMapping("/{postId}/cancel")
    public ResponseEntity<ApiResponse<CustomerPostResponse>> cancel(
            @Parameter(hidden = true) @RequestHeader("Authorization") String authHeader,
            @PathVariable Long postId) {
        String username = securityService.extractUsernameFromToken(authHeader);
        return ResponseEntity.ok(ApiResponse.success(customerPostService.cancel(username, postId)));
    }

    @Operation(summary = "Comments of my post", description = "CUSTOMER: oldest first · someone else's post = 404")
    @GetMapping("/{postId}/comments")
    public ResponseEntity<ApiResponse<List<CustomerPostCommentResponse>>> listComments(
            @Parameter(hidden = true) @RequestHeader("Authorization") String authHeader,
            @PathVariable Long postId) {
        String username = securityService.extractUsernameFromToken(authHeader);
        return ResponseEntity.ok(ApiResponse.success(commentService.list(username, postId)));
    }

    @Operation(summary = "Comment on my post", description = "CUSTOMER: 1–500 characters")
    @PostMapping("/{postId}/comments")
    public ResponseEntity<ApiResponse<CustomerPostCommentResponse>> addComment(
            @Parameter(hidden = true) @RequestHeader("Authorization") String authHeader,
            @PathVariable Long postId,
            @Valid @RequestBody CustomerPostCommentRequest request) {
        String username = securityService.extractUsernameFromToken(authHeader);
        CustomerPostCommentResponse data = commentService.add(username, postId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.created(data, "Commented"));
    }

    @Operation(summary = "Delete my comment", description = "CUSTOMER: own comments only")
    @DeleteMapping("/{postId}/comments/{commentId}")
    public ResponseEntity<ApiResponse<Void>> deleteComment(
            @Parameter(hidden = true) @RequestHeader("Authorization") String authHeader,
            @PathVariable Long postId,
            @PathVariable Long commentId) {
        String username = securityService.extractUsernameFromToken(authHeader);
        commentService.delete(username, postId, commentId);
        return ResponseEntity.ok(ApiResponse.success(null));
    }
}
