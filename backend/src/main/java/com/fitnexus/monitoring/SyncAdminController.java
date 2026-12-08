package com.fitnexus.monitoring;

import com.fitnexus.common.api.ApiResponse;
import com.fitnexus.monitoring.SyncStatusService.SyncStatusOverview;
import com.fitnexus.synchronization.EtlModels.SyncExecutionReport;
import com.fitnexus.synchronization.EtlSynchronizationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/sync")
@Tag(name = "Admin - ETL Synchronization", description = "Administrative ETL sync status and manual trigger endpoints")
public class SyncAdminController {

    private final SyncStatusService syncStatusService;
    private final EtlSynchronizationService synchronizationService;

    public SyncAdminController(
            SyncStatusService syncStatusService,
            EtlSynchronizationService synchronizationService) {
        this.syncStatusService = syncStatusService;
        this.synchronizationService = synchronizationService;
    }

    @GetMapping("/status")
    @Operation(summary = "View ETL watermarks, recent batch runs, and unresolved failures")
    public ApiResponse<SyncStatusOverview> status() {
        return ApiResponse.ok(syncStatusService.getStatusOverview());
    }

    @PostMapping("/trigger")
    @Operation(summary = "Manually trigger an incremental ETL synchronization cycle")
    public ApiResponse<SyncExecutionReport> trigger() {
        return ApiResponse.ok(synchronizationService.runAllPipelines());
    }
}
