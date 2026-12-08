package com.fitnexus.payment;

import java.math.BigDecimal;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface RefundRepository extends JpaRepository<Refund, Long> {

    boolean existsByRefundReference(String refundReference);

    List<Refund> findByPaymentIdOrderByCreatedAtDesc(Long paymentId);

    @Query("""
            SELECT COALESCE(SUM(r.refundAmountInr), 0)
            FROM Refund r
            WHERE r.payment.id = :paymentId
              AND r.refundStatus = com.fitnexus.payment.RefundStatus.PROCESSED
            """)
    BigDecimal sumProcessedRefundsForPayment(@Param("paymentId") Long paymentId);
}
