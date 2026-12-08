package com.fitnexus.attendance;

import java.time.LocalDate;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AttendanceRecordRepository extends JpaRepository<AttendanceRecord, Long> {
    boolean existsByMemberIdAndScheduleIdAndAttendanceStatusNot(
            Long memberId, Long scheduleId, AttendanceStatus excludedStatus);

    boolean existsByMemberIdAndLocationIdAndBusinessDateIstAndScheduleIsNullAndAttendanceStatus(
            Long memberId, Long locationId, LocalDate businessDateIst, AttendanceStatus status);
}
