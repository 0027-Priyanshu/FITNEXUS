package com.fitnexus.payment;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentRepository extends JpaRepository<Payment, Long> {
    boolean existsByPaymentReference(String paymentReference);
    Optional<Payment> findByPaymentReference(String paymentReference);
    List<Payment> findBySubscriptionIdOrderByCreatedAtDesc(Long subscriptionId);
}
