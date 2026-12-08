package com.example.fitnexus.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import com.example.fitnexus.R;
import com.example.fitnexus.model.RevenueReportDto;
import com.example.fitnexus.model.RevenueReportDto.LocationRevenueItem;
import com.example.fitnexus.model.RevenueReportDto.PeriodRevenueItem;
import com.example.fitnexus.ui.chart.RevenueTrendChartView;
import com.example.fitnexus.ui.chart.RevenueTrendChartView.ChartPoint;
import com.example.fitnexus.ui.common.UiStateHelper;
import com.example.fitnexus.util.IndianFormatters;
import com.example.fitnexus.viewmodel.FitnexusViewModel;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.snackbar.Snackbar;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class RevenueFragment extends Fragment {

    private FitnexusViewModel viewModel;
    private SwipeRefreshLayout swipeRefresh;
    private View stateOverlay;
    private View contentContainer;
    private ChipGroup chipGroupRevenueBy;
    private boolean updatingGroupChip = false;

    private TextView tvRevNet;
    private TextView tvRevNetCompact;
    private TextView tvRevGross;
    private TextView tvRevGrossCompact;
    private TextView tvRevRefunds;
    private TextView tvRevRefundCount;
    private TextView tvRevTxCount;
    private TextView tvRevLastSynced;
    private View cardRevTrendChart;
    private TextView tvRevChartTitle;
    private TextView tvRevChartCallout;
    private RevenueTrendChartView chartRevenue;
    private TextView tvRevPeriodHeader;
    private LinearLayout containerRevPeriods;
    private LinearLayout containerRevLocations;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_revenue, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(requireActivity()).get(FitnexusViewModel.class);

        swipeRefresh = view.findViewById(R.id.swipeRefresh);
        swipeRefresh.setColorSchemeResources(R.color.emerald_primary);
        stateOverlay = view.findViewById(R.id.stateOverlay);
        contentContainer = view.findViewById(R.id.contentContainer);
        chipGroupRevenueBy = view.findViewById(R.id.chipGroupRevenueBy);

        tvRevNet = view.findViewById(R.id.tvRevNet);
        tvRevNetCompact = view.findViewById(R.id.tvRevNetCompact);
        tvRevGross = view.findViewById(R.id.tvRevGross);
        tvRevGrossCompact = view.findViewById(R.id.tvRevGrossCompact);
        tvRevRefunds = view.findViewById(R.id.tvRevRefunds);
        tvRevRefundCount = view.findViewById(R.id.tvRevRefundCount);
        tvRevTxCount = view.findViewById(R.id.tvRevTxCount);
        tvRevLastSynced = view.findViewById(R.id.tvRevLastSynced);
        cardRevTrendChart = view.findViewById(R.id.cardRevTrendChart);
        tvRevChartTitle = view.findViewById(R.id.tvRevChartTitle);
        tvRevChartCallout = view.findViewById(R.id.tvRevChartCallout);
        chartRevenue = view.findViewById(R.id.chartRevenue);
        tvRevPeriodHeader = view.findViewById(R.id.tvRevPeriodHeader);
        containerRevPeriods = view.findViewById(R.id.containerRevPeriods);
        containerRevLocations = view.findViewById(R.id.containerRevLocations);

        chartRevenue.setOnPointSelectedListener(pt ->
                tvRevChartCallout.setText(pt.fullLabel + ": Net "
                        + IndianFormatters.formatInr(pt.netValue)
                        + " · Gross " + IndianFormatters.formatInr(pt.grossValue)));

        swipeRefresh.setOnRefreshListener(() -> viewModel.refreshRevenue());

        chipGroupRevenueBy.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (updatingGroupChip || checkedIds.isEmpty()) {
                return;
            }
            int id = checkedIds.get(0);
            if (id == R.id.chipGroupMonth) {
                viewModel.setRevenueGroupBy("MONTH");
            } else if (id == R.id.chipGroupDay) {
                viewModel.setRevenueGroupBy("DAY");
            } else if (id == R.id.chipGroupLocation) {
                viewModel.setRevenueGroupBy("LOCATION");
            }
        });

        viewModel.getRevenueGroupBy().observe(getViewLifecycleOwner(), groupBy -> {
            updatingGroupChip = true;
            int target = R.id.chipGroupMonth;
            if ("DAY".equals(groupBy)) {
                target = R.id.chipGroupDay;
            } else if ("LOCATION".equals(groupBy)) {
                target = R.id.chipGroupLocation;
            }
            Chip chip = view.findViewById(target);
            if (chip != null && !chip.isChecked()) {
                chip.setChecked(true);
            }
            updatingGroupChip = false;
        });

        viewModel.getRevenueState().observe(getViewLifecycleOwner(), state -> {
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
                        () -> viewModel.refreshRevenue(),
                        () -> UiStateHelper.showServerUrlDialog(requireContext(), viewModel));
                return;
            }
            if (state.data != null) {
                if (state.data.transactionCount == 0
                        && (state.data.locationBreakdown == null || state.data.locationBreakdown.isEmpty())) {
                    UiStateHelper.showEmpty(
                            stateOverlay,
                            contentContainer,
                            "No revenue records found for " + state.data.startDateIst + " – " + state.data.endDateIst,
                            () -> viewModel.refreshRevenue());
                } else {
                    UiStateHelper.showContent(stateOverlay, contentContainer);
                    bindRevenue(state.data);
                }
                if (state.errorMessage != null) {
                    Snackbar.make(view, state.errorMessage, Snackbar.LENGTH_LONG)
                            .setAction(R.string.action_retry, v -> viewModel.refreshRevenue())
                            .show();
                }
            }
        });

        if (viewModel.getRevenueState().getValue() == null) {
            viewModel.refreshRevenue();
        }
    }

    private void bindRevenue(RevenueReportDto dto) {
        tvRevNet.setText(dto.netRevenueFormatted != null
                ? dto.netRevenueFormatted : IndianFormatters.formatInr(dto.netRevenue));
        tvRevNetCompact.setText(dto.netRevenueCompact != null
                ? dto.netRevenueCompact : IndianFormatters.formatInrCompact(dto.netRevenue));
        tvRevGross.setText(dto.totalRevenueFormatted != null
                ? dto.totalRevenueFormatted : IndianFormatters.formatInr(dto.totalRevenue));
        tvRevGrossCompact.setText(dto.totalRevenueCompact != null
                ? dto.totalRevenueCompact : IndianFormatters.formatInrCompact(dto.totalRevenue));
        tvRevRefunds.setText(dto.totalRefundsFormatted != null
                ? dto.totalRefundsFormatted : IndianFormatters.formatInr(dto.totalRefunds));
        tvRevRefundCount.setText(IndianFormatters.formatIndianInteger(dto.refundCount) + " refunds");
        tvRevTxCount.setText(IndianFormatters.formatIndianInteger(dto.transactionCount));
        tvRevLastSynced.setText(dto.lastSyncedAtIst != null ? dto.lastSyncedAtIst : "Synced");

        List<PeriodRevenueItem> periodItems = dto.periodBreakdown != null && dto.periodBreakdown.items != null
                ? dto.periodBreakdown.items : Collections.emptyList();

        if ("LOCATION".equals(dto.groupBy)) {
            cardRevTrendChart.setVisibility(View.GONE);
            tvRevPeriodHeader.setText("Ranked Branches (" + periodItems.size() + ")");
        } else {
            cardRevTrendChart.setVisibility(View.VISIBLE);
            tvRevChartTitle.setText("DAY".equals(dto.groupBy) ? "Daily Revenue Trend" : "Monthly Revenue Trend");
            tvRevPeriodHeader.setText("DAY".equals(dto.groupBy)
                    ? "Daily Breakdown (" + periodItems.size() + " days)"
                    : "Monthly Breakdown (" + periodItems.size() + " months)");

            List<PeriodRevenueItem> chronological = new ArrayList<>(periodItems);
            Collections.reverse(chronological);
            List<ChartPoint> chartPoints = new ArrayList<>();
            for (PeriodRevenueItem item : chronological) {
                chartPoints.add(new ChartPoint(
                        item.periodKey,
                        shortLabel(item.periodKey, item.periodDisplay),
                        item.periodDisplay != null ? item.periodDisplay : item.periodKey,
                        item.totalRevenue,
                        item.netRevenue,
                        item.transactionCount));
            }
            chartRevenue.setPoints(chartPoints);
        }

        LayoutInflater inflater = LayoutInflater.from(requireContext());
        containerRevPeriods.removeAllViews();
        for (int i = 0; i < periodItems.size(); i++) {
            PeriodRevenueItem item = periodItems.get(i);
            View row = inflater.inflate(R.layout.item_period_revenue, containerRevPeriods, false);
            ((TextView) row.findViewById(R.id.tvPeriodTitle)).setText(
                    item.periodDisplay != null ? item.periodDisplay : item.periodKey);
            String fy = (item.indianFinancialYear != null && !"-".equals(item.indianFinancialYear))
                    ? item.indianFinancialYear + " · "
                    : "";
            ((TextView) row.findViewById(R.id.tvPeriodMeta)).setText(
                    fy + IndianFormatters.formatIndianInteger(item.transactionCount) + " payments");
            ((TextView) row.findViewById(R.id.tvPeriodNet)).setText(
                    item.netRevenueFormatted != null ? item.netRevenueFormatted : IndianFormatters.formatInr(item.netRevenue));
            ((TextView) row.findViewById(R.id.tvPeriodGross)).setText(
                    "Gross " + (item.totalRevenueFormatted != null
                            ? item.totalRevenueFormatted : IndianFormatters.formatInr(item.totalRevenue)));
            if (i == periodItems.size() - 1) {
                row.findViewById(R.id.rowDivider).setVisibility(View.GONE);
            }
            containerRevPeriods.addView(row);
        }

        List<LocationRevenueItem> locations = dto.locationBreakdown != null
                ? dto.locationBreakdown : Collections.emptyList();
        containerRevLocations.removeAllViews();
        for (int i = 0; i < locations.size(); i++) {
            LocationRevenueItem loc = locations.get(i);
            View row = inflater.inflate(R.layout.item_location_revenue, containerRevLocations, false);
            ((TextView) row.findViewById(R.id.tvLocName)).setText(loc.locationName);
            ((TextView) row.findViewById(R.id.tvLocMeta)).setText(
                    loc.city + " · " + loc.locationCode + " · "
                            + IndianFormatters.formatIndianInteger(loc.transactionCount) + " txns");
            ((TextView) row.findViewById(R.id.tvLocNet)).setText(
                    loc.netRevenueFormatted != null ? loc.netRevenueFormatted : IndianFormatters.formatInr(loc.netRevenue));
            ((TextView) row.findViewById(R.id.tvLocGrossRefund)).setText(
                    "Refunds " + (loc.totalRefundsFormatted != null
                            ? loc.totalRefundsFormatted : IndianFormatters.formatInr(loc.totalRefunds)));
            if (i == locations.size() - 1) {
                row.findViewById(R.id.rowDivider).setVisibility(View.GONE);
            }
            containerRevLocations.addView(row);
        }
    }

    private String shortLabel(String key, String display) {
        if (key != null && key.length() == 10 && key.charAt(4) == '-') {
            return key.substring(8, 10) + "/" + key.substring(5, 7);
        }
        if (display != null && display.length() >= 3) {
            return display.substring(0, 3);
        }
        return key != null ? key : "";
    }
}
