package com.fitnexus.payment;

import com.fitnexus.common.model.BaseAuditEntity;
import com.fitnexus.location.Location;
import com.fitnexus.member.Member;
import com.fitnexus.membership.MemberSubscription;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "payments")
public class Payment extends BaseAuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "subscription_id", nullable = false)
    private MemberSubscription subscription;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private Member member;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "location_id", nullable = false)
    private Location location;

    @Column(name = "payment_reference", nullable = false, unique = true, length = 64)
    private String paymentReference;

    @Column(name = "gross_amount_inr", nullable = false, precision = 12, scale = 2)
    private BigDecimal grossAmountInr;

    @Column(name = "tax_amount_inr", nullable = false, precision = 12, scale = 2)
    private BigDecimal taxAmountInr = BigDecimal.ZERO;

    @Column(name = "discount_amount_inr", nullable = false, precision = 12, scale = 2)
    private BigDecimal discountAmountInr = BigDecimal.ZERO;

    @Column(name = "net_paid_inr", nullable = false, precision = 12, scale = 2)
    private BigDecimal netPaidInr;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_mode", nullable = false, length = 30)
    private PaymentMode paymentMode;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_status", nullable = false, length = 25)
    private PaymentStatus paymentStatus;

    @Column(name = "paid_at")
    private Instant paidAt;

    @Column(name = "business_date_ist", nullable = false)
    private LocalDate businessDateIst;

    @Enumerated(EnumType.STRING)
    @Column(name = "reconciliation_status", nullable = false, length = 20)
    private ReconciliationStatus reconciliationStatus = ReconciliationStatus.PENDING;

    public Long getId() {
        return id;
    }

    public MemberSubscription getSubscription() {
        return subscription;
    }

    public void setSubscription(MemberSubscription subscription) {
        this.subscription = subscription;
    }

    public Member getMember() {
        return member;
    }

    public void setMember(Member member) {
        this.member = member;
    }

    public Location getLocation() {
        return location;
    }

    public void setLocation(Location location) {
        this.location = location;
    }

    public String getPaymentReference() {
        return paymentReference;
    }

    public void setPaymentReference(String paymentReference) {
        this.paymentReference = paymentReference;
    }

    public BigDecimal getGrossAmountInr() {
        return grossAmountInr;
    }

    public void setGrossAmountInr(BigDecimal grossAmountInr) {
        this.grossAmountInr = grossAmountInr;
    }

    public BigDecimal getTaxAmountInr() {
        return taxAmountInr;
    }

    public void setTaxAmountInr(BigDecimal taxAmountInr) {
        this.taxAmountInr = taxAmountInr;
    }

    public BigDecimal getDiscountAmountInr() {
        return discountAmountInr;
    }

    public void setDiscountAmountInr(BigDecimal discountAmountInr) {
        this.discountAmountInr = discountAmountInr;
    }

    public BigDecimal getNetPaidInr() {
        return netPaidInr;
    }

    public void setNetPaidInr(BigDecimal netPaidInr) {
        this.netPaidInr = netPaidInr;
    }

    public PaymentMode getPaymentMode() {
        return paymentMode;
    }

    public void setPaymentMode(PaymentMode paymentMode) {
        this.paymentMode = paymentMode;
    }

    public PaymentStatus getPaymentStatus() {
        return paymentStatus;
    }

    public void setPaymentStatus(PaymentStatus paymentStatus) {
        this.paymentStatus = paymentStatus;
    }

    public Instant getPaidAt() {
        return paidAt;
    }

    public void setPaidAt(Instant paidAt) {
        this.paidAt = paidAt;
    }

    public LocalDate getBusinessDateIst() {
        return businessDateIst;
    }

    public void setBusinessDateIst(LocalDate businessDateIst) {
        this.businessDateIst = businessDateIst;
    }

    public ReconciliationStatus getReconciliationStatus() {
        return reconciliationStatus;
    }

    public void setReconciliationStatus(ReconciliationStatus reconciliationStatus) {
        this.reconciliationStatus = reconciliationStatus;
    }
}
