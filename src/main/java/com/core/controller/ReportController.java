package com.core.controller;

import com.common.dto.ApiResponse;
import com.core.dto.report.ReportDtos.ReportCommand;
import com.core.dto.report.ReportDtos.ReportResponse;
import com.core.service.report.ReportService;
import com.core.service.security.SecurityService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Report a problem for an admin to check — customers, owners (and later drivers); not ADMIN (flow-gap fix 2026-12-12). */
@RestController
@RequestMapping("/endpoint-core-service/api")
@Tag(name = "Reports")
@RequiredArgsConstructor
public class ReportController {
    private final ReportService reports;
    private final SecurityService security;

    @PostMapping("/reports")
    @Operation(summary = "Report a delivery problem, a post, a comment or a review")
    public ResponseEntity<ApiResponse<ReportResponse>> report(@RequestHeader("Authorization") String auth,
                                                              @RequestBody ReportCommand command) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.created(reports.report(security.extractUsernameFromToken(auth), command), "Reported"));
    }
}
