package com.core.repository;

import com.core.dto.customer.CustomerPostCommentActivity;
import com.core.entity.CustomerPost;
import com.core.entity.CustomerPostComment;
import com.core.entity.Order;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the comment queries against a real PostgreSQL — the method-name queries are only parsed when Spring starts,
 * and the per-post count is a JPQL group-by. Skipped when Docker is not available.
 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers(disabledWithoutDocker = true)
class CustomerPostCommentRepositoryTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = {Order.class, com.authen.entity.User.class})
    @EnableJpaRepositories(basePackageClasses = CustomerPostCommentRepository.class)
    static class JpaSliceConfig {
    }

    private static final LocalDateTime T = LocalDateTime.of(2026, 11, 8, 9, 0);

    @Autowired
    private CustomerPostCommentRepository repository;
    @Autowired
    private TestEntityManager em;

    @Test
    void should_listEveryCommentOldestFirstAndCountLiveOnes_when_postHasCommentsRepliesAndDeleted() {
        //GIVEN — post 10: top 1, reply 2 (to 1), deleted 3, later top 4 · post 20: one comment
        CustomerPostComment c1 = save(10L, null, T, null);
        save(10L, c1.getCommentId(), T.plusMinutes(5), null);
        save(10L, null, T.plusMinutes(6), T.plusMinutes(7));
        save(10L, null, T.plusMinutes(8), null);
        save(20L, null, T, null);
        em.flush();
        em.clear();

        //WHEN
        List<CustomerPostComment> all = repository.findByPostIdOrderByCreatedAtAscCommentIdAsc(10L);
        Map<Long, Long> counts = repository.countByPostIds(List.of(10L, 20L, 30L)).stream()
                .collect(Collectors.toMap(r -> (Long) r[0], r -> (Long) r[1]));

        //THEN — deleted rows included in the list (the service decides), excluded from the count
        assertThat(all).extracting(CustomerPostComment::getCreatedAt)
                .containsExactly(T, T.plusMinutes(5), T.plusMinutes(6), T.plusMinutes(8));
        assertThat(all.get(1).getParentCommentId()).isEqualTo(c1.getCommentId());
        assertThat(counts).containsExactlyInAnyOrderEntriesOf(Map.of(10L, 3L, 20L, 1L));
    }

    @Test
    void should_findOnlyLiveCommentOfThatPost_when_lookingUpById() {
        //GIVEN
        CustomerPostComment live = save(10L, null, T, null);
        CustomerPostComment deleted = save(10L, null, T, T.plusMinutes(1));
        em.flush();

        //WHEN / THEN
        assertThat(repository.findByCommentIdAndPostIdAndDeletedAtIsNull(live.getCommentId(), 10L)).isPresent();
        assertThat(repository.findByCommentIdAndPostIdAndDeletedAtIsNull(live.getCommentId(), 20L)).isEmpty();
        assertThat(repository.findByCommentIdAndPostIdAndDeletedAtIsNull(deleted.getCommentId(), 10L)).isEmpty();
    }

    @Test
    void should_returnLatestLiveExternalComment_when_customerOwnsThePost() {
        //GIVEN
        Long ownPost = savePost(1, null);
        Long otherPost = savePost(2, null);
        Long deletedPost = savePost(1, T);
        save(ownPost, null, T, null, 2);
        CustomerPostComment latest = save(ownPost, null, T.plusMinutes(1), null, 2);
        save(ownPost, null, T.plusMinutes(2), null, 1);
        save(ownPost, null, T.plusMinutes(3), T.plusMinutes(4), 2);
        save(otherPost, null, T, null, 3);
        save(deletedPost, null, T, null, 2);
        em.flush();

        //WHEN
        List<CustomerPostCommentActivity> activity = repository.latestExternalByCustomer(1);

        //THEN
        assertThat(activity).containsExactly(new CustomerPostCommentActivity(ownPost, "OPEN", latest.getCommentId()));
    }

    private Long savePost(int customerId, LocalDateTime deletedAt) {
        return em.persist(CustomerPost.builder().customerUserId(customerId).postStatus("OPEN").itemText("Documents")
                .vehicleSize("ANY").dropoffSubdistrictCode("470101").deliveryDate(T.toLocalDate())
                .timeWindow("ANY").contactPhone("0812345678").postedAt(T).createdAt(T).deletedAt(deletedAt).build())
                .getPostId();
    }

    private CustomerPostComment save(Long postId, Long parentId, LocalDateTime createdAt, LocalDateTime deletedAt) {
        return save(postId, parentId, createdAt, deletedAt, 1);
    }

    private CustomerPostComment save(Long postId, Long parentId, LocalDateTime createdAt, LocalDateTime deletedAt, int authorId) {
        return em.persist(CustomerPostComment.builder().postId(postId).parentCommentId(parentId).authorUserId(authorId)
                .body("b").createdAt(createdAt).deletedAt(deletedAt).build());
    }
}
