package com.core.service.customer;

import com.core.constant.ProfileFrame;
import com.authen.entity.User;
import com.authen.repository.UserRepository;
import com.common.exception.NotFoundException;
import com.core.constant.AccountRole;
import com.core.dto.customer.CustomerDeliveryDtos.Carrier;
import com.core.dto.customer.CustomerDeliveryDtos.CarrierContact;
import com.core.repository.CustomerFavoriteCarrierRepository;
import com.core.repository.CustomerPostRepository;
import com.core.repository.CustomerPostRepository.CarrierHistory;
import com.core.service.profile.ProfileService;
import com.core.service.profile.ProfileService.CarrierDetails;
import com.core.service.review.ReviewService;
import com.core.constant.ReviewOptions;
import com.core.dto.review.ReviewDtos.RatingSummary;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class CustomerFavoriteCarrierService {
    private static final List<String> NON_CARRIER_ROLES = List.of(AccountRole.CUSTOMER, AccountRole.DRIVER, AccountRole.ADMIN);

    private final CustomerAccess access;
    private final UserRepository users;
    private final CustomerFavoriteCarrierRepository favorites;
    private final CustomerPostRepository posts;
    private final ProfileService profiles;
    private final ReviewService reviews;

    @Transactional(readOnly = true)
    public List<Carrier> list(String username) {
        Integer customerId = access.requireCustomer(username).getUserId();
        List<Integer> ids = favorites.carrierIds(customerId);
        if (ids.isEmpty()) return List.of();
        Map<Integer, User> byId = users.findAllById(ids).stream()
                .filter(CustomerFavoriteCarrierService::isActiveCarrier)
                .collect(Collectors.toMap(User::getUserId, Function.identity()));
        return toCarriers(customerId, ids.stream().filter(byId::containsKey).map(byId::get).toList(), Set.copyOf(ids));
    }

    @Transactional(readOnly = true)
    public List<Carrier> search(String username, String query) {
        Integer customerId = access.requireCustomer(username).getUserId();
        String text = query.strip().toLowerCase(Locale.ROOT);
        if (text.length() < 2 || text.length() > 100) return List.of();
        String pattern = "%" + text.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        Set<Integer> saved = Set.copyOf(favorites.carrierIds(customerId));
        return toCarriers(customerId, users.searchActiveCarriers(pattern, NON_CARRIER_ROLES, PageRequest.of(0, 20)), saved);
    }

    @Transactional
    public Carrier add(String username, Integer carrierId) {
        Integer customerId = access.requireCustomer(username).getUserId();
        User carrier = findCarrier(carrierId);
        favorites.add(customerId, carrierId);
        return toCarriers(customerId, List.of(carrier), Set.of(carrierId)).getFirst();
    }

    @Transactional
    public void remove(String username, Integer carrierId) {
        favorites.remove(access.requireCustomer(username).getUserId(), carrierId);
    }

    User findCarrier(Integer carrierId) {
        return users.findById(carrierId).filter(CustomerFavoriteCarrierService::isActiveCarrier)
                .orElseThrow(() -> new NotFoundException("ไม่พบเจ้าของรถที่เปิดใช้งาน"));
    }

    static boolean isActiveCarrier(User user) {
        return user.getDeletedAt() == null && Boolean.TRUE.equals(user.getIsActive()) && user.getRole() != null
                && AccountRole.isOwner(user.getRole().getRoleName());
    }

    private List<Carrier> toCarriers(Integer customerId, List<User> carriers, Set<Integer> favorites) {
        if (carriers.isEmpty()) return List.of();
        List<Integer> ids = carriers.stream().map(User::getUserId).toList();
        Map<Integer, CarrierDetails> details = profiles.carrierDetailsOf(carriers);
        Map<Integer, RatingSummary> ratings = reviews.summaries(ids, ReviewOptions.ROLE_OWNER);
        Map<Integer, CarrierHistory> history = posts.summarizeCarrierHistory(customerId, ids).stream()
                .collect(Collectors.toMap(CarrierHistory::getCarrierId, Function.identity()));
        return carriers.stream().map(user -> {
            Integer id = user.getUserId();
            CarrierHistory jobs = history.get(id);
            CarrierDetails profile = details.get(id);
            CarrierContact contact = jobs == null ? null : new CarrierContact(user.getPhone(),
                    profile == null ? null : profile.addressText(), profile == null ? null : profile.vehiclePlate());
            return new Carrier(id, CustomerPostCommentService.displayName(user), user.getPictureUrl(),
                    ProfileFrame.of(user.getFinishedJobCount()), favorites.contains(id),
                    profile == null ? null : profile.baseArea(), jobs == null ? 0 : jobs.getAcceptedJobs(),
                    jobs == null ? 0 : jobs.getDeliveredJobs(), contact, ratings.getOrDefault(id, RatingSummary.NONE));
        }).toList();
    }
}
