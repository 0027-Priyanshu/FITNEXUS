package com.fitnexus.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

import com.fitnexus.common.time.IndiaTimeUtils;
import com.fitnexus.consistency.ConsistencyCheckService;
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
import com.fitnexus.monitoring.SyncHealthIndicator;
import com.fitnexus.payment.PaymentDtos.RecordPaymentRequest;
import com.fitnexus.payment.PaymentMode;
import com.fitnexus.payment.PaymentService;
import com.fitnexus.payment.PaymentStatus;
import com.fitnexus.synchronization.EtlModels.PipelineRunSummary;
import com.fitnexus.synchronization.EtlModels.SyncCheckpoint;
import com.fitnexus.synchronization.EtlModels.SyncExecutionReport;
import com.fitnexus.synchronization.EtlPipelineName;
import com.fitnexus.synchronization.EtlSynchronizationService;
import com.fitnexus.synchronization.ReportingMetadataRepository;
import com.fitnexus.synchronization.RevenueSyncProcessor;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.actuate.health.Status;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * Fault-injection tests for ETL mid-run failures, transient reporting-DB errors,
 * retry backoff recovery, and failed-batch resolution (Task 3.2 scenarios 3, 4, 10).
 */
@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "FITNEXUS_TEST_TX_DB_PASSWORD", matches = ".+")
class EtlFaultInjectionIntegrationTest {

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
    private EtlSynchronizationService etlService;

    @Autowired
    private ReportingMetadataRepository metadataRepository;

    @Autowired
    private SyncHealthIndicator syncHealthIndicator;

    @Autowired
    private ConsistencyCheckService consistencyService;

    @MockitoSpyBean
    private RevenueSyncProcessor revenueSyncProcessor;

    private LocalDate todayIst;
    private Long locationId;
    private Long subscriptionId;

    @BeforeEach
    void setup() {
        reset(revenueSyncProcessor);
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

        todayIst = IndiaTimeUtils.toIstDate(Instant.now());
        LocationResponse loc = locationService.createLocation(new CreateLocationRequest(
                "FLT-MUM-01", "FITNEXUS Fault Test", StudioType.GYM,
                "Mumbai", "Maharashtra", "400013", 90
        ));
        locationId = loc.id();

        MemberResponse m = memberService.registerMember(new RegisterMemberRequest(
                locationId, "FLT-M-001", "Kabir Mehta", "kabir.mehta@fitnexus.in",
                "+919811112222", "MALE", LocalDate.of(1990, 1, 15), todayIst
        ));
        PlanResponse plan = membershipService.createPlan(new CreatePlanRequest(
                null, "FLT-GYM", "Fault Test Plan", PlanCategory.GYM,
                30, new BigDecimal("3000.00"), new BigDecimal("18.00")
        ));
        SubscriptionResponse sub = membershipService.assignMembership(new AssignMembershipRequest(
                m.id(), plan.id(), locationId, todayIst, false, new BigDecimal("3000.00")
        ));
        subscriptionId = sub.id();

        paymentService.recordPayment(new RecordPaymentRequest(
                subscriptionId, "FLT-PAY-001",
                new BigDecimal("3000.00"), new BigDecimal("457.63"), BigDecimal.ZERO,
                PaymentMode.UPI, PaymentStatus.CAPTURED, Instant.now()
        ));
    }

    @AfterEach
    void cleanupSpy() {
        reset(revenueSyncProcessor);
    }

    @Test
    void midRunFailureLeavesWatermarkUnadvancedAndRecoversOnSubsequentRun() {
        SyncCheckpoint before = metadataRepository.getCheckpoint(EtlPipelineName.REVENUE_PAYMENTS);

        // Scenario 3: Persistent failure across all retry attempts
        doThrow(new RuntimeException("Simulated mid-run reporting outage"))
                .when(revenueSyncProcessor).syncPaymentsBatch(any(), anyLong(), anyInt());

        SyncExecutionReport failedReport = etlService.runAllPipelines();
        PipelineRunSummary revSummary = failedReport.pipelines().stream()
                .filter(p -> EtlPipelineName.REVENUE_PAYMENTS.name().equals(p.pipelineName()))
                .findFirst()
                .orElseThrow();

        assertThat(revSummary.status()).isEqualTo("FAILED");
        assertThat(revSummary.errorMessage()).contains("Simulated mid-run reporting outage");

        // Watermark must remain at epoch (not advanced!)
        SyncCheckpoint afterFailure = metadataRepository.getCheckpoint(EtlPipelineName.REVENUE_PAYMENTS);
        assertThat(afterFailure.lastWatermarkTs()).isEqualTo(before.lastWatermarkTs());
        assertThat(afterFailure.lastRunStatus()).isEqualTo("FAILED");
        assertThat(metadataRepository.countUnresolvedFailures()).isEqualTo(1L);
        assertThat(syncHealthIndicator.health().getStatus()).isEqualTo(Status.DOWN);

        // Scenario 10: Clear fault and run recovery ETL
        reset(revenueSyncProcessor);
        SyncExecutionReport recoveryReport = etlService.runAllPipelines();
        PipelineRunSummary recoveredSummary = recoveryReport.pipelines().stream()
                .filter(p -> EtlPipelineName.REVENUE_PAYMENTS.name().equals(p.pipelineName()))
                .findFirst()
                .orElseThrow();

        assertThat(recoveredSummary.status()).isEqualTo("SUCCESS");
        assertThat(recoveredSummary.sourceRowsScanned()).isEqualTo(1);

        // Failed batch auto-resolved and health returns UP
        assertThat(metadataRepository.countUnresolvedFailures()).isZero();
        assertThat(syncHealthIndicator.health().getStatus()).isEqualTo(Status.UP);
        assertThat(consistencyService.runCheck(todayIst, todayIst, false).overallHealthy()).isTrue();
    }

    @Test
    void transientReportingOutageSucceedsWithinBackoffRetriesWithoutCorruptingWatermark() {
        // Scenario 4: Fail first 2 attempts with transient DB exception, succeed on attempt 3
        AtomicInteger attempts = new AtomicInteger(0);
        doAnswer(invocation -> {
            int attempt = attempts.incrementAndGet();
            if (attempt <= 2) {
                throw new DataAccessResourceFailureException("Transient reporting DB connection drop #" + attempt);
            }
            return invocation.callRealMethod();
        }).when(revenueSyncProcessor).syncPaymentsBatch(any(), anyLong(), anyInt());

        SyncExecutionReport report = etlService.runAllPipelines();
        PipelineRunSummary revSummary = report.pipelines().stream()
                .filter(p -> EtlPipelineName.REVENUE_PAYMENTS.name().equals(p.pipelineName()))
                .findFirst()
                .orElseThrow();

        assertThat(attempts.get()).isEqualTo(3);
        assertThat(revSummary.status()).isEqualTo("SUCCESS");
        assertThat(revSummary.sourceRowsScanned()).isEqualTo(1);
        assertThat(metadataRepository.countUnresolvedFailures()).isZero();
        assertThat(syncHealthIndicator.health().getStatus()).isEqualTo(Status.UP);
        assertThat(consistencyService.runCheck(todayIst, todayIst, false).overallHealthy()).isTrue();
    }
}
