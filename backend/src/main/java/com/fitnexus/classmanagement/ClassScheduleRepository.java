package com.fitnexus.classmanagement;

import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ClassScheduleRepository extends JpaRepository<ClassSchedule, Long> {
    List<ClassSchedule> findByLocationIdAndSessionDateIstBetweenOrderByStartTimeIstAsc(
            Long locationId, LocalDate startDate, LocalDate endDate);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT cs FROM ClassSchedule cs WHERE cs.id = :id")
    Optional<ClassSchedule> findByIdForUpdate(@Param("id") Long id);
}
