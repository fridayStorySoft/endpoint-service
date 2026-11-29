package com.core.service.customer;

import com.authen.entity.User;
import com.common.exception.NotFoundException;
import com.core.constant.CustomerPostOptions;
import com.core.dto.customer.CustomerAddressDto;
import com.core.dto.customer.CustomerPreferenceDto;
import com.core.dto.master.AddressInfoDto;
import com.core.entity.CustomerPlace;
import com.core.entity.CustomerPreference;
import com.core.repository.CustomerPlaceRepository;
import com.core.repository.CustomerPreferenceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * เมนู "จัดการ" ของลูกค้า (new-menu-customers design §7): ที่อยู่ของฉัน (ไม่เกิน 20, ลบแบบซ่อน) และค่าเริ่มต้นตอนโพส.
 * The home address is the profile's (ProfileService) — not stored here. CUSTOMER only, own rows only.
 */
@Service
@RequiredArgsConstructor
public class CustomerSettingsService {

    static final String PLACE_NOT_FOUND = "ไม่พบที่อยู่นี้";
    static final String SUBDISTRICT_REQUIRED = "เลือกตำบลก่อน";
    static final String TOO_MANY_PLACES = "บันทึกที่อยู่ได้ไม่เกิน " + CustomerPostOptions.MAX_PLACES
            + " แห่ง — ลบที่อยู่ที่ไม่ใช้แล้วก่อน";
    static final String PICKUP_INVALID = "ค่าเริ่มต้นที่รับของไม่ถูกต้อง";
    static final String TIME_INVALID = "ช่วงเวลาไม่ถูกต้อง";
    static final String VEHICLE_INVALID = "ชนิดรถไม่ถูกต้อง";

    private final CustomerAccess customerAccess;
    private final CustomerAddressRules addressRules;
    private final CustomerPlaceRepository customerPlaceRepository;
    private final CustomerPreferenceRepository customerPreferenceRepository;
    private final Clock clock;

    // ---- saved places ----

    @Transactional(readOnly = true)
    public List<CustomerAddressDto> listPlaces(String username) {
        User me = customerAccess.requireCustomer(username);
        return toResponses(customerPlaceRepository.findMine(me.getUserId()));
    }

    @Transactional
    public CustomerAddressDto createPlace(String username, CustomerAddressDto request) {
        User me = customerAccess.requireCustomer(username);
        if (customerPlaceRepository.countByUserIdAndDeletedAtIsNull(me.getUserId()) >= CustomerPostOptions.MAX_PLACES) {
            throw new IllegalArgumentException(TOO_MANY_PLACES);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        CustomerPlace place = CustomerPlace.builder().userId(me.getUserId()).createdAt(now).build();
        apply(place, request);
        return toResponses(List.of(customerPlaceRepository.save(place))).get(0);
    }

    @Transactional
    public CustomerAddressDto updatePlace(String username, Long placeId, CustomerAddressDto request) {
        User me = customerAccess.requireCustomer(username);
        CustomerPlace place = customerPlaceRepository.findMine(placeId, me.getUserId())
                .orElseThrow(() -> new NotFoundException(PLACE_NOT_FOUND));
        apply(place, request);
        place.setUpdatedAt(LocalDateTime.now(clock));
        return toResponses(List.of(customerPlaceRepository.save(place))).get(0);
    }

    /** Soft delete — posts keep their own copy. A default pickup pointing here falls back to the home address. */
    @Transactional
    public void deletePlace(String username, Long placeId) {
        User me = customerAccess.requireCustomer(username);
        CustomerPlace place = customerPlaceRepository.findMine(placeId, me.getUserId())
                .orElseThrow(() -> new NotFoundException(PLACE_NOT_FOUND));
        LocalDateTime now = LocalDateTime.now(clock);
        place.setDeletedAt(now);
        customerPlaceRepository.save(place);
        customerPreferenceRepository.findById(me.getUserId())
                .filter(pref -> placeId.equals(pref.getDefaultPickupPlaceId()))
                .ifPresent(pref -> {
                    pref.setDefaultPickup(CustomerPostOptions.PICKUP_ASK);
                    pref.setDefaultPickupPlaceId(null);
                    pref.setUpdatedAt(now);
                    pref.setUpdatedBy(me.getUsername());
                    customerPreferenceRepository.save(pref);
                });
    }

    // ---- posting defaults ----

    @Transactional(readOnly = true)
    public CustomerPreferenceDto getPreferences(String username) {
        User me = customerAccess.requireCustomer(username);
        return toDto(customerPreferenceRepository.findById(me.getUserId()).orElse(null));
    }

    @Transactional
    public CustomerPreferenceDto updatePreferences(String username, CustomerPreferenceDto request) {
        User me = customerAccess.requireCustomer(username);
        String pickup = option(request.getDefaultPickup(), CustomerPostOptions.PICKUP_ASK,
                CustomerPostOptions.DEFAULT_PICKUPS, PICKUP_INVALID);
        Long placeId = null;
        if (CustomerPostOptions.PICKUP_PLACE.equals(pickup)) {
            if (request.getDefaultPickupPlaceId() == null) {
                throw new IllegalArgumentException(PICKUP_INVALID);
            }
            placeId = customerPlaceRepository.findMine(request.getDefaultPickupPlaceId(), me.getUserId())
                    .orElseThrow(() -> new NotFoundException(PLACE_NOT_FOUND))
                    .getPlaceId();
        }
        CustomerPreference pref = customerPreferenceRepository.findById(me.getUserId())
                .orElseGet(() -> CustomerPreference.builder().userId(me.getUserId()).build());
        pref.setDefaultPickup(pickup);
        pref.setDefaultPickupPlaceId(placeId);
        pref.setDefaultTimeWindow(option(request.getDefaultTimeWindow(), CustomerPostOptions.TIME_ANY,
                CustomerPostOptions.TIME_WINDOWS, TIME_INVALID));
        pref.setDefaultVehicleSize(option(request.getDefaultVehicleSize(), CustomerPostOptions.VEHICLE_ANY,
                CustomerPostOptions.VEHICLE_SIZES, VEHICLE_INVALID));
        pref.setUpdatedAt(LocalDateTime.now(clock));
        pref.setUpdatedBy(me.getUsername());
        return toDto(customerPreferenceRepository.save(pref));
    }

    // ---- helpers ----

    /** Label blank = "ต.{ชื่อตำบล}". */
    private void apply(CustomerPlace place, CustomerAddressDto request) {
        AddressInfoDto area = addressRules.requireArea(request, place.getSubdistrictCode(), SUBDISTRICT_REQUIRED);
        String label = CustomerAddressRules.blankToNull(request.getLabel());
        place.setLabel(label != null ? label : "ต." + area.getSubdistrictName());
        place.setAddressLine(CustomerAddressRules.blankToNull(request.getAddressLine()));
        place.setSubdistrictCode(area.getSubdistrictCode());
        place.setDistrictCode(area.getDistrictCode());
        place.setProvinceCode(area.getProvinceCode());
        place.setMapLink(CustomerAddressRules.mapLink(request));
    }

    private List<CustomerAddressDto> toResponses(List<CustomerPlace> places) {
        Map<String, AddressInfoDto> areas = addressRules.areasOf(places.stream().map(CustomerPlace::getSubdistrictCode));
        return places.stream().map(p -> {
            CustomerAddressDto dto = CustomerAddressDto.builder()
                    .placeId(p.getPlaceId())
                    .label(p.getLabel())
                    .addressLine(p.getAddressLine())
                    .subdistrictCode(p.getSubdistrictCode())
                    .districtCode(p.getDistrictCode())
                    .provinceCode(p.getProvinceCode())
                    .mapLink(p.getMapLink())
                    .lastUsedAt(p.getLastUsedAt())
                    .build();
            CustomerAddressRules.fillNames(dto, areas);
            return dto;
        }).toList();
    }

    private static CustomerPreferenceDto toDto(CustomerPreference pref) {
        if (pref == null) {
            return CustomerPreferenceDto.builder()
                    .defaultPickup(CustomerPostOptions.PICKUP_ASK)
                    .defaultTimeWindow(CustomerPostOptions.TIME_ANY)
                    .defaultVehicleSize(CustomerPostOptions.VEHICLE_ANY)
                    .build();
        }
        return CustomerPreferenceDto.builder()
                .defaultPickup(pref.getDefaultPickup())
                .defaultPickupPlaceId(pref.getDefaultPickupPlaceId())
                .defaultTimeWindow(pref.getDefaultTimeWindow())
                .defaultVehicleSize(pref.getDefaultVehicleSize())
                .build();
    }

    private static String option(String raw, String fallback, java.util.Set<String> allowed, String message) {
        String value = raw == null || raw.isBlank() ? fallback : raw.trim().toUpperCase(Locale.ROOT);
        if (!allowed.contains(value)) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }
}
