package com.fitnexus.classmanagement;

import com.fitnexus.classmanagement.ClassManagementDtos.ClassResponse;
import com.fitnexus.classmanagement.ClassManagementDtos.CreateClassRequest;
import com.fitnexus.classmanagement.ClassManagementDtos.CreateScheduleRequest;
import com.fitnexus.classmanagement.ClassManagementDtos.ScheduleResponse;
import com.fitnexus.common.exception.BusinessRuleException;
import com.fitnexus.common.exception.DuplicateResourceException;
import com.fitnexus.common.exception.ResourceNotFoundException;
import com.fitnexus.common.time.IndiaTimeUtils;
import com.fitnexus.location.Location;
import com.fitnexus.location.LocationService;
import com.fitnexus.location.LocationStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(transactionManager = "transactionalTransactionManager")
public class ClassManagementService {

    private final FitnessClassRepository classRepository;
    private final ClassScheduleRepository scheduleRepository;
    private final LocationService locationService;

    public ClassManagementService(
            FitnessClassRepository classRepository,
            ClassScheduleRepository scheduleRepository,
            LocationService locationService) {
        this.classRepository = classRepository;
        this.scheduleRepository = scheduleRepository;
        this.locationService = locationService;
    }

    public ClassResponse createClass(CreateClassRequest request) {
        String code = request.classCode().trim().toUpperCase();
        if (classRepository.existsByClassCode(code)) {
            throw new DuplicateResourceException("Class code already exists: " + code);
        }
        Location location = locationService.findEntity(request.locationId());
        if (request.defaultCapacity() > location.getTotalCapacity()) {
            throw new BusinessRuleException("Class default capacity exceeds location total capacity");
        }
        validateDisciplineCategory(request.category(), request.discipline());

        FitnessClass fc = new FitnessClass();
        fc.setLocation(location);
        fc.setClassCode(code);
        fc.setTitle(request.title().trim());
        fc.setCategory(request.category());
        fc.setDiscipline(request.discipline());
        fc.setDurationMinutes(request.durationMinutes());
        fc.setDefaultCapacity(request.defaultCapacity());
        fc.setActive(true);
        return ClassResponse.from(classRepository.save(fc));
    }

    @Transactional(transactionManager = "transactionalTransactionManager", readOnly = true)
    public List<ClassResponse> listClassesByLocation(Long locationId) {
        return classRepository.findByLocationIdAndActiveTrueOrderByTitleAsc(locationId)
                .stream()
                .map(ClassResponse::from)
                .toList();
    }

    public ScheduleResponse createSchedule(CreateScheduleRequest request) {
        FitnessClass fc = classRepository.findById(request.fitnessClassId())
                .orElseThrow(() -> new ResourceNotFoundException("Fitness class not found: " + request.fitnessClassId()));
        if (!fc.isActive()) {
            throw new BusinessRuleException("Cannot schedule inactive class: " + fc.getClassCode());
        }
        Location location = fc.getLocation();
        if (location.getStatus() != LocationStatus.ACTIVE) {
            throw new BusinessRuleException("Cannot schedule class at non-active location: " + location.getCode());
        }

        Instant start = request.startTimeUtc();
        Instant end = request.endTimeUtc() != null
                ? request.endTimeUtc()
                : start.plus(fc.getDurationMinutes(), ChronoUnit.MINUTES);
        if (!end.isAfter(start)) {
            throw new BusinessRuleException("Schedule end time must be after start time");
        }
        int capacity = request.maxCapacity() != null ? request.maxCapacity() : fc.getDefaultCapacity();
        if (capacity > location.getTotalCapacity()) {
            throw new BusinessRuleException("Schedule max capacity exceeds location total capacity");
        }

        ClassSchedule schedule = new ClassSchedule();
        schedule.setFitnessClass(fc);
        schedule.setLocation(location);
        schedule.setStudioRoom(request.studioRoom().trim());
        schedule.setInstructorName(request.instructorName().trim());
        schedule.setSessionDateIst(IndiaTimeUtils.toIstDate(start));
        schedule.setStartTimeIst(start);
        schedule.setEndTimeIst(end);
        schedule.setMaxCapacity(capacity);
        schedule.setScheduleStatus(ScheduleStatus.SCHEDULED);
        return ScheduleResponse.from(scheduleRepository.save(schedule));
    }

    public ScheduleResponse updateScheduleStatus(Long scheduleId, ScheduleStatus status) {
        ClassSchedule schedule = findScheduleEntity(scheduleId);
        schedule.setScheduleStatus(status);
        return ScheduleResponse.from(scheduleRepository.save(schedule));
    }

    @Transactional(transactionManager = "transactionalTransactionManager", readOnly = true)
    public List<ScheduleResponse> listSchedules(Long locationId, LocalDate startDate, LocalDate endDate) {
        return scheduleRepository
                .findByLocationIdAndSessionDateIstBetweenOrderByStartTimeIstAsc(locationId, startDate, endDate)
                .stream()
                .map(ScheduleResponse::from)
                .toList();
    }

    @Transactional(transactionManager = "transactionalTransactionManager", readOnly = true)
    public ClassSchedule findScheduleEntity(Long id) {
        return scheduleRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Class schedule not found: " + id));
    }

    public ClassSchedule findScheduleEntityForUpdate(Long id) {
        return scheduleRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Class schedule not found: " + id));
    }

    private void validateDisciplineCategory(ClassCategory category, ClassDiscipline discipline) {
        boolean isYogaDiscipline = discipline == ClassDiscipline.HATHA_YOGA
                || discipline == ClassDiscipline.VINYASA_YOGA
                || discipline == ClassDiscipline.ASHTANGA_YOGA
                || discipline == ClassDiscipline.PRANAYAMA;
        if (category == ClassCategory.YOGA && !isYogaDiscipline) {
            throw new BusinessRuleException("YOGA category must use a yoga discipline");
        }
        if (category == ClassCategory.GYM && isYogaDiscipline) {
            throw new BusinessRuleException("GYM category cannot use a yoga discipline");
        }
    }
}
