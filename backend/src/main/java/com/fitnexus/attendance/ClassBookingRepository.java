package com.fitnexus.attendance;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ClassBookingRepository extends JpaRepository<ClassBooking, Long> {
    Optional<ClassBooking> findByScheduleIdAndMemberId(Long scheduleId, Long memberId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT cb FROM ClassBooking cb WHERE cb.schedule.id = :scheduleId AND cb.member.id = :memberId")
    Optional<ClassBooking> findForUpdateByScheduleIdAndMemberId(
            @Param("scheduleId") Long scheduleId,
            @Param("memberId") Long memberId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT cb FROM ClassBooking cb WHERE cb.id = :id")
    Optional<ClassBooking> findForUpdateById(@Param("id") Long id);

    long countByScheduleIdAndBookingStatusIn(Long scheduleId, Collection<BookingStatus> statuses);
}
