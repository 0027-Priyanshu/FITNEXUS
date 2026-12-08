package com.fitnexus.payment;

import com.fitnexus.common.exception.BusinessRuleException;
import com.fitnexus.common.exception.DuplicateResourceException;
import com.fitnexus.common.exception.ResourceNotFoundException;
import com.fitnexus.common.time.IndiaTimeUtils;
import com.fitnexus.membership.MemberSubscription;
import com.fitnexus.membership.MembershipService;
import com.fitnexus.payment.PaymentDtos.PaymentResponse;
import com.fitnexus.payment.PaymentDtos.RecordPaymentRequest;
import com.fitnexus.payment.PaymentDtos.RecordRefundRequest;
import com.fitnexus.payment.PaymentDtos.RefundResponse;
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
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final RefundRepository refundRepository;
    private final MembershipService membershipService;

    public PaymentService(
            PaymentRepository paymentRepository,
            RefundRepository refundRepository,
            MembershipService membershipService) {
        this.paymentRepository = paymentRepository;
        this.refundRepository = refundRepository;
        this.membershipService = membershipService;
    }

    public PaymentResponse recordPayment(RecordPaymentRequest request) {
        if (request.paymentStatus() == PaymentStatus.REFUNDED
                || request.paymentStatus() == PaymentStatus.PARTIALLY_REFUNDED) {
            throw new BusinessRuleException("New payment cannot be recorded directly with REFUNDED status");
        }
        MemberSubscription sub = membershipService.findSubscriptionEntity(request.subscriptionId());

        String reference = request.paymentReference() != null && !request.paymentReference().isBlank()
                ? request.paymentReference().trim().toUpperCase()
                : "PAY-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase();
        if (paymentRepository.existsByPaymentReference(reference)) {
            throw new DuplicateResourceException("Payment reference already exists: " + reference);
        }

        BigDecimal gross = request.grossAmountInr().setScale(2, RoundingMode.HALF_UP);
        BigDecimal tax = (request.taxAmountInr() != null ? request.taxAmountInr() : BigDecimal.ZERO)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal discount = (request.discountAmountInr() != null ? request.discountAmountInr() : BigDecimal.ZERO)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal netPaid = gross.subtract(discount).setScale(2, RoundingMode.HALF_UP);
        if (netPaid.signum() < 0) {
            throw new BusinessRuleException("Discount amount cannot exceed gross payment amount");
        }

        Instant effectiveTime = request.paidAt() != null ? request.paidAt() : Instant.now();
        LocalDate businessDateIst = IndiaTimeUtils.toIstDate(effectiveTime);

        Payment payment = new Payment();
        payment.setSubscription(sub);
        payment.setMember(sub.getMember());
        payment.setLocation(sub.getLocation());
        payment.setPaymentReference(reference);
        payment.setGrossAmountInr(gross);
        payment.setTaxAmountInr(tax);
        payment.setDiscountAmountInr(discount);
        payment.setNetPaidInr(netPaid);
        payment.setPaymentMode(request.paymentMode());
        payment.setPaymentStatus(request.paymentStatus());
        payment.setPaidAt(request.paymentStatus() == PaymentStatus.CAPTURED ? effectiveTime : null);
        payment.setBusinessDateIst(businessDateIst);
        payment.setReconciliationStatus(request.paymentStatus() == PaymentStatus.CAPTURED
                ? ReconciliationStatus.RECONCILED
                : ReconciliationStatus.PENDING);

        return PaymentResponse.from(paymentRepository.save(payment));
    }

    public RefundResponse recordRefund(RecordRefundRequest request) {
        Payment payment = paymentRepository.findById(request.paymentId())
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found: " + request.paymentId()));

        if (payment.getPaymentStatus() != PaymentStatus.CAPTURED
                && payment.getPaymentStatus() != PaymentStatus.PARTIALLY_REFUNDED) {
            throw new BusinessRuleException(
                    "Only CAPTURED or PARTIALLY_REFUNDED payments can be refunded. Current status: "
                            + payment.getPaymentStatus());
        }

        String reference = request.refundReference() != null && !request.refundReference().isBlank()
                ? request.refundReference().trim().toUpperCase()
                : "RFD-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase();
        if (refundRepository.existsByRefundReference(reference)) {
            throw new DuplicateResourceException("Refund reference already exists: " + reference);
        }

        RefundStatus status = request.refundStatus() != null ? request.refundStatus() : RefundStatus.PROCESSED;
        BigDecimal refundAmount = request.refundAmountInr().setScale(2, RoundingMode.HALF_UP);
        BigDecimal alreadyRefunded = refundRepository.sumProcessedRefundsForPayment(payment.getId());

        if (status == RefundStatus.PROCESSED) {
            BigDecimal newTotalRefunded = alreadyRefunded.add(refundAmount);
            if (newTotalRefunded.compareTo(payment.getNetPaidInr()) > 0) {
                throw new BusinessRuleException("Cumulative refunds (" + newTotalRefunded
                        + ") cannot exceed net paid amount (" + payment.getNetPaidInr() + ")");
            }
            if (newTotalRefunded.compareTo(payment.getNetPaidInr()) == 0) {
                payment.setPaymentStatus(PaymentStatus.REFUNDED);
            } else {
                payment.setPaymentStatus(PaymentStatus.PARTIALLY_REFUNDED);
            }
            paymentRepository.save(payment);
        }

        Instant processedAt = request.processedAt() != null ? request.processedAt() : Instant.now();
        Refund refund = new Refund();
        refund.setPayment(payment);
        refund.setLocation(payment.getLocation());
        refund.setRefundReference(reference);
        refund.setRefundAmountInr(refundAmount);
        refund.setRefundStatus(status);
        refund.setReason(request.reason().trim());
        refund.setProcessedAt(status == RefundStatus.PROCESSED ? processedAt : null);
        refund.setBusinessDateIst(IndiaTimeUtils.toIstDate(processedAt));

        return RefundResponse.from(refundRepository.save(refund));
    }

    @Transactional(transactionManager = "transactionalTransactionManager", readOnly = true)
    public PaymentResponse getPayment(Long id) {
        Payment payment = paymentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found: " + id));
        return PaymentResponse.from(payment);
    }

    @Transactional(transactionManager = "transactionalTransactionManager", readOnly = true)
    public List<RefundResponse> getRefundsForPayment(Long paymentId) {
        if (!paymentRepository.existsById(paymentId)) {
            throw new ResourceNotFoundException("Payment not found: " + paymentId);
        }
        return refundRepository.findByPaymentIdOrderByCreatedAtDesc(paymentId)
                .stream()
                .map(RefundResponse::from)
                .toList();
    }
}
