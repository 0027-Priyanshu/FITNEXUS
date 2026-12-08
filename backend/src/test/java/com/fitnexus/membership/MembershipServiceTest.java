package com.fitnexus.membership;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.fitnexus.common.exception.BusinessRuleException;
import com.fitnexus.location.Location;
import com.fitnexus.location.LocationService;
import com.fitnexus.location.LocationStatus;
import com.fitnexus.member.Member;
import com.fitnexus.member.MemberService;
import com.fitnexus.membership.MembershipDtos.AssignMembershipRequest;
import com.fitnexus.membership.MembershipDtos.CancelMembershipRequest;
import com.fitnexus.membership.MembershipDtos.RenewMembershipRequest;
import com.fitnexus.membership.MembershipDtos.SubscriptionResponse;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class MembershipServiceTest {

    @Mock
    private MembershipPlanRepository planRepository;
    @Mock
    private MemberSubscriptionRepository subscriptionRepository;
    @Mock
    private MemberService memberService;
    @Mock
    private LocationService locationService;

    private MembershipService membershipService;
    private Location location;
    private Member member;
    private MembershipPlan plan;

    @BeforeEach
    void setUp() {
        membershipService = new MembershipService(planRepository, subscriptionRepository, memberService, locationService);
        location = new Location();
        location.setCode("FNX-MUM-01");
        location.setStatus(LocationStatus.ACTIVE);

        member = new Member();
        member.setMemberCode("MEM-001");

        plan = new MembershipPlan();
        plan.setPlanCode("PLN-YOG-M1");
        plan.setName("Yoga Monthly Sadhana");
        plan.setDurationDays(30);
        plan.setPriceInr(new BigDecimal("2999.00"));
        plan.setActive(true);
    }

    @Test
    void assignsMembershipWithExactDurationEndDate() {
        when(memberService.findActiveEntity(1L)).thenReturn(member);
        when(planRepository.findById(2L)).thenReturn(Optional.of(plan));
        when(locationService.findEntity(3L)).thenReturn(location);
        when(subscriptionRepository.save(any(MemberSubscription.class))).thenAnswer(inv -> inv.getArgument(0));

        LocalDate start = LocalDate.of(2026, 5, 1);
        SubscriptionResponse res = membershipService.assignMembership(
                new AssignMembershipRequest(1L, 2L, 3L, start, true, null));

        assertEquals(LocalDate.of(2026, 5, 30), res.endDate());
        assertEquals(new BigDecimal("2999.00"), res.agreedPriceInr());
        assertEquals(SubscriptionStatus.ACTIVE, res.status());
    }

    @Test
    void renewsActiveSubscriptionStartingDayAfterPreviousEnd() {
        MemberSubscription previous = new MemberSubscription();
        previous.setMember(member);
        previous.setPlan(plan);
        previous.setLocation(location);
        previous.setStatus(SubscriptionStatus.ACTIVE);
        previous.setEndDate(LocalDate.now().plusDays(5));

        when(subscriptionRepository.findById(9L)).thenReturn(Optional.of(previous));
        when(subscriptionRepository.save(any(MemberSubscription.class))).thenAnswer(inv -> inv.getArgument(0));

        SubscriptionResponse renewed = membershipService.renewMembership(
                9L, new RenewMembershipRequest(null, false, null));

        assertTrue(renewed.renewal());
        assertEquals(previous.getEndDate().plusDays(1), renewed.startDate());
        assertEquals(SubscriptionStatus.PENDING, renewed.status());
    }

    @Test
    void rejectsCancellingAlreadyExpiredSubscription() {
        MemberSubscription sub = new MemberSubscription();
        sub.setStatus(SubscriptionStatus.EXPIRED);
        when(subscriptionRepository.findById(12L)).thenReturn(Optional.of(sub));

        assertThrows(BusinessRuleException.class, () ->
                membershipService.cancelMembership(12L, new CancelMembershipRequest("Duplicate")));
    }
}
