package com.fitnexus.member;

import com.fitnexus.common.api.PagedResponse;
import com.fitnexus.common.exception.DuplicateResourceException;
import com.fitnexus.common.exception.ResourceNotFoundException;
import com.fitnexus.common.time.IndiaTimeUtils;
import com.fitnexus.location.Location;
import com.fitnexus.location.LocationService;
import com.fitnexus.member.MemberDtos.MemberResponse;
import com.fitnexus.member.MemberDtos.RegisterMemberRequest;
import com.fitnexus.member.MemberDtos.UpdateMemberRequest;
import java.time.Instant;
import java.time.LocalDate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(transactionManager = "transactionalTransactionManager")
public class MemberService {

    private final MemberRepository memberRepository;
    private final LocationService locationService;

    public MemberService(MemberRepository memberRepository, LocationService locationService) {
        this.memberRepository = memberRepository;
        this.locationService = locationService;
    }

    public MemberResponse registerMember(RegisterMemberRequest request) {
        String code = request.memberCode().trim().toUpperCase();
        String email = request.email().trim().toLowerCase();
        if (memberRepository.existsByMemberCode(code)) {
            throw new DuplicateResourceException("Member code already exists: " + code);
        }
        if (memberRepository.existsByEmailIgnoreCase(email)) {
            throw new DuplicateResourceException("Member email already registered: " + email);
        }
        Location homeLocation = locationService.findEntity(request.homeLocationId());

        Member member = new Member();
        member.setHomeLocation(homeLocation);
        member.setMemberCode(code);
        member.setFullName(request.fullName().trim());
        member.setEmail(email);
        member.setPhone(request.phone().trim());
        member.setGender(request.gender());
        member.setDateOfBirth(request.dateOfBirth());
        member.setJoinedDate(request.joinedDate() != null
                ? request.joinedDate()
                : LocalDate.now(IndiaTimeUtils.IST_ZONE_ID));
        member.setStatus(MemberStatus.ACTIVE);

        return MemberResponse.from(memberRepository.save(member));
    }

    @Transactional(transactionManager = "transactionalTransactionManager", readOnly = true)
    public MemberResponse getMember(Long id) {
        return MemberResponse.from(findActiveEntity(id));
    }

    @Transactional(transactionManager = "transactionalTransactionManager", readOnly = true)
    public PagedResponse<MemberResponse> listMembers(Long locationId, int page, int size) {
        PageRequest pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.ASC, "id"));
        Page<Member> result = locationId == null
                ? memberRepository.findByDeletedFalse(pageable)
                : memberRepository.findByHomeLocationIdAndDeletedFalse(locationId, pageable);
        return PagedResponse.of(
                result.getContent().stream().map(MemberResponse::from).toList(),
                page,
                size,
                result.getTotalElements()
        );
    }

    public MemberResponse updateMember(Long id, UpdateMemberRequest request) {
        Member member = findActiveEntity(id);
        Location homeLocation = locationService.findEntity(request.homeLocationId());
        member.setHomeLocation(homeLocation);
        member.setFullName(request.fullName().trim());
        member.setPhone(request.phone().trim());
        member.setGender(request.gender());
        member.setDateOfBirth(request.dateOfBirth());
        return MemberResponse.from(memberRepository.save(member));
    }

    public MemberResponse updateStatus(Long id, MemberStatus status) {
        Member member = findActiveEntity(id);
        member.setStatus(status);
        return MemberResponse.from(memberRepository.save(member));
    }

    public void softDeleteMember(Long id) {
        Member member = findActiveEntity(id);
        member.setDeleted(true);
        member.setDeletedAt(Instant.now());
        member.setStatus(MemberStatus.INACTIVE);
        memberRepository.save(member);
    }

    @Transactional(transactionManager = "transactionalTransactionManager", readOnly = true)
    public Member findActiveEntity(Long id) {
        return memberRepository.findByIdAndDeletedFalse(id)
                .orElseThrow(() -> new ResourceNotFoundException("Member not found: " + id));
    }
}
