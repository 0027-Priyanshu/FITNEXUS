package com.fitnexus.membership;

import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MemberSubscriptionRepository extends JpaRepository<MemberSubscription, Long> {

    boolean existsBySubscriptionCode(String subscriptionCode);

    List<MemberSubscription> findByMemberIdOrderByStartDateDesc(Long memberId);

    @Query("""
            SELECT s FROM MemberSubscription s
            WHERE s.status = com.fitnexus.membership.SubscriptionStatus.ACTIVE
              AND s.endDate < :asOfDate
            """)
    List<MemberSubscription> findExpiredActiveSubscriptions(@Param("asOfDate") LocalDate asOfDate);
}
