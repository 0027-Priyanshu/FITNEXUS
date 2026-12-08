package com.fitnexus.payment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.fitnexus.common.exception.BusinessRuleException;
import com.fitnexus.location.Location;
import com.fitnexus.member.Member;
import com.fitnexus.membership.MemberSubscription;
import com.fitnexus.membership.MembershipService;
import com.fitnexus.payment.PaymentDtos.PaymentResponse;
import com.fitnexus.payment.PaymentDtos.RecordPaymentRequest;
import com.fitnexus.payment.PaymentDtos.RecordRefundRequest;
import com.fitnexus.payment.PaymentDtos.RefundResponse;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock
    private PaymentRepository paymentRepository;
    @Mock
    private RefundRepository refundRepository;
    @Mock
    private MembershipService membershipService;

    private PaymentService paymentService;
    private MemberSubscription subscription;

    @BeforeEach
    void setUp() {
        paymentService = new PaymentService(paymentRepository, refundRepository, membershipService);
        Location loc = new Location();
        loc.setCode("FNX-BLR-01");
        Member member = new Member();
        member.setMemberCode("MEM-00001");
        subscription = new MemberSubscription();
        subscription.setLocation(loc);
        subscription.setMember(member);
    }

    @Test
    void recordsCapturedPaymentWithIstDateBoundaryAndBigDecimalPrecision() {
        // 2026-06-15T19:00:00Z = 2026-06-16 00:30:00 IST
        Instant utcPaidAt = Instant.parse("2026-06-15T19:00:00Z");
        RecordPaymentRequest req = new RecordPaymentRequest(
                1L, "PAY-TST-01",
                new BigDecimal("6499.00"), new BigDecimal("915.10"), new BigDecimal("500.00"),
                PaymentMode.UPI, PaymentStatus.CAPTURED, utcPaidAt
        );

        when(membershipService.findSubscriptionEntity(1L)).thenReturn(subscription);
        when(paymentRepository.existsByPaymentReference("PAY-TST-01")).thenReturn(false);
        when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));

        PaymentResponse res = paymentService.recordPayment(req);

        assertEquals(new BigDecimal("5999.00"), res.netPaidInr());
        assertEquals("₹5,999.00", res.formattedNetPaidInr());
        assertEquals(LocalDate.of(2026, 6, 16), res.businessDateIst());
        assertEquals("16/06/2026", res.formattedBusinessDateIst());
    }

    @Test
    void rejectsRefundExceedingNetPaidAmount() {
        Payment payment = new Payment();
        payment.setLocation(subscription.getLocation());
        payment.setNetPaidInr(new BigDecimal("2000.00"));
        payment.setPaymentStatus(PaymentStatus.PARTIALLY_REFUNDED);

        when(paymentRepository.findById(10L)).thenReturn(Optional.of(payment));
        when(refundRepository.existsByRefundReference("RFD-OVER")).thenReturn(false);
        when(refundRepository.sumProcessedRefundsForPayment(any())).thenReturn(new BigDecimal("1500.00"));

        RecordRefundRequest req = new RecordRefundRequest(
                10L, "RFD-OVER", new BigDecimal("600.00"), "Over-refund", RefundStatus.PROCESSED, Instant.now());

        assertThrows(BusinessRuleException.class, () -> paymentService.recordRefund(req));
    }

    @Test
    void transitionsPaymentToRefundedOnFullRefund() {
        Payment payment = new Payment();
        payment.setLocation(subscription.getLocation());
        payment.setNetPaidInr(new BigDecimal("2499.00"));
        payment.setPaymentStatus(PaymentStatus.CAPTURED);

        when(paymentRepository.findById(11L)).thenReturn(Optional.of(payment));
        when(refundRepository.existsByRefundReference("RFD-FULL")).thenReturn(false);
        when(refundRepository.sumProcessedRefundsForPayment(any())).thenReturn(BigDecimal.ZERO);
        when(refundRepository.save(any(Refund.class))).thenAnswer(inv -> inv.getArgument(0));

        RefundResponse res = paymentService.recordRefund(new RecordRefundRequest(
                11L, "RFD-FULL", new BigDecimal("2499.00"), "Full cancellation", RefundStatus.PROCESSED, Instant.now()));

        assertEquals(PaymentStatus.REFUNDED, payment.getPaymentStatus());
        assertEquals("₹2,499.00", res.formattedRefundInr());
    }
}
