package com.fitnexus.membership;

import com.fitnexus.common.api.ApiResponse;
import com.fitnexus.membership.MembershipDtos.AssignMembershipRequest;
import com.fitnexus.membership.MembershipDtos.CancelMembershipRequest;
import com.fitnexus.membership.MembershipDtos.CreatePlanRequest;
import com.fitnexus.membership.MembershipDtos.PlanResponse;
import com.fitnexus.membership.MembershipDtos.RenewMembershipRequest;
import com.fitnexus.membership.MembershipDtos.SubscriptionResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/operations/memberships")
@Tag(name = "Operations - Memberships", description = "Operational membership plans & subscription lifecycle (OLTP)")
public class MembershipController {

    private final MembershipService membershipService;

    public MembershipController(MembershipService membershipService) {
        this.membershipService = membershipService;
    }

    @PostMapping("/plans")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a membership plan")
    public ApiResponse<PlanResponse> createPlan(@Valid @RequestBody CreatePlanRequest request) {
        return ApiResponse.ok(membershipService.createPlan(request));
    }

    @GetMapping("/plans")
    @Operation(summary = "List active membership plans")
    public ApiResponse<List<PlanResponse>> listPlans() {
        return ApiResponse.ok(membershipService.listActivePlans());
    }

    @PostMapping("/subscriptions")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Assign a membership subscription to a member")
    public ApiResponse<SubscriptionResponse> assign(@Valid @RequestBody AssignMembershipRequest request) {
        return ApiResponse.ok(membershipService.assignMembership(request));
    }

    @PostMapping("/subscriptions/{id}/renew")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Renew an existing subscription")
    public ApiResponse<SubscriptionResponse> renew(
            @PathVariable Long id,
            @Valid @RequestBody RenewMembershipRequest request) {
        return ApiResponse.ok(membershipService.renewMembership(id, request));
    }

    @PostMapping("/subscriptions/{id}/cancel")
    @Operation(summary = "Cancel a subscription")
    public ApiResponse<SubscriptionResponse> cancel(
            @PathVariable Long id,
            @Valid @RequestBody CancelMembershipRequest request) {
        return ApiResponse.ok(membershipService.cancelMembership(id, request));
    }

    @PostMapping("/subscriptions/expire-elapsed")
    @Operation(summary = "Mark elapsed active subscriptions as EXPIRED as of IST date")
    public ApiResponse<Map<String, Integer>> expireElapsed(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate asOfDate) {
        int count = membershipService.expireElapsedSubscriptions(asOfDate);
        return ApiResponse.ok(Map.of("expiredCount", count));
    }

    @GetMapping("/members/{memberId}/subscriptions")
    @Operation(summary = "List subscriptions for a member")
    public ApiResponse<List<SubscriptionResponse>> memberSubscriptions(@PathVariable Long memberId) {
        return ApiResponse.ok(membershipService.getMemberSubscriptions(memberId));
    }
}
