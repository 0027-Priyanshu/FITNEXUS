package com.fitnexus.classmanagement;

import com.fitnexus.common.time.IndiaTimeUtils;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;

public final class ClassManagementDtos {

    private ClassManagementDtos() {}

    public record CreateClassRequest(
            @NotNull Long locationId,
            @NotBlank @Size(max = 30) String classCode,
            @NotBlank @Size(max = 120) String title,
            @NotNull ClassCategory category,
            @NotNull ClassDiscipline discipline,
            @NotNull @Min(15) Integer durationMinutes,
            @NotNull @Min(1) Integer defaultCapacity
    ) {}

    public record ClassResponse(
            Long id,
            Long locationId,
            String classCode,
            String title,
            ClassCategory category,
            ClassDiscipline discipline,
            Integer durationMinutes,
            Integer defaultCapacity,
            boolean active
    ) {
        public static ClassResponse from(FitnessClass fc) {
            return new ClassResponse(
                    fc.getId(),
                    fc.getLocation().getId(),
                    fc.getClassCode(),
                    fc.getTitle(),
                    fc.getCategory(),
                    fc.getDiscipline(),
                    fc.getDurationMinutes(),
                    fc.getDefaultCapacity(),
                    fc.isActive()
            );
        }
    }

    public record CreateScheduleRequest(
            @NotNull Long fitnessClassId,
            @NotBlank @Size(max = 60) String studioRoom,
            @NotBlank @Size(max = 100) String instructorName,
            @NotNull Instant startTimeUtc,
            Instant endTimeUtc,
            @Min(1) Integer maxCapacity
    ) {}

    public record ScheduleResponse(
            Long id,
            Long fitnessClassId,
            String classTitle,
            ClassCategory category,
            Long locationId,
            String studioRoom,
            String instructorName,
            LocalDate sessionDateIst,
            String sessionDateIstFormatted,
            String startTimeIst,
            String endTimeIst,
            Integer maxCapacity,
            ScheduleStatus scheduleStatus
    ) {
        public static ScheduleResponse from(ClassSchedule s) {
            return new ScheduleResponse(
                    s.getId(),
                    s.getFitnessClass().getId(),
                    s.getFitnessClass().getTitle(),
                    s.getFitnessClass().getCategory(),
                    s.getLocation().getId(),
                    s.getStudioRoom(),
                    s.getInstructorName(),
                    s.getSessionDateIst(),
                    IndiaTimeUtils.formatDate(s.getSessionDateIst()),
                    IndiaTimeUtils.formatTimestampIst(s.getStartTimeIst()),
                    IndiaTimeUtils.formatTimestampIst(s.getEndTimeIst()),
                    s.getMaxCapacity(),
                    s.getScheduleStatus()
            );
        }
    }
}
