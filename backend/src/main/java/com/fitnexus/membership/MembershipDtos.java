package com.fitnexus.membership;

import com.fitnexus.common.format.IndianNumberFormatter;
import com.fitnexus.common.time.IndiaTimeUtils;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

public final class MembershipDtos {

    private MembershipDtos() {}

    public record CreatePlanRequest(
            Long locationId,
            @NotBlank @Size(max = 30) String planCode,
            @NotBlank @Size(max = 120) String name,
            @NotNull PlanCategory category,
            @NotNull @Min(1) Integer durationDays,
            @NotNull @DecimalMin("0.00") BigDecimal priceInr,
            @DecimalMin("0.00") BigDecimal gstRatePct
    ) {}

    public record PlanResponse(
            Long id,
            Long locationId,
            String planCode,
            String name,
            PlanCategory category,
            Integer durationDays,
            BigDecimal priceInr,
            String formattedPriceInr,
            BigDecimal gstRatePct,
            boolean active
    ) {
        public static PlanResponse from(MembershipPlan p) {
            return new PlanResponse(
                    p.getId(),
                    p.getLocation() != null ? p.getLocation().getId() : null,
                    p.getPlanCode(),
                    p.getName(),
                    p.getCategory(),
                    p.getDurationDays(),
                    p.getPriceInr(),
                    IndianNumberFormatter.formatInr(p.getPriceInr()),
                    p.getGstRatePct(),
                    p.isActive()
            );
        }
    }

    public record AssignMembershipRequest(
            @NotNull Long memberId,
            @NotNull Long planId,
            @NotNull Long locationId,
            LocalDate startDate,
            boolean autoRenew,
            BigDecimal agreedPriceInr
    ) {}

    public record RenewMembershipRequest(
            Long newPlanId,
            boolean autoRenew,
            BigDecimal agreedPriceInr
    ) {}

    public record CancelMembershipRequest(
            @NotBlank @Size(max = 255) String reason
    ) {}

    public record SubscriptionResponse(
            Long id,
            String subscriptionCode,
            Long memberId,
            Long planId,
            String planName,
            Long locationId,
            LocalDate startDate,
            String startDateIst,
            LocalDate endDate,
            String endDateIst,
            SubscriptionStatus status,
            boolean autoRenew,
            boolean renewal,
            BigDecimal agreedPriceInr,
            String formattedPriceInr
    ) {
        public static SubscriptionResponse from(MemberSubscription s) {
            return new SubscriptionResponse(
                    s.getId(),
                    s.getSubscriptionCode(),
                    s.getMember().getId(),
                    s.getPlan().getId(),
                    s.getPlan().getName(),
                    s.getLocation().getId(),
                    s.getStartDate(),
                    IndiaTimeUtils.formatDate(s.getStartDate()),
                    s.getEndDate(),
                    IndiaTimeUtils.formatDate(s.getEndDate()),
                    s.getStatus(),
                    s.isAutoRenew(),
                    s.isRenewal(),
                    s.getAgreedPriceInr(),
                    IndianNumberFormatter.formatInr(s.getAgreedPriceInr())
            );
        }
    }
}
