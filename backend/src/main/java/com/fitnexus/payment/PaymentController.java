package com.fitnexus.payment;

import com.fitnexus.common.api.ApiResponse;
import com.fitnexus.payment.PaymentDtos.PaymentResponse;
import com.fitnexus.payment.PaymentDtos.RecordPaymentRequest;
import com.fitnexus.payment.PaymentDtos.RecordRefundRequest;
import com.fitnexus.payment.PaymentDtos.RefundResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/operations/payments")
@Tag(name = "Operations - Payments & Refunds", description = "Operational INR payments and refund tracking (OLTP)")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Record an INR payment for a subscription")
    public ApiResponse<PaymentResponse> recordPayment(@Valid @RequestBody RecordPaymentRequest request) {
        return ApiResponse.ok(paymentService.recordPayment(request));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get payment details by ID")
    public ApiResponse<PaymentResponse> getPayment(@PathVariable Long id) {
        return ApiResponse.ok(paymentService.getPayment(id));
    }

    @PostMapping("/refunds")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Record a partial or full refund against a captured payment")
    public ApiResponse<RefundResponse> recordRefund(@Valid @RequestBody RecordRefundRequest request) {
        return ApiResponse.ok(paymentService.recordRefund(request));
    }

    @GetMapping("/{id}/refunds")
    @Operation(summary = "List refunds for a payment")
    public ApiResponse<List<RefundResponse>> getRefunds(@PathVariable Long id) {
        return ApiResponse.ok(paymentService.getRefundsForPayment(id));
    }
}
