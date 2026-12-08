package com.fitnexus.payment;

import com.fitnexus.common.format.IndianNumberFormatter;
import com.fitnexus.common.time.IndiaTimeUtils;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public final class PaymentDtos {

    private PaymentDtos() {}

    public record RecordPaymentRequest(
            @NotNull Long subscriptionId,
            @Size(max = 64) String paymentReference,
            @NotNull @DecimalMin("0.01") BigDecimal grossAmountInr,
            @DecimalMin("0.00") BigDecimal taxAmountInr,
            @DecimalMin("0.00") BigDecimal discountAmountInr,
            @NotNull PaymentMode paymentMode,
            @NotNull PaymentStatus paymentStatus,
            Instant paidAt
    ) {}

    public record PaymentResponse(
            Long id,
            String paymentReference,
            Long subscriptionId,
            Long memberId,
            Long locationId,
            BigDecimal grossAmountInr,
            BigDecimal taxAmountInr,
            BigDecimal discountAmountInr,
            BigDecimal netPaidInr,
            String formattedNetPaidInr,
            PaymentMode paymentMode,
            PaymentStatus paymentStatus,
            LocalDate businessDateIst,
            String formattedBusinessDateIst,
            ReconciliationStatus reconciliationStatus
    ) {
        public static PaymentResponse from(Payment p) {
            return new PaymentResponse(
                    p.getId(),
                    p.getPaymentReference(),
                    p.getSubscription().getId(),
                    p.getMember().getId(),
                    p.getLocation().getId(),
                    p.getGrossAmountInr(),
                    p.getTaxAmountInr(),
                    p.getDiscountAmountInr(),
                    p.getNetPaidInr(),
                    IndianNumberFormatter.formatInr(p.getNetPaidInr()),
                    p.getPaymentMode(),
                    p.getPaymentStatus(),
                    p.getBusinessDateIst(),
                    IndiaTimeUtils.formatDate(p.getBusinessDateIst()),
                    p.getReconciliationStatus()
            );
        }
    }

    public record RecordRefundRequest(
            @NotNull Long paymentId,
            @Size(max = 64) String refundReference,
            @NotNull @DecimalMin("0.01") BigDecimal refundAmountInr,
            @NotBlank @Size(max = 255) String reason,
            RefundStatus refundStatus,
            Instant processedAt
    ) {}

    public record RefundResponse(
            Long id,
            String refundReference,
            Long paymentId,
            Long locationId,
            BigDecimal refundAmountInr,
            String formattedRefundInr,
            RefundStatus refundStatus,
            String reason,
            LocalDate businessDateIst,
            String formattedBusinessDateIst
    ) {
        public static RefundResponse from(Refund r) {
            return new RefundResponse(
                    r.getId(),
                    r.getRefundReference(),
                    r.getPayment().getId(),
                    r.getLocation().getId(),
                    r.getRefundAmountInr(),
                    IndianNumberFormatter.formatInr(r.getRefundAmountInr()),
                    r.getRefundStatus(),
                    r.getReason(),
                    r.getBusinessDateIst(),
                    IndiaTimeUtils.formatDate(r.getBusinessDateIst())
            );
        }
    }
}
