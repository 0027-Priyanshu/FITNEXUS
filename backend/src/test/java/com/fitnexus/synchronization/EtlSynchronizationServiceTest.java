package com.fitnexus.synchronization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fitnexus.synchronization.EtlModels.PipelineBatchResult;
import com.fitnexus.synchronization.EtlModels.SyncCheckpoint;
import com.fitnexus.synchronization.EtlModels.SyncExecutionReport;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

@ExtendWith(MockitoExtension.class)
class EtlSynchronizationServiceTest {

    @Mock
    private ReportingMetadataRepository metadataRepository;
    @Mock
    private DimensionSyncProcessor dimensionSyncProcessor;
    @Mock
    private RevenueSyncProcessor revenueSyncProcessor;
    @Mock
    private MembershipSyncProcessor membershipSyncProcessor;
    @Mock
    private AttendanceUtilizationSyncProcessor attendanceUtilizationSyncProcessor;

    private EtlSynchronizationService service;

    @BeforeEach
    void setUp() {
        EtlProperties props = new EtlProperties();
        props.setBatchSize(100);
        props.setLookbackSeconds(120);
        props.setMaxRetries(2);

        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());

        service = new EtlSynchronizationService(
                props,
                metadataRepository,
                dimensionSyncProcessor,
                revenueSyncProcessor,
                membershipSyncProcessor,
                attendanceUtilizationSyncProcessor,
                txManager
        );
    }

    @Test
    void retriesFailedPipelineAndLogsFailureWhenAllAttemptsFail() {
        Instant baseTs = Instant.parse("2026-06-01T00:00:00Z");
        for (EtlPipelineName p : EtlPipelineName.values()) {
            when(metadataRepository.getCheckpoint(p)).thenReturn(
                    new SyncCheckpoint(p.name(), baseTs, 0L, "NEVER_RUN", baseTs));
        }
        when(metadataRepository.tryAcquirePipelineAdvisoryLock(any())).thenReturn(true);
        when(dimensionSyncProcessor.syncBatch(any(), anyLong(), anyInt()))
                .thenThrow(new RuntimeException("Simulated OLTP timeout"));
        when(revenueSyncProcessor.syncPaymentsBatch(any(), anyLong(), anyInt()))
                .thenReturn(PipelineBatchResult.empty(baseTs, 0L));
        when(revenueSyncProcessor.syncRefundsBatch(any(), anyLong(), anyInt()))
                .thenReturn(PipelineBatchResult.empty(baseTs, 0L));
        when(membershipSyncProcessor.syncBatch(any(), anyLong(), anyInt()))
                .thenReturn(PipelineBatchResult.empty(baseTs, 0L));
        when(attendanceUtilizationSyncProcessor.syncClassAttendanceBatch(any(), anyLong(), anyInt()))
                .thenReturn(PipelineBatchResult.empty(baseTs, 0L));
        when(attendanceUtilizationSyncProcessor.syncStudioUtilizationBatch(any(), anyLong(), anyInt()))
                .thenReturn(PipelineBatchResult.empty(baseTs, 0L));

        SyncExecutionReport report = service.runAllPipelines();

        assertTrue(report.lockAcquired());
        assertEquals("FAILED", report.pipelines().get(0).status());
        verify(dimensionSyncProcessor, times(2)).syncBatch(any(), anyLong(), anyInt());
        verify(metadataRepository).insertFailedBatch(eq(EtlPipelineName.DIMENSIONS), any(), any(), eq(2), any());
    }
}
