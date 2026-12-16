package com.core.service.customer;

import com.authen.entity.User;
import com.authen.repository.UserRepository;
import com.common.exception.NotFoundException;
import com.core.constant.CustomerPostOptions;
import com.core.constant.CustomerPostStatus;
import com.core.constant.ProfileFrame;
import com.core.constant.ReviewOptions;
import com.core.dto.customer.CustomerPostCommentRequest;
import com.core.dto.customer.CustomerPostCommentResponse;
import com.core.dto.review.ReviewDtos.RatingSummary;
import com.core.dto.review.ReviewDtos.ReviewPage;
import com.core.service.review.ReviewService;
import com.core.constant.NotificationType;
import com.core.dto.customer.CustomerDeliveryDtos.DeliveryRequest;
import com.core.dto.customer.CustomerDeliveryDtos.FeedPage;
import com.core.dto.customer.CustomerDeliveryDtos.FeedPost;
import com.core.dto.customer.CustomerDeliveryDtos.OfferCommand;
import com.core.dto.customer.CustomerDeliveryDtos.OfferUpdate;
import com.core.dto.master.AddressInfoDto;
import com.core.entity.CustomerDeliveryRequest;
import com.core.entity.CustomerDeliveryRequest.Initiator;
import com.core.entity.CustomerDeliveryRequest.Status;
import com.core.entity.CustomerPost;
import com.core.entity.Notification;
import com.core.entity.UserProfile;
import com.core.repository.CustomerDeliveryRequestRepository;
import com.core.repository.CustomerPostRepository;
import com.core.repository.UserProfileRepository;
import com.core.service.notification.NotificationPublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Owners find customer posts in the feed and offer to deliver them; the customer chooses one offer
 * (customer-owner-sync/design.md §4–§5, decisions D5–D8). Choosing goes through {@link CustomerPostMatchService}.
 * Offers are rows of customer_delivery_requests with initiated_by = CARRIER.
 */
@Service
@RequiredArgsConstructor
public class PostOfferService {

    static final int PAGE_SIZE = 20;
    static final int MAX_PENDING_OFFERS = 10;
    static final int MAX_PRICE = 1_000_000;
    static final int MESSAGE_MAX = 300;
    static final String POST_CLOSED = "โพสนี้ปิดรับข้อเสนอแล้ว";
    static final String TOO_MANY_OFFERS = "โพสนี้มีผู้เสนอครบ " + MAX_PENDING_OFFERS + " รายแล้ว";
    static final String PRICE_INVALID = "ราคาต้องเป็นจำนวนเต็มบาท 1 – 1,000,000";
    static final String MESSAGE_TOO_LONG = "ข้อความยาวเกิน " + MESSAGE_MAX + " ตัวอักษร";
    static final String OFFER_NOT_FOUND = "ไม่พบข้อเสนอนี้";
    static final String OFFER_CLOSED = "ข้อเสนอนี้ปิดแล้ว";

    private final CustomerAccess access;
    private final CustomerDeliveryRequestService requestService;
    private final CustomerPostMatchService matchService;
    private final CustomerDeliveryRequestRepository requests;
    private final CustomerPostRepository posts;
    private final CustomerAddressRules addressRules;
    private final UserProfileRepository profiles;
    private final UserRepository users;
    private final NotificationPublisher notifications;
    private final CustomerPostCommentService comments;
    private final ReviewService reviews;
    private final Clock clock;

    // ---- owner: feed ----

    /**
     * Open posts for this owner (design §4). province null + useDefault = the owner's shop province; blank = every
     * province. Dates default to today … today + 30.
     */
    @Transactional(readOnly = true)
    public FeedPage feed(String username, String province, boolean useDefault, String district, LocalDate from,
                         LocalDate to, String vehicle, int page) {
        User carrier = requestService.requireCarrier(username);
        String defaultProvince = profiles.findById(carrier.getUserId()).map(UserProfile::getProvinceCode).orElse(null);
        String provinceCode = useDefault ? defaultProvince : blankToNull(province);
        LocalDate today = LocalDate.now(clock);
        LocalDate fromDate = from == null || from.isBefore(today) ? today : from;
        LocalDate toDate = to == null ? today.plusDays(CustomerPostOptions.MAX_DAYS_AHEAD) : to;
        String vehicleSize = blankToNull(vehicle) == null ? null : vehicle.trim().toUpperCase(Locale.ROOT);
        int pageNo = Math.max(page, 0);
        List<CustomerPost> found = posts.findFeed(fromDate, toDate, vehicleSize, provinceCode, blankToNull(district),
                PageRequest.of(pageNo, PAGE_SIZE + 1));
        boolean hasMore = found.size() > PAGE_SIZE;
        List<CustomerPost> shown = hasMore ? found.subList(0, PAGE_SIZE) : found;
        return new FeedPage(toFeedPosts(shown, carrier), hasMore, defaultProvince);
    }

    @Transactional(readOnly = true)
    public FeedPost feedPost(String username, Long postId) {
        User carrier = requestService.requireCarrier(username);
        CustomerPost post = posts.findById(postId).filter(p -> p.getDeletedAt() == null && inFeed(p))
                .orElseThrow(() -> new NotFoundException(POST_CLOSED));
        return toFeedPosts(List.of(post), carrier).getFirst();
    }

    // ---- owner: comments on a post (feed, or a post the owner already got) — phone numbers / links hidden ----

    @Transactional(readOnly = true)
    public List<CustomerPostCommentResponse> comments(String username, Long postId) {
        User carrier = requestService.requireCarrier(username);
        requireVisiblePost(carrier, postId);
        return comments.listAs(carrier, postId, true);
    }

    @Transactional
    public CustomerPostCommentResponse addComment(String username, Long postId, CustomerPostCommentRequest request) {
        User carrier = requestService.requireCarrier(username);
        requireVisiblePost(carrier, postId);
        return comments.addAs(carrier, postId, request, true);
    }

    @Transactional
    public void deleteComment(String username, Long postId, Long commentId) {
        User carrier = requestService.requireCarrier(username);
        requireVisiblePost(carrier, postId);
        comments.deleteAs(carrier, postId, commentId);
    }

    /** Reviews owners gave the customer of a post the owner can see (profile sheet in the feed). */
    @Transactional(readOnly = true)
    public ReviewPage customerReviews(String username, Long postId, int page) {
        User carrier = requestService.requireCarrier(username);
        CustomerPost post = requireVisiblePost(carrier, postId);
        return reviews.page(post.getCustomerUserId(), ReviewOptions.ROLE_CUSTOMER, Math.max(page, 0));
    }

    /** In the feed now, or already given to this owner — otherwise 404 like a closed post. */
    public CustomerPost requireVisiblePost(User carrier, Long postId) {
        return posts.findById(postId)
                .filter(p -> p.getDeletedAt() == null
                        && (inFeed(p) || carrier.getUserId().equals(p.getAcceptedByUserId())))
                .orElseThrow(() -> new NotFoundException(POST_CLOSED));
    }

    // ---- owner: offers ----

    @Transactional(readOnly = true)
    public List<DeliveryRequest> myOffers(String username) {
        User carrier = requestService.requireCarrier(username);
        return requestService.responses(requests.findByCarrierUserIdAndPost_DeletedAtIsNullAndInitiatedByOrderByRequestIdDesc(
                carrier.getUserId(), Initiator.CARRIER), false);
    }

    /** Offer to deliver a post in the feed; sending again returns / updates the waiting offer. */
    @Transactional
    public DeliveryRequest offer(String username, OfferCommand command) {
        User carrier = requestService.requireCarrier(username);
        Integer price = checkPrice(command.offerPrice());
        String message = checkMessage(command.message());
        CustomerPost post = posts.findByIdForUpdate(command.postId()).orElseThrow(() -> new NotFoundException(POST_CLOSED));
        if (!inFeed(post)) {
            throw new IllegalArgumentException(POST_CLOSED);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        var existing = requests.findByPost_PostIdAndCarrierUserIdAndStatusAndInitiatedBy(post.getPostId(), carrier.getUserId(),
                Status.PENDING, Initiator.CARRIER);
        if (existing.isPresent()) {
            CustomerDeliveryRequest offer = existing.get();
            offer.setOfferPrice(price);
            offer.setMessage(message);
            offer.setUpdatedAt(now);
            return requestService.response(offer, false);
        }
        if (requests.countByPost_PostIdAndStatusAndInitiatedBy(post.getPostId(), Status.PENDING, Initiator.CARRIER)
                >= MAX_PENDING_OFFERS) {
            throw new IllegalArgumentException(TOO_MANY_OFFERS);
        }
        CustomerDeliveryRequest offer = requests.save(CustomerDeliveryRequest.builder()
                .post(post).carrierUserId(carrier.getUserId()).status(Status.PENDING).initiatedBy(Initiator.CARRIER)
                .offerPrice(price).message(message).createdAt(now).updatedAt(now).build());
        long waiting = requests.countByPost_PostIdAndStatusAndInitiatedBy(post.getPostId(), Status.PENDING, Initiator.CARRIER);
        users.findById(post.getCustomerUserId()).ifPresent(customer -> notifications.publish(Notification.builder()
                .recipientUsername(customer.getUsername())
                .notificationType(NotificationType.POST_OFFER_RECEIVED)
                .title("มีเจ้าของรถเสนอรับงาน")
                .message("โพส “" + post.getItemText() + "” มีผู้เสนอ " + waiting + " ราย — เลือกได้ที่เมนูจัดการ แท็บตอบรับ")
                .postId(post.getPostId()).targetDate(post.getDeliveryDate())
                // one per post per day — more offers the same day do not ring again
                .dedupeKey(NotificationType.POST_OFFER_RECEIVED + ":" + post.getPostId() + ":" + now.toLocalDate())
                .build()));
        return requestService.response(offer, false);
    }

    @Transactional
    public DeliveryRequest updateOffer(String username, Long requestId, OfferUpdate update) {
        User carrier = requestService.requireCarrier(username);
        CustomerDeliveryRequest offer = lockMyOffer(carrier, requestId);
        if (offer.getStatus() != Status.PENDING || !inFeed(offer.getPost())) {
            throw new IllegalArgumentException(OFFER_CLOSED);
        }
        offer.setOfferPrice(checkPrice(update.offerPrice()));
        offer.setMessage(checkMessage(update.message()));
        offer.setUpdatedAt(LocalDateTime.now(clock));
        return requestService.response(offer, false);
    }

    @Transactional
    public DeliveryRequest withdrawOffer(String username, Long requestId) {
        User carrier = requestService.requireCarrier(username);
        CustomerDeliveryRequest offer = lockMyOffer(carrier, requestId);
        if (offer.getStatus() == Status.CANCELLED) {
            return requestService.response(offer, false);
        }
        if (offer.getStatus() != Status.PENDING) {
            throw new IllegalArgumentException(OFFER_CLOSED);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        offer.setStatus(Status.CANCELLED);
        offer.setRespondedAt(now);
        offer.setUpdatedAt(now);
        return requestService.response(offer, false);
    }

    // ---- customer: choose an offer ----

    /** Offers on the customer's posts, newest first (tab ตอบรับ). */
    @Transactional(readOnly = true)
    public List<DeliveryRequest> customerOffers(String username) {
        User customer = access.requireCustomer(username);
        return requestService.responses(requests.findByPost_CustomerUserIdAndPost_DeletedAtIsNullAndInitiatedByOrderByRequestIdDesc(
                customer.getUserId(), Initiator.CARRIER), true);
    }

    /** The customer chooses this offer: the post goes to the owner and an order is made (design §6). */
    @Transactional
    public DeliveryRequest acceptOffer(String username, Long requestId) {
        User customer = access.requireCustomer(username);
        CustomerDeliveryRequest offer = lockOfferOfCustomer(customer, requestId);
        if (offer.getStatus() == Status.ACCEPTED) {
            return requestService.response(offer, true);
        }
        User carrier = users.findById(offer.getCarrierUserId())
                .filter(CustomerFavoriteCarrierService::isActiveCarrier)
                .orElseThrow(() -> new IllegalArgumentException("บัญชีเจ้าของรถนี้ปิดไปแล้ว — เลือกข้อเสนออื่น"));
        matchService.match(offer.getPost(), offer, carrier, customer.getUsername());
        return requestService.response(offer, true);
    }

    @Transactional
    public DeliveryRequest declineOffer(String username, Long requestId) {
        User customer = access.requireCustomer(username);
        CustomerDeliveryRequest offer = lockOfferOfCustomer(customer, requestId);
        if (offer.getStatus() == Status.DECLINED) {
            return requestService.response(offer, true);
        }
        if (offer.getStatus() != Status.PENDING) {
            throw new IllegalArgumentException(OFFER_CLOSED);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        offer.setStatus(Status.DECLINED);
        offer.setRespondedAt(now);
        offer.setUpdatedAt(now);
        CustomerPost post = offer.getPost();
        users.findById(offer.getCarrierUserId()).ifPresent(carrier -> matchService.publish(carrier,
                NotificationType.POST_OFFER_DECLINED, "ลูกค้าไม่เลือกข้อเสนอของคุณ", "โพส “" + post.getItemText() + "”",
                post, requestId));
        return requestService.response(offer, true);
    }

    // ---- helpers ----

    /** Shown in the feed: open for requests and no direct request waiting (D7). */
    private boolean inFeed(CustomerPost post) {
        return post.getDeletedAt() == null
                && CustomerPostMatchService.isOpenForRequests(post, LocalDate.now(clock))
                && requests.findByPost_PostIdAndStatusAndInitiatedBy(post.getPostId(), Status.PENDING, Initiator.CUSTOMER).isEmpty();
    }

    private CustomerDeliveryRequest lockMyOffer(User carrier, Long requestId) {
        CustomerDeliveryRequest found = requests.findById(requestId)
                .filter(r -> r.getInitiatedBy() == Initiator.CARRIER && carrier.getUserId().equals(r.getCarrierUserId()))
                .orElseThrow(() -> new NotFoundException(OFFER_NOT_FOUND));
        posts.findByIdForUpdate(found.getPost().getPostId()).orElseThrow(() -> new NotFoundException(OFFER_NOT_FOUND));
        return found;
    }

    private CustomerDeliveryRequest lockOfferOfCustomer(User customer, Long requestId) {
        CustomerDeliveryRequest found = requests.findById(requestId)
                .filter(r -> r.getInitiatedBy() == Initiator.CARRIER && customer.getUserId().equals(r.getPost().getCustomerUserId()))
                .orElseThrow(() -> new NotFoundException(OFFER_NOT_FOUND));
        posts.findMineForUpdate(found.getPost().getPostId(), customer.getUserId())
                .orElseThrow(() -> new NotFoundException(OFFER_NOT_FOUND));
        return found;
    }

    private List<FeedPost> toFeedPosts(List<CustomerPost> list, User carrier) {
        if (list.isEmpty()) {
            return List.of();
        }
        List<Long> ids = list.stream().map(CustomerPost::getPostId).toList();
        Map<String, AddressInfoDto> areas = addressRules.areasOf(list.stream()
                .flatMap(p -> Stream.of(p.getPickupSubdistrictCode(), p.getDropoffSubdistrictCode())));
        Map<Long, Long> offerCounts = requests.countPendingOffers(ids).stream()
                .collect(Collectors.toMap(row -> (Long) row[0], row -> (Long) row[1]));
        Map<Long, DeliveryRequest> mine = myOffersOn(ids, carrier);
        List<Integer> customerIds = list.stream().map(CustomerPost::getCustomerUserId).distinct().toList();
        Map<Integer, User> customers = users.findAllById(customerIds)
                .stream().collect(Collectors.toMap(User::getUserId, Function.identity()));
        Map<Integer, RatingSummary> ratings = reviews.summaries(customerIds, ReviewOptions.ROLE_CUSTOMER);
        Map<Long, Long> commentCounts = comments.countByPost(ids);
        Map<Integer, Long> delivered = customerIds.stream().collect(Collectors.toMap(Function.identity(),
                id -> posts.countByCustomerUserIdAndPostStatusAndDeletedAtIsNull(id, CustomerPostStatus.COMPLETED)));
        return list.stream().map(p -> toFeedPost(p, areas, offerCounts, mine, customers.get(p.getCustomerUserId()),
                ratings.get(p.getCustomerUserId()), commentCounts.getOrDefault(p.getPostId(), 0L),
                delivered.getOrDefault(p.getCustomerUserId(), 0L))).toList();
    }

    private static FeedPost toFeedPost(CustomerPost p, Map<String, AddressInfoDto> areas, Map<Long, Long> offerCounts,
                                       Map<Long, DeliveryRequest> mine, User customer, RatingSummary rating, long commentCount,
                                       long customerDelivered) {
        return new FeedPost(p.getPostId(), p.getItemText(), p.getItemCategory(), p.getVehicleSize(),
                p.getDeliveryDate(), p.getTimeWindow(), p.getDeliveryTime(), p.getBudget(),
                CustomerDeliveryRequestService.address(p.getPickupSubdistrictCode(), null, null, null, false, areas),
                CustomerDeliveryRequestService.address(p.getDropoffSubdistrictCode(), null, null, null, false, areas),
                ContactMask.mask(p.getNote()), p.getPostedAt(), offerCounts.getOrDefault(p.getPostId(), 0L),
                mine.get(p.getPostId()),
                customer == null ? null : firstName(customer), customer == null ? null : customer.getPictureUrl(),
                customer == null ? null : ProfileFrame.of(customer.getFinishedJobCount()), rating, commentCount, customerDelivered);
    }

    /** First name only in the feed (design §4: no full name before the customer chooses). */
    static String firstName(User customer) {
        String first = customer.getFirstName() == null ? "" : customer.getFirstName().trim();
        return first.isEmpty() ? "ลูกค้า" : first;
    }

    private Map<Long, DeliveryRequest> myOffersOn(Collection<Long> postIds, User carrier) {
        List<CustomerDeliveryRequest> offers = requests.findMyPendingOffers(postIds, carrier.getUserId());
        return requestService.responses(offers, false).stream()
                .collect(Collectors.toMap(DeliveryRequest::postId, Function.identity(), (a, b) -> a));
    }

    private static Integer checkPrice(Integer price) {
        if (price != null && (price < 1 || price > MAX_PRICE)) {
            throw new IllegalArgumentException(PRICE_INVALID);
        }
        return price;
    }

    private static String checkMessage(String message) {
        String text = blankToNull(message);
        if (text != null && text.length() > MESSAGE_MAX) {
            throw new IllegalArgumentException(MESSAGE_TOO_LONG);
        }
        return text;
    }

    private static String blankToNull(String value) {
        return CustomerAddressRules.blankToNull(value);
    }
}
