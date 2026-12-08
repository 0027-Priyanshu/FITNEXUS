package com.example.fitnexus.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import com.example.fitnexus.MainActivity;
import com.example.fitnexus.R;
import com.example.fitnexus.data.DashboardSummaryBundle;
import com.example.fitnexus.model.AttendanceReportDto;
import com.example.fitnexus.model.MembershipReportDto;
import com.example.fitnexus.model.RevenueReportDto;
import com.example.fitnexus.model.RevenueReportDto.PeriodRevenueItem;
import com.example.fitnexus.model.SyncModels.SyncStatusOverviewDto;
import com.example.fitnexus.ui.chart.RevenueTrendChartView;
import com.example.fitnexus.ui.chart.RevenueTrendChartView.ChartPoint;
import com.example.fitnexus.ui.common.UiStateHelper;
import com.example.fitnexus.util.IndianFormatters;
import com.example.fitnexus.viewmodel.FitnexusViewModel;
import com.example.fitnexus.viewmodel.FitnexusViewModel.DatePreset;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.snackbar.Snackbar;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class DashboardFragment extends Fragment {

    private FitnexusViewModel viewModel;
    private SwipeRefreshLayout swipeRefresh;
    private View stateOverlay;
    private View contentContainer;
    private ChipGroup chipGroupDatePresets;
    private boolean updatingChipsProgrammatically = false;

    private TextView tvDashSyncBadge;
    private TextView tvDashNetRevenue;
    private TextView tvDashNetCompact;
    private TextView tvDashGrossRevenue;
    private TextView tvDashRefunds;
    private TextView tvDashTxCount;
    private TextView tvDashActiveMembers;
    private TextView tvDashMrrSub;
    private TextView tvDashNewRegs;
    private TextView tvDashRenewalsSub;
    private TextView tvDashChurnRate;
    private TextView tvDashCancelsSub;
    private TextView tvDashUtilization;
    private TextView tvDashAttendanceSub;
    private TextView tvDashChartCallout;
    private TextView tvDashOpsSummary;
    private TextView tvDashSyncSummary;
    private RevenueTrendChartView chartDashboardRevenue;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_dashboard, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(requireActivity()).get(FitnexusViewModel.class);

        swipeRefresh = view.findViewById(R.id.swipeRefresh);
        swipeRefresh.setColorSchemeResources(R.color.emerald_primary);
        stateOverlay = view.findViewById(R.id.stateOverlay);
        contentContainer = view.findViewById(R.id.contentContainer);
        chipGroupDatePresets = view.findViewById(R.id.chipGroupDatePresets);

        tvDashSyncBadge = view.findViewById(R.id.tvDashSyncBadge);
        tvDashNetRevenue = view.findViewById(R.id.tvDashNetRevenue);
        tvDashNetCompact = view.findViewById(R.id.tvDashNetCompact);
        tvDashGrossRevenue = view.findViewById(R.id.tvDashGrossRevenue);
        tvDashRefunds = view.findViewById(R.id.tvDashRefunds);
        tvDashTxCount = view.findViewById(R.id.tvDashTxCount);
        tvDashActiveMembers = view.findViewById(R.id.tvDashActiveMembers);
        tvDashMrrSub = view.findViewById(R.id.tvDashMrrSub);
        tvDashNewRegs = view.findViewById(R.id.tvDashNewRegs);
        tvDashRenewalsSub = view.findViewById(R.id.tvDashRenewalsSub);
        tvDashChurnRate = view.findViewById(R.id.tvDashChurnRate);
        tvDashCancelsSub = view.findViewById(R.id.tvDashCancelsSub);
        tvDashUtilization = view.findViewById(R.id.tvDashUtilization);
        tvDashAttendanceSub = view.findViewById(R.id.tvDashAttendanceSub);
        tvDashChartCallout = view.findViewById(R.id.tvDashChartCallout);
        tvDashOpsSummary = view.findViewById(R.id.tvDashOpsSummary);
        tvDashSyncSummary = view.findViewById(R.id.tvDashSyncSummary);
        chartDashboardRevenue = view.findViewById(R.id.chartDashboardRevenue);

        chartDashboardRevenue.setOnPointSelectedListener(pt ->
                tvDashChartCallout.setText(pt.fullLabel + ": Net "
                        + IndianFormatters.formatInr(pt.netValue)
                        + " · " + IndianFormatters.formatIndianInteger(pt.transactionCount) + " txns"));

        view.findViewById(R.id.btnDashViewRevenue).setOnClickListener(v -> navigateTo(R.id.nav_revenue));
        view.findViewById(R.id.btnDashOpenAttendance).setOnClickListener(v -> navigateTo(R.id.nav_attendance));
        view.findViewById(R.id.btnDashOpenSync).setOnClickListener(v -> navigateTo(R.id.nav_sync));

        swipeRefresh.setOnRefreshListener(() -> viewModel.refreshDashboard());

        chipGroupDatePresets.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (updatingChipsProgrammatically || checkedIds.isEmpty()) {
                return;
            }
            int checkedId = checkedIds.get(0);
            if (checkedId == R.id.chip7d) {
                viewModel.applyDatePreset(DatePreset.LAST_7_DAYS);
            } else if (checkedId == R.id.chip30d) {
                viewModel.applyDatePreset(DatePreset.LAST_30_DAYS);
            } else if (checkedId == R.id.chip90d) {
                viewModel.applyDatePreset(DatePreset.LAST_90_DAYS);
            } else if (checkedId == R.id.chip6m) {
                viewModel.applyDatePreset(DatePreset.LAST_6_MONTHS);
            } else if (checkedId == R.id.chipCustomDate) {
                if (getActivity() instanceof MainActivity) {
                    ((MainActivity) getActivity()).openCustomDateRangePicker();
                }
            }
        });

        viewModel.getFilterState().observe(getViewLifecycleOwner(), fs -> {
            if (fs == null) {
                return;
            }
            updatingChipsProgrammatically = true;
            int targetId = R.id.chip6m;
            switch (fs.preset) {
                case LAST_7_DAYS:
                    targetId = R.id.chip7d;
                    break;
                case LAST_30_DAYS:
                    targetId = R.id.chip30d;
                    break;
                case LAST_90_DAYS:
                    targetId = R.id.chip90d;
                    break;
                case CUSTOM:
                    targetId = R.id.chipCustomDate;
                    break;
                case LAST_6_MONTHS:
                default:
                    targetId = R.id.chip6m;
                    break;
            }
            Chip chip = view.findViewById(targetId);
            if (chip != null && !chip.isChecked()) {
                chip.setChecked(true);
            }
            updatingChipsProgrammatically = false;
        });

        viewModel.getDashboardState().observe(getViewLifecycleOwner(), state -> {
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
                        () -> viewModel.refreshDashboard(),
                        () -> UiStateHelper.showServerUrlDialog(requireContext(), viewModel));
                return;
            }
            if (state.data != null) {
                UiStateHelper.showContent(stateOverlay, contentContainer);
                bindDashboard(state.data);
                if (state.errorMessage != null) {
                    Snackbar.make(view, state.errorMessage, Snackbar.LENGTH_LONG)
                            .setAction(R.string.action_retry, v -> viewModel.refreshDashboard())
                            .show();
                }
            }
        });
    }

    private void bindDashboard(DashboardSummaryBundle bundle) {
        RevenueReportDto rev = bundle.revenue;
        MembershipReportDto mem = bundle.memberships;
        AttendanceReportDto att = bundle.attendance;
        SyncStatusOverviewDto sync = bundle.syncStatus;

        String syncIst = rev.lastSyncedAtIst != null
                ? rev.lastSyncedAtIst
                : (mem.lastSyncedAtIst != null ? mem.lastSyncedAtIst : "Not yet synced");
        tvDashSyncBadge.setText("Synced · " + syncIst);

        tvDashNetRevenue.setText(rev.netRevenueFormatted != null
                ? rev.netRevenueFormatted
                : IndianFormatters.formatInr(rev.netRevenue));
        tvDashNetCompact.setText(rev.netRevenueCompact != null
                ? rev.netRevenueCompact + " net in period"
                : IndianFormatters.formatInrCompact(rev.netRevenue));
        tvDashGrossRevenue.setText(rev.totalRevenueFormatted != null
                ? rev.totalRevenueFormatted
                : IndianFormatters.formatInr(rev.totalRevenue));
        tvDashRefunds.setText(rev.totalRefundsFormatted != null
                ? rev.totalRefundsFormatted
                : IndianFormatters.formatInr(rev.totalRefunds));
        tvDashTxCount.setText(IndianFormatters.formatIndianInteger(rev.transactionCount));

        tvDashActiveMembers.setText(IndianFormatters.formatIndianInteger(mem.activeMemberships));
        tvDashMrrSub.setText("MRR " + (mem.monthlyRecurringValueFormatted != null
                ? mem.monthlyRecurringValueFormatted
                : IndianFormatters.formatInr(mem.monthlyRecurringValueInr)));

        tvDashNewRegs.setText(IndianFormatters.formatIndianInteger(mem.newRegistrations));
        tvDashRenewalsSub.setText(IndianFormatters.formatIndianInteger(mem.renewals) + " renewals");

        tvDashChurnRate.setText(IndianFormatters.formatPercentage(mem.churnRate));
        tvDashCancelsSub.setText(IndianFormatters.formatIndianInteger(mem.cancellations) + " cancellations");

        tvDashUtilization.setText(IndianFormatters.formatPercentage(att.classUtilizationPercentage));
        tvDashAttendanceSub.setText(
                IndianFormatters.formatIndianInteger(att.actualAttendance) + " / "
                        + IndianFormatters.formatIndianInteger(att.totalScheduledCapacity) + " seats");

        // Build chronological points for chart
        List<ChartPoint> points = new ArrayList<>();
        if (rev.periodBreakdown != null && rev.periodBreakdown.items != null) {
            List<PeriodRevenueItem> items = new ArrayList<>(rev.periodBreakdown.items);
            Collections.reverse(items);
            for (PeriodRevenueItem item : items) {
                points.add(new ChartPoint(
                        item.periodKey,
                        shortPeriodLabel(item.periodKey, item.periodDisplay),
                        item.periodDisplay != null ? item.periodDisplay : item.periodKey,
                        item.totalRevenue,
                        item.netRevenue,
                        item.transactionCount));
            }
        }
        chartDashboardRevenue.setPoints(points);
        if (points.isEmpty()) {
            tvDashChartCallout.setText("No revenue period entries for selected range");
        }

        tvDashOpsSummary.setText(
                IndianFormatters.formatIndianInteger(att.totalSessions) + " sessions · "
                        + IndianFormatters.formatIndianInteger(att.totalBookings) + " bookings · "
                        + IndianFormatters.formatPercentage(att.bookingAttendanceConversionPercentage) + " conversion");

        if (sync != null) {
            int count = sync.checkpoints != null ? sync.checkpoints.size() : 0;
            tvDashSyncSummary.setText("ETL: " + (sync.etlEnabled ? "Auto (" + sync.scheduleCron + ")" : "Manual")
                    + " · " + count + " pipelines tracked · "
                    + sync.unresolvedFailures + " unresolved failures");
        } else {
            tvDashSyncSummary.setText("Reporting window: " + rev.startDateIst + " to " + rev.endDateIst + " (" + rev.timezone + ")");
        }
    }

    private String shortPeriodLabel(String key, String display) {
        if (key != null && key.length() == 10 && key.charAt(4) == '-') {
            // YYYY-MM-DD -> DD/MM
            return key.substring(8, 10) + "/" + key.substring(5, 7);
        }
        if (display != null && display.length() >= 3) {
            // "December 2026" -> "Dec"
            return display.substring(0, 3);
        }
        return key != null ? key : "";
    }

    private void navigateTo(int navId) {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).navigateToTab(navId);
        }
    }
}
