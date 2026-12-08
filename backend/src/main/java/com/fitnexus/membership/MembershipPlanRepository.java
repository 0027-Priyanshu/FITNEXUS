package com.fitnexus.membership;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MembershipPlanRepository extends JpaRepository<MembershipPlan, Long> {
    boolean existsByPlanCode(String planCode);
    List<MembershipPlan> findByActiveTrueOrderByPriceInrAsc();
}
