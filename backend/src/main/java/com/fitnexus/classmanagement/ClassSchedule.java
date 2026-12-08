package com.fitnexus.classmanagement;

import com.fitnexus.common.model.BaseAuditEntity;
import com.fitnexus.location.Location;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "class_schedules")
public class ClassSchedule extends BaseAuditEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fitness_class_id", nullable = false)
    private FitnessClass fitnessClass;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "location_id", nullable = false)
    private Location location;

    @Column(name = "studio_room", nullable = false, length = 60)
    private String studioRoom;

    @Column(name = "instructor_name", nullable = false, length = 100)
    private String instructorName;

    @Column(name = "session_date_ist", nullable = false)
    private LocalDate sessionDateIst;

    @Column(name = "start_time_ist", nullable = false)
    private Instant startTimeIst;

    @Column(name = "end_time_ist", nullable = false)
    private Instant endTimeIst;

    @Column(name = "max_capacity", nullable = false)
    private Integer maxCapacity;

    @Enumerated(EnumType.STRING)
    @Column(name = "schedule_status", nullable = false, length = 20)
    private ScheduleStatus scheduleStatus = ScheduleStatus.SCHEDULED;

    public Long getId() {
        return id;
    }

    public FitnessClass getFitnessClass() {
        return fitnessClass;
    }

    public void setFitnessClass(FitnessClass fitnessClass) {
        this.fitnessClass = fitnessClass;
    }

    public Location getLocation() {
        return location;
    }

    public void setLocation(Location location) {
        this.location = location;
    }

    public String getStudioRoom() {
        return studioRoom;
    }

    public void setStudioRoom(String studioRoom) {
        this.studioRoom = studioRoom;
    }

    public String getInstructorName() {
        return instructorName;
    }

    public void setInstructorName(String instructorName) {
        this.instructorName = instructorName;
    }

    public LocalDate getSessionDateIst() {
        return sessionDateIst;
    }

    public void setSessionDateIst(LocalDate sessionDateIst) {
        this.sessionDateIst = sessionDateIst;
    }

    public Instant getStartTimeIst() {
        return startTimeIst;
    }

    public void setStartTimeIst(Instant startTimeIst) {
        this.startTimeIst = startTimeIst;
    }

    public Instant getEndTimeIst() {
        return endTimeIst;
    }

    public void setEndTimeIst(Instant endTimeIst) {
        this.endTimeIst = endTimeIst;
    }

    public Integer getMaxCapacity() {
        return maxCapacity;
    }

    public void setMaxCapacity(Integer maxCapacity) {
        this.maxCapacity = maxCapacity;
    }

    public ScheduleStatus getScheduleStatus() {
        return scheduleStatus;
    }

    public void setScheduleStatus(ScheduleStatus scheduleStatus) {
        this.scheduleStatus = scheduleStatus;
    }
}
