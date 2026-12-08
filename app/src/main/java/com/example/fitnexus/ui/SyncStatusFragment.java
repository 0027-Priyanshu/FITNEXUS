package com.example.fitnexus.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import com.example.fitnexus.R;
import com.example.fitnexus.data.FitnexusRepository.SyncAndConsistencyBundle;
import com.example.fitnexus.model.ConsistencyModels.ConsistencyHistoryEntry;
import com.example.fitnexus.model.ConsistencyModels.ConsistencyReportDto;
import com.example.fitnexus.model.SyncModels.CheckpointView;
import com.example.fitnexus.model.SyncModels.PipelineRunSummary;
import com.example.fitnexus.model.SyncModels.SyncExecutionReportDto;
import com.example.fitnexus.model.SyncModels.SyncRunLogEntry;
import com.example.fitnexus.model.SyncModels.SyncStatusOverviewDto;
import com.example.fitnexus.ui.common.UiStateHelper;
import com.example.fitnexus.util.IndianFormatters;
import com.example.fitnexus.viewmodel.FitnexusViewModel;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.snackbar.Snackbar;
import java.util.Collections;
import java.util.List;

public class SyncStatusFragment extends Fragment {

    private FitnexusViewModel viewModel;
    private SwipeRefreshLayout swipeRefresh;
    private View stateOverlay;
    private View contentContainer;

    private TextView tvSyncServerUrl;
    private TextView tvSyncHealthBadge;
    private TextView tvSyncOverviewMeta;
    private TextView tvSyncActionBanner;
    private MaterialButton btnTriggerSync;
    private MaterialButton btnRunConsistency;
    private LinearLayout containerSyncCheckpoints;
    private LinearLayout containerConsistencyHistory;
    private LinearLayout containerRecentSyncRuns;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_sync_status, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(requireActivity()).get(FitnexusViewModel.class);

        swipeRefresh = view.findViewById(R.id.swipeRefresh);
        swipeRefresh.setColorSchemeResources(R.color.emerald_primary);
        stateOverlay = view.findViewById(R.id.stateOverlay);
        contentContainer = view.findViewById(R.id.contentContainer);

        tvSyncServerUrl = view.findViewById(R.id.tvSyncServerUrl);
        tvSyncHealthBadge = view.findViewById(R.id.tvSyncHealthBadge);
        tvSyncOverviewMeta = view.findViewById(R.id.tvSyncOverviewMeta);
        tvSyncActionBanner = view.findViewById(R.id.tvSyncActionBanner);
        btnTriggerSync = view.findViewById(R.id.btnTriggerSync);
        btnRunConsistency = view.findViewById(R.id.btnRunConsistency);
        containerSyncCheckpoints = view.findViewById(R.id.containerSyncCheckpoints);
        containerConsistencyHistory = view.findViewById(R.id.containerConsistencyHistory);
        containerRecentSyncRuns = view.findViewById(R.id.containerRecentSyncRuns);

        view.findViewById(R.id.btnConfigureServer).setOnClickListener(v ->
                UiStateHelper.showServerUrlDialog(requireContext(), viewModel));

        btnTriggerSync.setOnClickListener(v -> viewModel.triggerEtlSync());
        btnRunConsistency.setOnClickListener(v -> viewModel.runConsistencyCheck());
        swipeRefresh.setOnRefreshListener(() -> viewModel.refreshSyncStatus());

        viewModel.getServerBaseUrl().observe(getViewLifecycleOwner(), url ->
                tvSyncServerUrl.setText(url != null ? url : viewModel.getDefaultServerBaseUrl()));

        viewModel.getActionInProgress().observe(getViewLifecycleOwner(), busy -> {
            boolean enabled = busy == null || !busy;
            btnTriggerSync.setEnabled(enabled);
            btnRunConsistency.setEnabled(enabled);
        });

        viewModel.getLastSyncExecution().observe(getViewLifecycleOwner(), res -> {
            if (res == null) {
                return;
            }
            tvSyncActionBanner.setVisibility(View.VISIBLE);
            if (res.isSuccess()) {
                SyncExecutionReportDto report = res.getData();
                int upserted = 0;
                if (report.pipelines != null) {
                    for (PipelineRunSummary p : report.pipelines) {
                        upserted += p.rowsUpserted;
                    }
                }
                tvSyncActionBanner.setTextColor(ContextCompat.getColor(requireContext(), R.color.emerald_primary));
                tvSyncActionBanner.setText("Manual ETL Sync completed at " + report.finishedAtIst
                        + " (" + report.totalDurationMs + " ms, " + upserted + " rows upserted).");
            } else {
                tvSyncActionBanner.setTextColor(ContextCompat.getColor(requireContext(), R.color.status_error));
                tvSyncActionBanner.setText("ETL Sync failed: " + res.getMessage());
            }
        });

        viewModel.getLastConsistencyCheck().observe(getViewLifecycleOwner(), res -> {
            if (res == null) {
                return;
            }
            tvSyncActionBanner.setVisibility(View.VISIBLE);
            if (res.isSuccess()) {
                ConsistencyReportDto report = res.getData();
                tvSyncActionBanner.setTextColor(ContextCompat.getColor(requireContext(),
                        report.overallHealthy ? R.color.emerald_primary : R.color.status_warning));
                tvSyncActionBanner.setText("Consistency check (" + report.windowStartDate + " to "
                        + report.windowEndDate + "): "
                        + (report.overallHealthy ? "HEALTHY (0 drift)" : "DRIFT DETECTED")
                        + " at " + report.checkedAtIst);
            } else {
                tvSyncActionBanner.setTextColor(ContextCompat.getColor(requireContext(), R.color.status_error));
                tvSyncActionBanner.setText("Consistency check failed: " + res.getMessage());
            }
        });

        viewModel.getSyncState().observe(getViewLifecycleOwner(), state -> {
            if (state == null) {
                return;
            }
            swipeRefresh.setRefreshing(state.loading && state.data != null);
            if (state.loading && state.data == null) {
                UiStateHelper.showLoading(stateOverlay, contentContainer);
                return;
            }
            if (state.data == null && state.errorMessage != null) {
                UiStateHelper.showError(
                        stateOverlay,
                        contentContainer,
                        state.errorType,
                        state.errorCode,
                        state.errorMessage,
                        () -> viewModel.refreshSyncStatus(),
                        () -> UiStateHelper.showServerUrlDialog(requireContext(), viewModel));
                return;
            }
            if (state.data != null) {
                UiStateHelper.showContent(stateOverlay, contentContainer);
                bindSyncBundle(state.data);
                if (state.errorMessage != null) {
                    Snackbar.make(view, state.errorMessage, Snackbar.LENGTH_LONG)
                            .setAction(R.string.action_retry, v -> viewModel.refreshSyncStatus())
                            .show();
                }
            }
        });

        if (viewModel.getSyncState().getValue() == null) {
            viewModel.refreshSyncStatus();
        }
    }

    private void bindSyncBundle(SyncAndConsistencyBundle bundle) {
        SyncStatusOverviewDto overview = bundle.syncStatus;
        List<ConsistencyHistoryEntry> history = bundle.consistencyHistory != null
                ? bundle.consistencyHistory : Collections.emptyList();

        boolean healthy = overview.unresolvedFailures == 0;
        if (overview.checkpoints != null) {
            for (CheckpointView cp : overview.checkpoints) {
                if ("FAILED".equalsIgnoreCase(cp.lastRunStatus)) {
                    healthy = false;
                    break;
                }
            }
        }

        tvSyncHealthBadge.setText(healthy ? "HEALTHY" : "ATTENTION");
        tvSyncHealthBadge.setTextColor(ContextCompat.getColor(requireContext(),
                healthy ? R.color.status_success : R.color.status_error));

        String latestSyncIst = "Never";
        if (overview.checkpoints != null && !overview.checkpoints.isEmpty()) {
            latestSyncIst = overview.checkpoints.get(0).updatedAtIst;
        }
        tvSyncOverviewMeta.setText(
                "ETL Scheduler: " + (overview.etlEnabled ? "Enabled" : "Disabled")
                        + " (" + overview.scheduleCron + ")\n"
                        + "Batch Size: " + overview.batchSize
                        + " · Unresolved Failures: " + overview.unresolvedFailures
                        + "\nLast Pipeline Update: " + latestSyncIst);

        LayoutInflater inflater = LayoutInflater.from(requireContext());

        // Checkpoints
        List<CheckpointView> checkpoints = overview.checkpoints != null
                ? overview.checkpoints : Collections.emptyList();
        containerSyncCheckpoints.removeAllViews();
        for (int i = 0; i < checkpoints.size(); i++) {
            CheckpointView cp = checkpoints.get(i);
            View row = inflater.inflate(R.layout.item_sync_row, containerSyncCheckpoints, false);
            ((TextView) row.findViewById(R.id.tvSyncTitle)).setText(cp.pipelineName);
            TextView pill = row.findViewById(R.id.tvSyncStatusPill);
            pill.setText(cp.lastRunStatus != null ? cp.lastRunStatus : "UNKNOWN");
            pill.setTextColor(ContextCompat.getColor(requireContext(),
                    "FAILED".equalsIgnoreCase(cp.lastRunStatus) ? R.color.status_error : R.color.status_success));
            ((TextView) row.findViewById(R.id.tvSyncDetail)).setText(
                    "Watermark: " + cp.lastWatermarkIst + " (ID " + cp.lastWatermarkId + ")"
                            + "\nUpdated: " + cp.updatedAtIst);
            if (i == checkpoints.size() - 1) {
                row.findViewById(R.id.rowDivider).setVisibility(View.GONE);
            }
            containerSyncCheckpoints.addView(row);
        }

        // Consistency history
        containerConsistencyHistory.removeAllViews();
        if (history.isEmpty()) {
            TextView empty = new TextView(requireContext());
            empty.setText("No consistency checks recorded yet. Tap Verify Consistency to run.");
            empty.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_muted));
            empty.setPadding(0, 12, 0, 4);
            containerConsistencyHistory.addView(empty);
        } else {
            int maxHistory = Math.min(history.size(), 12);
            for (int i = 0; i < maxHistory; i++) {
                ConsistencyHistoryEntry entry = history.get(i);
                View row = inflater.inflate(R.layout.item_sync_row, containerConsistencyHistory, false);
                ((TextView) row.findViewById(R.id.tvSyncTitle)).setText(entry.domainName);
                TextView pill = row.findViewById(R.id.tvSyncStatusPill);
                pill.setText(entry.driftDetected ? "DRIFT" : "MATCHED");
                pill.setTextColor(ContextCompat.getColor(requireContext(),
                        entry.driftDetected ? R.color.status_warning : R.color.status_success));
                ((TextView) row.findViewById(R.id.tvSyncDetail)).setText(
                        "OLTP: " + IndianFormatters.formatIndianNumber(entry.oltpControlValue, 2)
                                + " vs OLAP: " + IndianFormatters.formatIndianNumber(entry.olapControlValue, 2)
                                + " · Discrepancies: " + entry.discrepancyCount
                                + "\n" + entry.checkedAtIst + " · Remediation: " + entry.remediationStatus);
                if (i == maxHistory - 1) {
                    row.findViewById(R.id.rowDivider).setVisibility(View.GONE);
                }
                containerConsistencyHistory.addView(row);
            }
        }

        // Recent runs
        List<SyncRunLogEntry> runs = overview.recentRuns != null
                ? overview.recentRuns : Collections.emptyList();
        containerRecentSyncRuns.removeAllViews();
        if (runs.isEmpty()) {
            TextView empty = new TextView(requireContext());
            empty.setText("No sync batch runs logged yet.");
            empty.setTextColor(ContextCompat.getColor(requireContext(), R.color.text_muted));
            empty.setPadding(0, 12, 0, 4);
            containerRecentSyncRuns.addView(empty);
        } else {
            int maxRuns = Math.min(runs.size(), 10);
            for (int i = 0; i < maxRuns; i++) {
                SyncRunLogEntry run = runs.get(i);
                View row = inflater.inflate(R.layout.item_sync_row, containerRecentSyncRuns, false);
                ((TextView) row.findViewById(R.id.tvSyncTitle)).setText(
                        run.pipelineName + " (#" + run.runId + ")");
                TextView pill = row.findViewById(R.id.tvSyncStatusPill);
                pill.setText(run.status != null ? run.status : "UNKNOWN");
                pill.setTextColor(ContextCompat.getColor(requireContext(),
                        "FAILED".equalsIgnoreCase(run.status) ? R.color.status_error : R.color.status_success));
                String detail = "Scanned " + run.sourceRowsScanned
                        + " · Upserted " + run.rowsUpserted
                        + " · " + run.durationMs + " ms\nStarted: " + run.startedAtIst;
                if (run.errorMessage != null && !run.errorMessage.isEmpty()) {
                    detail += "\nError: " + run.errorMessage;
                }
                ((TextView) row.findViewById(R.id.tvSyncDetail)).setText(detail);
                if (i == maxRuns - 1) {
                    row.findViewById(R.id.rowDivider).setVisibility(View.GONE);
                }
                containerRecentSyncRuns.addView(row);
            }
        }
    }
}
