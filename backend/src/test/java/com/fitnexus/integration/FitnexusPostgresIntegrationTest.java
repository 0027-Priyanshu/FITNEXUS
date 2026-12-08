package com.fitnexus.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fitnexus.attendance.AttendanceDtos.BookingResponse;
import com.fitnexus.attendance.AttendanceDtos.CreateBookingRequest;
import com.fitnexus.attendance.AttendanceDtos.RecordAttendanceRequest;
import com.fitnexus.attendance.AttendanceService;
import com.fitnexus.attendance.AttendanceType;
import com.fitnexus.classmanagement.ClassCategory;
import com.fitnexus.classmanagement.ClassDiscipline;
import com.fitnexus.classmanagement.ClassManagementDtos.ClassResponse;
import com.fitnexus.classmanagement.ClassManagementDtos.CreateClassRequest;
import com.fitnexus.classmanagement.ClassManagementDtos.CreateScheduleRequest;
import com.fitnexus.classmanagement.ClassManagementDtos.ScheduleResponse;
import com.fitnexus.classmanagement.ClassManagementService;
import com.fitnexus.common.time.IndiaTimeUtils;
import com.fitnexus.consistency.ConsistencyCheckService;
import com.fitnexus.consistency.ConsistencyModels.ConsistencyReport;
import com.fitnexus.location.LocationDtos.CreateLocationRequest;
import com.fitnexus.location.LocationDtos.LocationResponse;
import com.fitnexus.location.LocationService;
import com.fitnexus.location.StudioType;
import com.fitnexus.member.MemberDtos.MemberResponse;
import com.fitnexus.member.MemberDtos.RegisterMemberRequest;
import com.fitnexus.member.MemberService;
import com.fitnexus.membership.MembershipDtos.AssignMembershipRequest;
import com.fitnexus.membership.MembershipDtos.CreatePlanRequest;
import com.fitnexus.membership.MembershipDtos.PlanResponse;
import com.fitnexus.membership.MembershipDtos.SubscriptionResponse;
import com.fitnexus.membership.MembershipService;
import com.fitnexus.membership.PlanCategory;
import com.fitnexus.payment.PaymentDtos.PaymentResponse;
import com.fitnexus.payment.PaymentDtos.RecordPaymentRequest;
import com.fitnexus.payment.PaymentDtos.RecordRefundRequest;
import com.fitnexus.payment.PaymentDtos.RefundResponse;
import com.fitnexus.payment.PaymentMode;
import com.fitnexus.payment.PaymentService;
import com.fitnexus.payment.PaymentStatus;
import com.fitnexus.payment.RefundStatus;
import com.fitnexus.synchronization.EtlModels.SyncExecutionReport;
import com.fitnexus.synchronization.EtlSynchronizationService;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@EnabledIfEnvironmentVariable(named = "FITNEXUS_TEST_TX_DB_PASSWORD", matches = ".+")
class FitnexusPostgresIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    @Qualifier("transactionalJdbcTemplate")
    private JdbcTemplate txJdbc;

    @Autowired
    @Qualifier("reportingJdbcTemplate")
    private JdbcTemplate rptJdbc;

    @Autowired
    private LocationService locationService;

    @Autowired
    private MemberService memberService;

    @Autowired
    private MembershipService membershipService;

    @Autowired
    private PaymentService paymentService;

    @Autowired
    private ClassManagementService classManagementService;

    @Autowired
    private AttendanceService attendanceService;

    @Autowired
    private EtlSynchronizationService etlSynchronizationService;

    @Autowired
    private ConsistencyCheckService consistencyCheckService;

    private LocalDate businessDate;
    private Long locationId;
    private Long fitnessClassId;

    @BeforeAll
    void resetTestDatabases() {
        txJdbc.execute("""
                TRUNCATE TABLE attendance_records, class_bookings, class_schedules, fitness_classes,
                               refunds, payments, member_subscriptions, membership_plans, members, locations
                RESTART IDENTITY CASCADE
                """);
        rptJdbc.execute("""
                TRUNCATE TABLE consistency_check_log, etl_failed_batches, etl_sync_run_log,
                               studio_utilization_summary, class_attendance_summary,
                               membership_lifecycle_metrics, membership_summary,
                               location_revenue_summary, daily_revenue_summary,
                               dim_fitness_class, dim_membership_plan, dim_location
                RESTART IDENTITY CASCADE
                """);
        rptJdbc.update("""
                UPDATE etl_sync_checkpoint
                SET last_watermark_ts = '1970-01-01T00:00:00Z',
                    last_watermark_id = 0,
                    last_run_status = 'NEVER_RUN',
                    updated_at = NOW()
                """);
    }

    @Test
    @Order(1)
    void flywayMigrationsAndDimDateArePopulated() {
        Integer txHistory = txJdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE success = true", Integer.class);
        Integer rptHistory = rptJdbc.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE success = true", Integer.class);
        Integer dimDateCount = rptJdbc.queryForObject("SELECT COUNT(*) FROM dim_date", Integer.class);
        String fyLabel = rptJdbc.queryForObject(
                "SELECT indian_fy_label FROM dim_date WHERE date_key = DATE '2026-04-01'", String.class);

        assertThat(txHistory).isGreaterThanOrEqualTo(1);
        assertThat(rptHistory).isGreaterThanOrEqualTo(1);
        assertThat(dimDateCount).isEqualTo(1827); // 2024-01-01 through 2028-12-31 (inclusive, 2 leap years)
        assertThat(fyLabel).isEqualTo("FY 2026-27");
    }

    @Test
    @Order(2)
    void operationalFlowsAndIncrementalEtlAreIdempotent() {
        Instant now = Instant.now();
        businessDate = IndiaTimeUtils.toIstDate(now);

        LocationResponse loc = locationService.createLocation(new CreateLocationRequest(
                "MUM-TEST-01",
                "FITNEXUS Bandra Flagship",
                StudioType.HYBRID,
                "Mumbai",
                "Maharashtra",
                "400050",
                80
        ));
        locationId = loc.id();

        MemberResponse member = memberService.registerMember(new RegisterMemberRequest(
                locationId,
                "FNX-MEM-001",
                "Aarav Sharma",
                "aarav.sharma@fitnexus.in",
                "+919820011223",
                "MALE",
                LocalDate.of(1994, 5, 12),
                businessDate
        ));

        PlanResponse plan = membershipService.createPlan(new CreatePlanRequest(
                null,
                "ANNUAL-PRO",
                "Annual Pro Unlimited",
                PlanCategory.ALL_ACCESS,
                365,
                new BigDecimal("24000.00"),
                new BigDecimal("18.00")
        ));

        SubscriptionResponse sub = membershipService.assignMembership(new AssignMembershipRequest(
                member.id(),
                plan.id(),
                locationId,
                businessDate,
                true,
                new BigDecimal("24000.00")
        ));

        PaymentResponse pay = paymentService.recordPayment(new RecordPaymentRequest(
                sub.id(),
                "PAY-TEST-001",
                new BigDecimal("24000.00"),
                new BigDecimal("3661.02"),
                new BigDecimal("2000.00"),
                PaymentMode.UPI,
                PaymentStatus.CAPTURED,
                now
        ));
        assertThat(pay.netPaidInr()).isEqualByComparingTo("22000.00");

        RefundResponse refund = paymentService.recordRefund(new RecordRefundRequest(
                pay.id(),
                "RFD-TEST-001",
                new BigDecimal("2000.00"),
                "Corporate discount adjustment",
                RefundStatus.PROCESSED,
                now
        ));
        assertThat(refund.refundAmountInr()).isEqualByComparingTo("2000.00");

        ClassResponse cls = classManagementService.createClass(new CreateClassRequest(
                locationId,
                "YOGA-VIN-01",
                "Sunrise Vinyasa Flow",
                ClassCategory.YOGA,
                ClassDiscipline.VINYASA_YOGA,
                60,
                25
        ));
        fitnessClassId = cls.id();

        ScheduleResponse schedule = classManagementService.createSchedule(new CreateScheduleRequest(
                fitnessClassId,
                "Zen Hall A",
                "Meera Nair",
                now.minus(30, ChronoUnit.MINUTES),
                now.plus(30, ChronoUnit.MINUTES),
                25
        ));

        BookingResponse booking = attendanceService.createBooking(new CreateBookingRequest(
                schedule.id(), member.id()));
        assertThat(booking.id()).isNotNull();

        attendanceService.recordAttendance(new RecordAttendanceRequest(
                member.id(),
                locationId,
                schedule.id(),
                AttendanceType.CLASS_SESSION,
                now
        ));

        // First ETL Run
        SyncExecutionReport firstRun = etlSynchronizationService.runAllPipelines();
        assertThat(firstRun.lockAcquired()).isTrue();
        assertThat(firstRun.pipelines()).allMatch(p -> !"FAILED".equals(p.status()));

        Map<String, Object> revAfterFirst = rptJdbc.queryForMap(
                "SELECT gross_revenue_inr, refund_amount_inr, net_revenue_inr, captured_payment_count, refund_count " +
                        "FROM daily_revenue_summary WHERE metric_date = ? AND location_id = ?",
                businessDate, locationId
        );
        assertThat((BigDecimal) revAfterFirst.get("gross_revenue_inr")).isEqualByComparingTo("22000.00");
        assertThat((BigDecimal) revAfterFirst.get("refund_amount_inr")).isEqualByComparingTo("2000.00");
        assertThat((BigDecimal) revAfterFirst.get("net_revenue_inr")).isEqualByComparingTo("20000.00");
        assertThat(((Number) revAfterFirst.get("captured_payment_count")).intValue()).isEqualTo(1);
        assertThat(((Number) revAfterFirst.get("refund_count")).intValue()).isEqualTo(1);

        // Second ETL Run (within lookback window -> verifies strict idempotency)
        SyncExecutionReport secondRun = etlSynchronizationService.runAllPipelines();
        assertThat(secondRun.lockAcquired()).isTrue();
        assertThat(secondRun.pipelines()).allMatch(p -> !"FAILED".equals(p.status()));

        Map<String, Object> revAfterSecond = rptJdbc.queryForMap(
                "SELECT gross_revenue_inr, refund_amount_inr, net_revenue_inr, captured_payment_count, refund_count " +
                        "FROM daily_revenue_summary WHERE metric_date = ? AND location_id = ?",
                businessDate, locationId
        );
        assertThat((BigDecimal) revAfterSecond.get("net_revenue_inr")).isEqualByComparingTo("20000.00");
        assertThat(((Number) revAfterSecond.get("captured_payment_count")).intValue()).isEqualTo(1);
        assertThat(((Number) revAfterSecond.get("refund_count")).intValue()).isEqualTo(1);

        Integer checkpointCount = rptJdbc.queryForObject(
                "SELECT COUNT(*) FROM etl_sync_checkpoint WHERE last_run_status IN ('SUCCESS', 'NO_OP')",
                Integer.class
        );
        assertThat(checkpointCount).isEqualTo(6);
    }

    @Test
    @Order(3)
    void reportingEndpointsReturnFormattedInrAndEmptyRangeSafely() throws Exception {
        String dateParam = businessDate.toString();

        mockMvc.perform(get("/api/v1/reports/revenue")
                        .param("startDate", dateParam)
                        .param("endDate", dateParam)
                        .param("locationId", String.valueOf(locationId))
                        .param("groupBy", "DAY"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.currency").value("INR"))
                .andExpect(jsonPath("$.data.timezone").value("Asia/Kolkata"))
                .andExpect(jsonPath("$.data.netRevenue").value(20000.00))
                .andExpect(jsonPath("$.data.netRevenueFormatted").value("₹20,000.00"))
                .andExpect(jsonPath("$.data.locationBreakdown[0].locationCode").value("MUM-TEST-01"));

        mockMvc.perform(get("/api/v1/reports/memberships")
                        .param("startDate", dateParam)
                        .param("endDate", dateParam))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activeMemberships").value(1))
                .andExpect(jsonPath("$.data.newRegistrations").value(1));

        mockMvc.perform(get("/api/v1/reports/attendance")
                        .param("startDate", dateParam)
                        .param("endDate", dateParam)
                        .param("category", "YOGA"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalBookings").value(1))
                .andExpect(jsonPath("$.data.actualAttendance").value(1))
                .andExpect(jsonPath("$.data.classBreakdown[0].fitnessClassId").value(fitnessClassId));

        // Attendance without optional category/locationId filters (verifies nullable SQL param typing)
        mockMvc.perform(get("/api/v1/reports/attendance")
                        .param("startDate", dateParam)
                        .param("endDate", dateParam))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalBookings").value(1))
                .andExpect(jsonPath("$.data.actualAttendance").value(1))
                .andExpect(jsonPath("$.data.pendingBookings").value(0));

        // Future empty range returns zero totals without falling back to OLTP
        mockMvc.perform(get("/api/v1/reports/revenue")
                        .param("startDate", "2028-01-01")
                        .param("endDate", "2028-01-31"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.netRevenue").value(0))
                .andExpect(jsonPath("$.data.transactionCount").value(0));
    }

    @Test
    @Order(4)
    void consistencyCheckerDetectsDriftAndAutoHeals() {
        ConsistencyReport cleanReport = consistencyCheckService.runCheck(businessDate, businessDate, false);
        assertThat(cleanReport.overallHealthy()).isTrue();
        assertThat(cleanReport.domainResults()).hasSize(4);

        // Corrupt OLAP daily_revenue_summary intentionally
        rptJdbc.update(
                "UPDATE daily_revenue_summary SET net_revenue_inr = 9999.00 WHERE metric_date = ? AND location_id = ?",
                businessDate, locationId
        );

        ConsistencyReport driftReport = consistencyCheckService.runCheck(businessDate, businessDate, false);
        assertThat(driftReport.overallHealthy()).isFalse();
        assertThat(driftReport.domainResults().getFirst().domainName()).isEqualTo("REVENUE");
        assertThat(driftReport.domainResults().getFirst().driftDetected()).isTrue();

        // Auto-heal
        ConsistencyReport healedReport = consistencyCheckService.runCheck(businessDate, businessDate, true);
        assertThat(healedReport.overallHealthy()).isTrue();
        assertThat(healedReport.domainResults().getFirst().remediationStatus()).isEqualTo("AUTO_HEALED");

        BigDecimal restoredNet = rptJdbc.queryForObject(
                "SELECT net_revenue_inr FROM daily_revenue_summary WHERE metric_date = ? AND location_id = ?",
                BigDecimal.class, businessDate, locationId
        );
        assertThat(restoredNet).isEqualByComparingTo("20000.00");

        Integer logEntries = rptJdbc.queryForObject("SELECT COUNT(*) FROM consistency_check_log", Integer.class);
        assertThat(logEntries).isGreaterThanOrEqualTo(12);
    }
}
