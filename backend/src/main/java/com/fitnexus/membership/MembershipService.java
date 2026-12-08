package com.fitnexus.membership;

import com.fitnexus.common.exception.BusinessRuleException;
import com.fitnexus.common.exception.DuplicateResourceException;
import com.fitnexus.common.exception.ResourceNotFoundException;
import com.fitnexus.common.time.IndiaTimeUtils;
import com.fitnexus.location.Location;
import com.fitnexus.location.LocationService;
import com.fitnexus.location.LocationStatus;
import com.fitnexus.member.Member;
import com.fitnexus.member.MemberService;
import com.fitnexus.membership.MembershipDtos.AssignMembershipRequest;
import com.fitnexus.membership.MembershipDtos.CancelMembershipRequest;
import com.fitnexus.membership.MembershipDtos.CreatePlanRequest;
import com.fitnexus.membership.MembershipDtos.PlanResponse;
import com.fitnexus.membership.MembershipDtos.RenewMembershipRequest;
import com.fitnexus.membership.MembershipDtos.SubscriptionResponse;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(transactionManager = "transactionalTransactionManager")
public class MembershipService {

    private final MembershipPlanRepository planRepository;
    private final MemberSubscriptionRepository subscriptionRepository;
    private final MemberService memberService;
    private final LocationService locationService;

    public MembershipService(
            MembershipPlanRepository planRepository,
            MemberSubscriptionRepository subscriptionRepository,
            MemberService memberService,
            LocationService locationService) {
        this.planRepository = planRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.memberService = memberService;
        this.locationService = locationService;
    }

    public PlanResponse createPlan(CreatePlanRequest request) {
        String code = request.planCode().trim().toUpperCase();
        if (planRepository.existsByPlanCode(code)) {
            throw new DuplicateResourceException("Membership plan code already exists: " + code);
        }
        Location location = request.locationId() != null ? locationService.findEntity(request.locationId()) : null;

        MembershipPlan plan = new MembershipPlan();
        plan.setLocation(location);
        plan.setPlanCode(code);
        plan.setName(request.name().trim());
        plan.setCategory(request.category());
        plan.setDurationDays(request.durationDays());
        plan.setPriceInr(request.priceInr().setScale(2, RoundingMode.HALF_UP));
        plan.setGstRatePct(request.gstRatePct() != null
                ? request.gstRatePct().setScale(2, RoundingMode.HALF_UP)
                : new BigDecimal("18.00"));
        plan.setActive(true);
        return PlanResponse.from(planRepository.save(plan));
    }

    @Transactional(transactionManager = "transactionalTransactionManager", readOnly = true)
    public List<PlanResponse> listActivePlans() {
        return planRepository.findByActiveTrueOrderByPriceInrAsc()
                .stream()
                .map(PlanResponse::from)
                .toList();
    }

    public SubscriptionResponse assignMembership(AssignMembershipRequest request) {
        Member member = memberService.findActiveEntity(request.memberId());
        MembershipPlan plan = findPlanEntity(request.planId());
        Location location = locationService.findEntity(request.locationId());

        if (!plan.isActive()) {
            throw new BusinessRuleException("Cannot assign inactive membership plan: " + plan.getPlanCode());
        }
        if (location.getStatus() != LocationStatus.ACTIVE) {
            throw new BusinessRuleException("Cannot assign subscription at non-active location: " + location.getCode());
        }
        if (plan.getLocation() != null && !plan.getLocation().getId().equals(location.getId())) {
            throw new BusinessRuleException("Location-specific plan does not belong to location " + location.getCode());
        }

        LocalDate todayIst = LocalDate.now(IndiaTimeUtils.IST_ZONE_ID);
        LocalDate startDate = request.startDate() != null ? request.startDate() : todayIst;
        LocalDate endDate = startDate.plusDays(plan.getDurationDays() - 1L);
        SubscriptionStatus status = startDate.isAfter(todayIst)
                ? SubscriptionStatus.PENDING
                : SubscriptionStatus.ACTIVE;

        BigDecimal agreedPrice = (request.agreedPriceInr() != null ? request.agreedPriceInr() : plan.getPriceInr())
                .setScale(2, RoundingMode.HALF_UP);

        MemberSubscription sub = new MemberSubscription();
        sub.setMember(member);
        sub.setPlan(plan);
        sub.setLocation(location);
        sub.setSubscriptionCode(generateSubscriptionCode());
        sub.setStartDate(startDate);
        sub.setEndDate(endDate);
        sub.setStatus(status);
        sub.setAutoRenew(request.autoRenew());
        sub.setRenewal(false);
        sub.setAgreedPriceInr(agreedPrice);
        return SubscriptionResponse.from(subscriptionRepository.save(sub));
    }

    public SubscriptionResponse renewMembership(Long subscriptionId, RenewMembershipRequest request) {
        MemberSubscription previous = findSubscriptionEntity(subscriptionId);
        if (previous.getStatus() == SubscriptionStatus.CANCELLED) {
            throw new BusinessRuleException("Cancelled subscription cannot be renewed directly; assign a new subscription");
        }
        MembershipPlan plan = request.newPlanId() != null
                ? findPlanEntity(request.newPlanId())
                : previous.getPlan();
        if (!plan.isActive()) {
            throw new BusinessRuleException("Cannot renew using inactive plan: " + plan.getPlanCode());
        }

        LocalDate todayIst = LocalDate.now(IndiaTimeUtils.IST_ZONE_ID);
        LocalDate startDate = previous.getEndDate().isAfter(todayIst) || previous.getEndDate().isEqual(todayIst)
                ? previous.getEndDate().plusDays(1)
                : todayIst;
        LocalDate endDate = startDate.plusDays(plan.getDurationDays() - 1L);
        SubscriptionStatus status = startDate.isAfter(todayIst)
                ? SubscriptionStatus.PENDING
                : SubscriptionStatus.ACTIVE;

        BigDecimal agreedPrice = (request.agreedPriceInr() != null ? request.agreedPriceInr() : plan.getPriceInr())
                .setScale(2, RoundingMode.HALF_UP);

        MemberSubscription renewed = new MemberSubscription();
        renewed.setMember(previous.getMember());
        renewed.setPlan(plan);
        renewed.setLocation(previous.getLocation());
        renewed.setSubscriptionCode(generateSubscriptionCode());
        renewed.setStartDate(startDate);
        renewed.setEndDate(endDate);
        renewed.setStatus(status);
        renewed.setAutoRenew(request.autoRenew());
        renewed.setRenewal(true);
        renewed.setAgreedPriceInr(agreedPrice);

        return SubscriptionResponse.from(subscriptionRepository.save(renewed));
    }

    public SubscriptionResponse cancelMembership(Long subscriptionId, CancelMembershipRequest request) {
        MemberSubscription sub = findSubscriptionEntity(subscriptionId);
        if (sub.getStatus() == SubscriptionStatus.CANCELLED) {
            throw new BusinessRuleException("Subscription is already cancelled");
        }
        if (sub.getStatus() == SubscriptionStatus.EXPIRED) {
            throw new BusinessRuleException("Expired subscription cannot be cancelled");
        }
        sub.setStatus(SubscriptionStatus.CANCELLED);
        sub.setCancelledAt(Instant.now());
        sub.setCancellationReason(request.reason().trim());
        sub.setAutoRenew(false);
        return SubscriptionResponse.from(subscriptionRepository.save(sub));
    }

    public int expireElapsedSubscriptions(LocalDate asOfDateIst) {
        LocalDate effectiveDate = asOfDateIst != null
                ? asOfDateIst
                : LocalDate.now(IndiaTimeUtils.IST_ZONE_ID);
        List<MemberSubscription> expired = subscriptionRepository.findExpiredActiveSubscriptions(effectiveDate);
        for (MemberSubscription sub : expired) {
            sub.setStatus(SubscriptionStatus.EXPIRED);
        }
        subscriptionRepository.saveAll(expired);
        return expired.size();
    }

    @Transactional(transactionManager = "transactionalTransactionManager", readOnly = true)
    public List<SubscriptionResponse> getMemberSubscriptions(Long memberId) {
        memberService.findActiveEntity(memberId);
        return subscriptionRepository.findByMemberIdOrderByStartDateDesc(memberId)
                .stream()
                .map(SubscriptionResponse::from)
                .toList();
    }

    @Transactional(transactionManager = "transactionalTransactionManager", readOnly = true)
    public MembershipPlan findPlanEntity(Long id) {
        return planRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Membership plan not found: " + id));
    }

    @Transactional(transactionManager = "transactionalTransactionManager", readOnly = true)
    public MemberSubscription findSubscriptionEntity(Long id) {
        return subscriptionRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Subscription not found: " + id));
    }

    private String generateSubscriptionCode() {
        return "SUB-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase();
    }
}
