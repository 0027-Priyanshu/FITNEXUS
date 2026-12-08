package com.fitnexus.member;

import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MemberRepository extends JpaRepository<Member, Long> {
    boolean existsByMemberCode(String memberCode);
    boolean existsByEmailIgnoreCase(String email);
    Optional<Member> findByIdAndDeletedFalse(Long id);
    Page<Member> findByDeletedFalse(Pageable pageable);
    Page<Member> findByHomeLocationIdAndDeletedFalse(Long homeLocationId, Pageable pageable);
}
