package com.core.service.report;

import com.authen.entity.Role;
import com.authen.entity.User;
import com.authen.repository.UserRepository;
import com.common.exception.NotFoundException;
import com.common.exception.PermissionDeniedException;
import com.core.constant.AccountRole;
import com.core.constant.CustomerPostStatus;
import com.core.constant.NotificationType;
import com.core.constant.ReportOptions;
import com.core.dto.report.ReportDtos.ReportCommand;
import com.core.dto.report.ReportDtos.ReportResponse;
import com.core.entity.CustomerPost;
import com.core.entity.CustomerPostComment;
import com.core.entity.Notification;
import com.core.entity.UserReport;
import com.core.repository.CustomerPostCommentRepository;
import com.core.repository.CustomerPostRepository;
import com.core.repository.UserReportRepository;
import com.core.service.customer.PostOfferService;
import com.core.service.notification.NotificationPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReportServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-12T08:00:00Z"), ZoneOffset.UTC);
    private static final LocalDateTime NOW = LocalDateTime.now(CLOCK);

    @Mock private UserRepository users;
    @Mock private UserReportRepository reports;
    @Mock private CustomerPostRepository posts;
    @Mock private CustomerPostCommentRepository comments;
    @Mock private PostOfferService postOffers;
    @Mock private NotificationPublisher notifications;
    @Mock private JdbcTemplate jdbc;

    private ReportService service;

    @BeforeEach
    void setUp() {
        service = new ReportService(users, reports, posts, comments, postOffers, notifications, jdbc, CLOCK);
    }

    private static User user(int id, String username, String role) {
        User user = new User();
        user.setUserId(id);
        user.setUsername(username);
        user.setIsActive(true);
        Role r = new Role();
        r.setRoleName(role);
        user.setRole(r);
        return user;
    }

    private static CustomerPost deliveredPost(LocalDateTime closedAt) {
        return CustomerPost.builder().postId(10L).customerUserId(1).acceptedByUserId(2).itemText("ตู้เย็น")
                .postStatus(CustomerPostStatus.COMPLETED).deliveryDate(LocalDate.of(2026, 12, 5)).closedAt(closedAt).build();
    }

    private void loggedIn(User me) {
        when(users.findByUsername(me.getUsername())).thenReturn(Optional.of(me));
    }

    @Test
    void should_saveReportAndTellAdminsAndCarrier_when_customerReportsDeliveryInsideWindow() {
        //GIVEN — post delivered 5 days ago (window 14 days), one admin, owner anucha delivered it
        User customer = user(1, "malai", AccountRole.CUSTOMER);
        loggedIn(customer);
        when(posts.findMine(10L, 1)).thenReturn(Optional.of(deliveredPost(NOW.minusDays(5))));
        when(reports.findByReportTypeAndTargetIdAndReporterUserIdAndReportStatus(
                ReportOptions.TYPE_DELIVERY, 10L, 1, ReportOptions.STATUS_OPEN)).thenReturn(Optional.empty());
        when(reports.save(any(UserReport.class))).thenAnswer(inv -> {
            UserReport report = inv.getArgument(0);
            report.setReportId(99L);
            return report;
        });
        when(jdbc.queryForList(anyString(), eq(String.class), any())).thenReturn(List.of("admin"));
        when(users.findById(2)).thenReturn(Optional.of(user(2, "anucha", "USER_VIP_0")));
        //WHEN
        ReportResponse response = service.report("malai", new ReportCommand("delivery", 10L, null, "not_received", "  ของไม่ถึง  "));
        //THEN
        ArgumentCaptor<UserReport> saved = ArgumentCaptor.forClass(UserReport.class);
        verify(reports).save(saved.capture());
        assertThat(saved.getValue().getPostId()).isEqualTo(10L);
        assertThat(saved.getValue().getReason()).isEqualTo("NOT_RECEIVED");
        assertThat(saved.getValue().getNote()).isEqualTo("ของไม่ถึง");
        assertThat(response.status()).isEqualTo(ReportOptions.STATUS_OPEN);
        ArgumentCaptor<Notification> sent = ArgumentCaptor.forClass(Notification.class);
        verify(notifications, times(2)).publish(sent.capture());
        assertThat(sent.getAllValues()).extracting(Notification::getRecipientUsername, Notification::getNotificationType)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("admin", NotificationType.REPORT_CREATED),
                        org.assertj.core.groups.Tuple.tuple("anucha", NotificationType.DELIVERY_DISPUTED));
    }

    @Test
    void should_refuse_when_deliveryReportIsAfterTheWindow() {
        //GIVEN — delivered 15 days ago
        loggedIn(user(1, "malai", AccountRole.CUSTOMER));
        when(posts.findMine(10L, 1)).thenReturn(Optional.of(deliveredPost(NOW.minusDays(15))));
        //WHEN / THEN
        assertThatThrownBy(() -> service.report("malai", new ReportCommand("DELIVERY", 10L, null, "NOT_RECEIVED", null)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage(ReportService.DELIVERY_WINDOW);
        verify(reports, never()).save(any());
    }

    @Test
    void should_returnOpenReportWithoutNotifying_when_sameTargetIsReportedAgain() {
        //GIVEN
        loggedIn(user(1, "malai", AccountRole.CUSTOMER));
        when(posts.findMine(10L, 1)).thenReturn(Optional.of(deliveredPost(NOW.minusDays(1))));
        UserReport open = UserReport.builder().reportId(5L).reportType(ReportOptions.TYPE_DELIVERY).targetId(10L)
                .reason("DAMAGED").reportStatus(ReportOptions.STATUS_OPEN).createdAt(NOW.minusHours(2)).build();
        when(reports.findByReportTypeAndTargetIdAndReporterUserIdAndReportStatus(
                ReportOptions.TYPE_DELIVERY, 10L, 1, ReportOptions.STATUS_OPEN)).thenReturn(Optional.of(open));
        //WHEN
        ReportResponse response = service.report("malai", new ReportCommand("DELIVERY", 10L, null, "NOT_RECEIVED", null));
        //THEN
        assertThat(response.reportId()).isEqualTo(5L);
        verify(reports, never()).save(any());
        verify(notifications, never()).publish(any());
    }

    @Test
    void should_askForNote_when_reasonIsOtherWithoutNote() {
        //GIVEN
        loggedIn(user(2, "anucha", "USER_VIP_0"));
        //WHEN / THEN
        assertThatThrownBy(() -> service.report("anucha", new ReportCommand("POST", 10L, null, "OTHER", "   ")))
                .isInstanceOf(IllegalArgumentException.class).hasMessage(ReportService.NOTE_REQUIRED);
    }

    @Test
    void should_refuse_when_adminReports() {
        //GIVEN
        loggedIn(user(9, "admin", AccountRole.ADMIN));
        //WHEN / THEN
        assertThatThrownBy(() -> service.report("admin", new ReportCommand("POST", 10L, null, "SPAM", null)))
                .isInstanceOf(PermissionDeniedException.class);
    }

    @Test
    void should_refuse_when_ownerReportsDelivery() {
        //GIVEN — only the customer of the post may report a delivery
        loggedIn(user(2, "anucha", "USER_VIP_0"));
        //WHEN / THEN
        assertThatThrownBy(() -> service.report("anucha", new ReportCommand("DELIVERY", 10L, null, "NOT_RECEIVED", null)))
                .isInstanceOf(PermissionDeniedException.class);
    }

    @Test
    void should_refuse_when_reportingOwnComment() {
        //GIVEN
        loggedIn(user(2, "anucha", "USER_VIP_0"));
        when(comments.findById(30L)).thenReturn(Optional.of(
                CustomerPostComment.builder().commentId(30L).postId(10L).authorUserId(2).build()));
        //WHEN / THEN
        assertThatThrownBy(() -> service.report("anucha", new ReportCommand("COMMENT", 30L, null, "SPAM", null)))
                .isInstanceOf(IllegalArgumentException.class).hasMessage(ReportService.OWN_COMMENT);
    }

    @Test
    void should_hideReview_when_reviewIsAboutSomeoneElse() {
        //GIVEN — review 77 is about user 3, not about me (user 2)
        loggedIn(user(2, "anucha", "USER_VIP_0"));
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<Object[]>>any(), eq(77L)))
                .thenReturn(List.<Object[]>of(new Object[]{3, "CUSTOMER_POST", 10L}));
        //WHEN / THEN
        assertThatThrownBy(() -> service.report("anucha", new ReportCommand("REVIEW", 77L, null, "FALSE_INFO", null)))
                .isInstanceOf(NotFoundException.class);
        verify(reports, never()).save(any());
    }
}
