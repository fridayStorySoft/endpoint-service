package com.core.controller;

import com.common.dto.ApiResponse;
import com.core.dto.customer.CustomerAddressDto;
import com.core.dto.customer.CustomerPreferenceDto;
import com.core.service.customer.CustomerSettingsService;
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
 * เมนู "จัดการ" ของลูกค้า: saved places and posting defaults (CUSTOMER only). The paths are part of the
 * permission rows in db/permissions-customer-data.sql.
 */
@RestController
@RequestMapping("/endpoint-core-service/api")
@RequiredArgsConstructor
@Tag(name = "Customer settings", description = "Saved places and posting defaults of a customer")
public class CustomerSettingsController {

    private final CustomerSettingsService customerSettingsService;
    private final SecurityService securityService;

    @Operation(summary = "My saved places", description = "Last used first (the home address is in /profile/me)")
    @GetMapping("/customer-places")
    public ResponseEntity<ApiResponse<List<CustomerAddressDto>>> listPlaces(
            @Parameter(hidden = true) @RequestHeader("Authorization") String authHeader) {
        String username = securityService.extractUsernameFromToken(authHeader);
        return ResponseEntity.ok(ApiResponse.success(customerSettingsService.listPlaces(username)));
    }

    @Operation(summary = "Save a place", description = "Subdistrict required · label blank = ต.{subdistrict} · max 20")
    @PostMapping("/customer-places")
    public ResponseEntity<ApiResponse<CustomerAddressDto>> createPlace(
            @Parameter(hidden = true) @RequestHeader("Authorization") String authHeader,
            @Valid @RequestBody CustomerAddressDto request) {
        String username = securityService.extractUsernameFromToken(authHeader);
        CustomerAddressDto data = customerSettingsService.createPlace(username, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.created(data, "Saved"));
    }

    @Operation(summary = "Edit a saved place")
    @PutMapping("/customer-places/{placeId}")
    public ResponseEntity<ApiResponse<CustomerAddressDto>> updatePlace(
            @Parameter(hidden = true) @RequestHeader("Authorization") String authHeader,
            @PathVariable Long placeId,
            @Valid @RequestBody CustomerAddressDto request) {
        String username = securityService.extractUsernameFromToken(authHeader);
        return ResponseEntity.ok(ApiResponse.success(customerSettingsService.updatePlace(username, placeId, request)));
    }

    @Operation(summary = "Delete a saved place", description = "Soft delete — posts keep their own copy")
    @DeleteMapping("/customer-places/{placeId}")
    public ResponseEntity<ApiResponse<Void>> deletePlace(
            @Parameter(hidden = true) @RequestHeader("Authorization") String authHeader,
            @PathVariable Long placeId) {
        String username = securityService.extractUsernameFromToken(authHeader);
        customerSettingsService.deletePlace(username, placeId);
        return ResponseEntity.ok(ApiResponse.success(null));
    }

    @Operation(summary = "My posting defaults", description = "No row = HOME / ANY / ANY")
    @GetMapping("/customer-preferences")
    public ResponseEntity<ApiResponse<CustomerPreferenceDto>> getPreferences(
            @Parameter(hidden = true) @RequestHeader("Authorization") String authHeader) {
        String username = securityService.extractUsernameFromToken(authHeader);
        return ResponseEntity.ok(ApiResponse.success(customerSettingsService.getPreferences(username)));
    }

    @Operation(summary = "Set my posting defaults")
    @PutMapping("/customer-preferences")
    public ResponseEntity<ApiResponse<CustomerPreferenceDto>> updatePreferences(
            @Parameter(hidden = true) @RequestHeader("Authorization") String authHeader,
            @RequestBody CustomerPreferenceDto request) {
        String username = securityService.extractUsernameFromToken(authHeader);
        return ResponseEntity.ok(ApiResponse.success(customerSettingsService.updatePreferences(username, request)));
    }
}
