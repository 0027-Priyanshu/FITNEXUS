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
import com.example.fitnexus.model.MembershipReportDto;
import com.example.fitnexus.model.MembershipReportDto.LocationMembershipItem;
import com.example.fitnexus.ui.chart.HorizontalRatioBarView;
import com.example.fitnexus.ui.chart.HorizontalRatioBarView.Segment;
import com.example.fitnexus.ui.common.UiStateHelper;
import com.example.fitnexus.util.IndianFormatters;
import com.example.fitnexus.viewmodel.FitnexusViewModel;
import com.google.android.material.snackbar.Snackbar;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class MembershipsFragment extends Fragment {

    private FitnexusViewModel viewModel;
    private SwipeRefreshLayout swipeRefresh;
    private View stateOverlay;
    private View contentContainer;

    private TextView tvMemSyncLabel;
    private TextView tvMemMrr;
    private TextView tvMemMrrCompact;
    private TextView tvMemChurn;
    private TextView tvMemChurnDenom;
    private HorizontalRatioBarView barMembershipStatus;
    private TextView tvMemActive;
    private TextView tvMemExpired;
    private TextView tvMemPaused;
    private TextView tvMemNewRegs;
    private TextView tvMemRenewals;
    private TextView tvMemCancels;
    private TextView tvMemNetChange;
    private TextView tvMemFormula;
    private LinearLayout containerMemLocations;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_memberships, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(requireActivity()).get(FitnexusViewModel.class);

        swipeRefresh = view.findViewById(R.id.swipeRefresh);
        swipeRefresh.setColorSchemeResources(R.color.emerald_primary);
        stateOverlay = view.findViewById(R.id.stateOverlay);
        contentContainer = view.findViewById(R.id.contentContainer);

        tvMemSyncLabel = view.findViewById(R.id.tvMemSyncLabel);
        tvMemMrr = view.findViewById(R.id.tvMemMrr);
        tvMemMrrCompact = view.findViewById(R.id.tvMemMrrCompact);
        tvMemChurn = view.findViewById(R.id.tvMemChurn);
        tvMemChurnDenom = view.findViewById(R.id.tvMemChurnDenom);
        barMembershipStatus = view.findViewById(R.id.barMembershipStatus);
        tvMemActive = view.findViewById(R.id.tvMemActive);
        tvMemExpired = view.findViewById(R.id.tvMemExpired);
        tvMemPaused = view.findViewById(R.id.tvMemPaused);
        tvMemNewRegs = view.findViewById(R.id.tvMemNewRegs);
        tvMemRenewals = view.findViewById(R.id.tvMemRenewals);
        tvMemCancels = view.findViewById(R.id.tvMemCancels);
        tvMemNetChange = view.findViewById(R.id.tvMemNetChange);
        tvMemFormula = view.findViewById(R.id.tvMemFormula);
        containerMemLocations = view.findViewById(R.id.containerMemLocations);

        swipeRefresh.setOnRefreshListener(() -> viewModel.refreshMemberships());

        viewModel.getMembershipState().observe(getViewLifecycleOwner(), state -> {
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
                        () -> viewModel.refreshMemberships(),
                        () -> UiStateHelper.showServerUrlDialog(requireContext(), viewModel));
                return;
            }
            if (state.data != null) {
                if (state.data.locationBreakdown == null || state.data.locationBreakdown.isEmpty()) {
                    UiStateHelper.showEmpty(
                            stateOverlay,
                            contentContainer,
                            "No membership metrics available for "
                                    + state.data.startDateIst + " – " + state.data.endDateIst,
                            () -> viewModel.refreshMemberships());
                } else {
                    UiStateHelper.showContent(stateOverlay, contentContainer);
                    bindMemberships(state.data);
                }
                if (state.errorMessage != null) {
                    Snackbar.make(view, state.errorMessage, Snackbar.LENGTH_LONG)
                            .setAction(R.string.action_retry, v -> viewModel.refreshMemberships())
                            .show();
                }
            }
        });

        if (viewModel.getMembershipState().getValue() == null) {
            viewModel.refreshMemberships();
        }
    }

    private void bindMemberships(MembershipReportDto dto) {
        tvMemSyncLabel.setText(dto.lastSyncedAtIst != null ? "Synced " + dto.lastSyncedAtIst : "");
        tvMemMrr.setText(dto.monthlyRecurringValueFormatted != null
                ? dto.monthlyRecurringValueFormatted
                : IndianFormatters.formatInr(dto.monthlyRecurringValueInr));
        tvMemMrrCompact.setText(IndianFormatters.formatInrCompact(dto.monthlyRecurringValueInr) + " / month");

        tvMemChurn.setText(IndianFormatters.formatPercentage(dto.churnRate));
        tvMemChurnDenom.setText("Base: " + IndianFormatters.formatIndianInteger(dto.churnDenominator)
                + " · Exp: " + IndianFormatters.formatIndianInteger(dto.expirationsInPeriod));

        barMembershipStatus.setSegments(Arrays.asList(
                new Segment(dto.activeMemberships, ContextCompat.getColor(requireContext(), R.color.emerald_primary)),
                new Segment(dto.expiredMemberships, ContextCompat.getColor(requireContext(), R.color.status_error)),
                new Segment(dto.pausedMemberships, ContextCompat.getColor(requireContext(), R.color.status_warning))
        ));

        tvMemActive.setText(IndianFormatters.formatIndianInteger(dto.activeMemberships));
        tvMemExpired.setText(IndianFormatters.formatIndianInteger(dto.expiredMemberships));
        tvMemPaused.setText(IndianFormatters.formatIndianInteger(dto.pausedMemberships));

        tvMemNewRegs.setText(IndianFormatters.formatIndianInteger(dto.newRegistrations));
        tvMemRenewals.setText(IndianFormatters.formatIndianInteger(dto.renewals));
        tvMemCancels.setText(IndianFormatters.formatIndianInteger(dto.cancellations));
        tvMemNetChange.setText(IndianFormatters.formatSignedIndianInteger(dto.netMemberChange));
        tvMemNetChange.setTextColor(ContextCompat.getColor(requireContext(),
                dto.netMemberChange >= 0 ? R.color.emerald_primary : R.color.status_error));

        tvMemFormula.setText(dto.churnFormula != null ? "Churn formula: " + dto.churnFormula : "");

        List<LocationMembershipItem> items = dto.locationBreakdown != null
                ? dto.locationBreakdown : Collections.emptyList();
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        containerMemLocations.removeAllViews();
        for (int i = 0; i < items.size(); i++) {
            LocationMembershipItem loc = items.get(i);
            View row = inflater.inflate(R.layout.item_location_membership, containerMemLocations, false);
            ((TextView) row.findViewById(R.id.tvMemLocName)).setText(
                    loc.locationName + " (" + loc.city + ")");
            ((TextView) row.findViewById(R.id.tvMemLocCounts)).setText(
                    "Active " + IndianFormatters.formatIndianInteger(loc.activeMemberships)
                            + " · New " + IndianFormatters.formatIndianInteger(loc.newRegistrations)
                            + " · Renew " + IndianFormatters.formatIndianInteger(loc.renewals)
                            + " · Cancel " + IndianFormatters.formatIndianInteger(loc.cancellations));
            ((TextView) row.findViewById(R.id.tvMemLocMrr)).setText(
                    loc.monthlyRecurringValueFormatted != null
                            ? loc.monthlyRecurringValueFormatted
                            : IndianFormatters.formatInr(loc.monthlyRecurringValueInr));
            ((TextView) row.findViewById(R.id.tvMemLocChurn)).setText(
                    "Churn " + IndianFormatters.formatPercentage(loc.churnRate));
            if (i == items.size() - 1) {
                row.findViewById(R.id.rowDivider).setVisibility(View.GONE);
            }
            containerMemLocations.addView(row);
        }
    }
}
