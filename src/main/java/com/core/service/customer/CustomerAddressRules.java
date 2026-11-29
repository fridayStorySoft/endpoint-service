package com.core.service.customer;

import com.core.dto.customer.CustomerAddressDto;
import com.core.dto.master.AddressInfoDto;
import com.core.service.AreaSelectionGuard;
import com.core.service.clients.MasterDataService;
import com.master.repository.SubdistrictRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Checks the address of a post / saved place: the subdistrict must exist and (when new or changed) be open
 * (admin.md US-ADM-06); district and province come from the subdistrict. Also fills the area names of responses.
 */
@Component
@RequiredArgsConstructor
public class CustomerAddressRules {

    static final String SUBDISTRICT_NOT_FOUND = "ไม่พบตำบลที่เลือก";
    static final String MAP_LINK_INVALID = "ลิงก์แผนที่ต้องขึ้นต้นด้วย http:// หรือ https://";

    private final MasterDataService masterDataService;
    private final SubdistrictRepository subdistrictRepository;

    /** The checked area of {@code input}; {@code requiredMessage} when no subdistrict is chosen. */
    public AddressInfoDto requireArea(CustomerAddressDto input, String currentCode, String requiredMessage) {
        String code = input == null ? null : blankToNull(input.getSubdistrictCode());
        if (code == null) {
            throw new IllegalArgumentException(requiredMessage);
        }
        AddressInfoDto area = masterDataService.findBySubdistrict(code)
                .orElseThrow(() -> new IllegalArgumentException(SUBDISTRICT_NOT_FOUND));
        subdistrictRepository.findByCode(code).ifPresent(chosen -> AreaSelectionGuard.requireSelectable(chosen, currentCode));
        return area;
    }

    /** Trimmed link, null when blank; must be a web link. */
    public static String mapLink(CustomerAddressDto input) {
        String link = input == null ? null : blankToNull(input.getMapLink());
        if (link != null && !link.matches("(?i)^https?://\\S+$")) {
            throw new IllegalArgumentException(MAP_LINK_INVALID);
        }
        return link;
    }

    /** Area names of many subdistricts in one query (unknown codes are left out). */
    public Map<String, AddressInfoDto> areasOf(Stream<String> codes) {
        Collection<String> distinct = codes.filter(Objects::nonNull).distinct().toList();
        return distinct.isEmpty() ? Map.of() : masterDataService.findBySubdistricts(distinct);
    }

    static void fillNames(CustomerAddressDto dto, Map<String, AddressInfoDto> areas) {
        AddressInfoDto area = dto.getSubdistrictCode() == null ? null : areas.get(dto.getSubdistrictCode());
        if (area != null) {
            dto.setSubdistrictName(area.getSubdistrictName());
            dto.setDistrictName(area.getDistrictName());
            dto.setProvinceName(area.getProvinceName());
        }
    }

    static String blankToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }
}
