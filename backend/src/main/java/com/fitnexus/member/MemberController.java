package com.fitnexus.member;

import com.fitnexus.common.api.ApiResponse;
import com.fitnexus.common.api.PagedResponse;
import com.fitnexus.member.MemberDtos.MemberResponse;
import com.fitnexus.member.MemberDtos.RegisterMemberRequest;
import com.fitnexus.member.MemberDtos.UpdateMemberRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/operations/members")
@Validated
@Tag(name = "Operations - Members", description = "Operational member registry management (OLTP)")
public class MemberController {

    private final MemberService memberService;

    public MemberController(MemberService memberService) {
        this.memberService = memberService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Register a new member")
    public ApiResponse<MemberResponse> register(@Valid @RequestBody RegisterMemberRequest request) {
        return ApiResponse.ok(memberService.registerMember(request));
    }

    @GetMapping
    @Operation(summary = "List active/non-deleted members with optional location filter")
    public ApiResponse<PagedResponse<MemberResponse>> list(
            @RequestParam(required = false) Long locationId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ApiResponse.ok(memberService.listMembers(locationId, page, size));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get member by ID")
    public ApiResponse<MemberResponse> get(@PathVariable Long id) {
        return ApiResponse.ok(memberService.getMember(id));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update member details")
    public ApiResponse<MemberResponse> update(
            @PathVariable Long id,
            @Valid @RequestBody UpdateMemberRequest request) {
        return ApiResponse.ok(memberService.updateMember(id, request));
    }

    @PatchMapping("/{id}/status")
    @Operation(summary = "Update member status")
    public ApiResponse<MemberResponse> updateStatus(
            @PathVariable Long id,
            @RequestParam MemberStatus status) {
        return ApiResponse.ok(memberService.updateStatus(id, status));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Soft-delete a member record")
    public void softDelete(@PathVariable Long id) {
        memberService.softDeleteMember(id);
    }
}
