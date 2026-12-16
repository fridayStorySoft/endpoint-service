package com.core.controller;

import com.common.dto.ApiResponse;
import com.core.dto.customer.CustomerDeliveryDtos.*;
import com.core.service.customer.CustomerDeliveryRequestService;
import com.core.service.customer.CustomerFavoriteCarrierService;
import com.core.service.security.SecurityService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/endpoint-core-service/api")
@Tag(name = "Direct customer deliveries")
@RequiredArgsConstructor
public class CustomerDirectDeliveryController {
    private final CustomerFavoriteCarrierService favorites;
    private final CustomerDeliveryRequestService requests;
    private final SecurityService security;

    @GetMapping("/customer-favorite-carriers")
    public ApiResponse<List<Carrier>> favorites(@RequestHeader("Authorization") String auth) {
        return ApiResponse.success(favorites.list(username(auth)));
    }

    @GetMapping("/customer-favorite-carriers/search")
    public ApiResponse<List<Carrier>> search(@RequestHeader("Authorization") String auth, @RequestParam String q) {
        return ApiResponse.success(favorites.search(username(auth), q));
    }

    @PutMapping("/customer-favorite-carriers/{carrierId}")
    public ApiResponse<Carrier> add(@RequestHeader("Authorization") String auth, @PathVariable Integer carrierId) {
        return ApiResponse.success(favorites.add(username(auth), carrierId));
    }

    @DeleteMapping("/customer-favorite-carriers/{carrierId}")
    public ApiResponse<Void> remove(@RequestHeader("Authorization") String auth, @PathVariable Integer carrierId) {
        favorites.remove(username(auth), carrierId);
        return ApiResponse.success(null);
    }

    @GetMapping("/customer-delivery-requests")
    public ApiResponse<List<DeliveryRequest>> sent(@RequestHeader("Authorization") String auth) {
        return ApiResponse.success(requests.listSent(username(auth)));
    }

    @PostMapping("/customer-delivery-requests")
    public ApiResponse<DeliveryRequest> send(@RequestHeader("Authorization") String auth, @Valid @RequestBody SendExisting request) {
        return ApiResponse.success(requests.sendExisting(username(auth), request));
    }

    @PostMapping("/customer-delivery-requests/new-post")
    public ApiResponse<DeliveryRequest> sendNew(@RequestHeader("Authorization") String auth, @Valid @RequestBody SendNew request) {
        return ApiResponse.success(requests.sendNew(username(auth), request));
    }

    @PatchMapping("/customer-delivery-requests/{requestId}/withdraw")
    public ApiResponse<DeliveryRequest> withdraw(@RequestHeader("Authorization") String auth, @PathVariable Long requestId) {
        return ApiResponse.success(requests.withdraw(username(auth), requestId));
    }

    @GetMapping("/carrier-delivery-requests")
    public ApiResponse<List<DeliveryRequest>> incoming(@RequestHeader("Authorization") String auth) {
        return ApiResponse.success(requests.listIncoming(username(auth)));
    }

    @PostMapping("/carrier-delivery-requests/{requestId}/accept")
    public ApiResponse<DeliveryRequest> accept(@RequestHeader("Authorization") String auth, @PathVariable Long requestId) {
        return ApiResponse.success(requests.respond(username(auth), requestId, true));
    }

    @PostMapping("/carrier-delivery-requests/{requestId}/decline")
    public ApiResponse<DeliveryRequest> decline(@RequestHeader("Authorization") String auth, @PathVariable Long requestId) {
        return ApiResponse.success(requests.respond(username(auth), requestId, false));
    }

    private String username(String auth) {
        return security.extractUsernameFromToken(auth);
    }
}
