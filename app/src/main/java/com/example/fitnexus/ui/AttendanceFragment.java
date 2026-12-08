package com.example.fitnexus.ui;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import com.example.fitnexus.R;
import com.example.fitnexus.model.AttendanceReportDto;
import com.example.fitnexus.model.AttendanceReportDto.ClassAttendanceItem;
import com.example.fitnexus.model.AttendanceReportDto.LocationAttendanceItem;
import com.example.fitnexus.ui.chart.HorizontalRatioBarView;
import com.example.fitnexus.ui.chart.HorizontalRatioBarView.Segment;
import com.example.fitnexus.ui.common.UiStateHelper;
import com.example.fitnexus.util.IndianFormatters;
import com.example.fitnexus.viewmodel.FitnexusViewModel;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.snackbar.Snackbar;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class AttendanceFragment extends Fragment {

    private FitnexusViewModel viewModel;
    private SwipeRefreshLayout swipeRefresh;
    private View stateOverlay;
    private View contentContainer;
    private ChipGroup chipGroupAttCategory;
    private boolean updatingCategoryChip = false;

    private TextView tvAttUtilization;
    private TextView tvAttCapRatio;
    private TextView tvAttConversion;
    private TextView tvAttSessions;
    private TextView tvAttTotalBookings;
    private HorizontalRatioBarView barAttFunnel;
    private TextView tvAttActual;
    private TextView tvAttCancelled;
    private TextView tvAttNoShows;
    private TextView tvAttPending;
    private TextView tvAttFormula;
    private LinearLayout containerAttLocations;
    private TextView tvAttClassesHeader;
    private LinearLayout containerAttClasses;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_attendance, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(requireActivity()).get(FitnexusViewModel.class);

        swipeRefresh = view.findViewById(R.id.swipeRefresh);
        swipeRefresh.setColorSchemeResources(R.color.emerald_primary);
        stateOverlay = view.findViewById(R.id.stateOverlay);
        contentContainer = view.findViewById(R.id.contentContainer);
        chipGroupAttCategory = view.findViewById(R.id.chipGroupAttCategory);

        tvAttUtilization = view.findViewById(R.id.tvAttUtilization);
        tvAttCapRatio = view.findViewById(R.id.tvAttCapRatio);
        tvAttConversion = view.findViewById(R.id.tvAttConversion);
        tvAttSessions = view.findViewById(R.id.tvAttSessions);
        tvAttTotalBookings = view.findViewById(R.id.tvAttTotalBookings);
        barAttFunnel = view.findViewById(R.id.barAttFunnel);
        tvAttActual = view.findViewById(R.id.tvAttActual);
        tvAttCancelled = view.findViewById(R.id.tvAttCancelled);
        tvAttNoShows = view.findViewById(R.id.tvAttNoShows);
        tvAttPending = view.findViewById(R.id.tvAttPending);
        tvAttFormula = view.findViewById(R.id.tvAttFormula);
        containerAttLocations = view.findViewById(R.id.containerAttLocations);
        tvAttClassesHeader = view.findViewById(R.id.tvAttClassesHeader);
        containerAttClasses = view.findViewById(R.id.containerAttClasses);

        swipeRefresh.setOnRefreshListener(() -> viewModel.refreshAttendance());

        chipGroupAttCategory.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (updatingCategoryChip || checkedIds.isEmpty()) {
                return;
            }
            int id = checkedIds.get(0);
            if (id == R.id.chipCatGym) {
                viewModel.setAttendanceCategory("GYM");
            } else if (id == R.id.chipCatYoga) {
                viewModel.setAttendanceCategory("YOGA");
            } else {
                viewModel.setAttendanceCategory(null);
            }
        });

        viewModel.getAttendanceCategory().observe(getViewLifecycleOwner(), cat -> {
            updatingCategoryChip = true;
            int target = R.id.chipCatAll;
            if ("GYM".equals(cat)) {
                target = R.id.chipCatGym;
            } else if ("YOGA".equals(cat)) {
                target = R.id.chipCatYoga;
            }
            Chip chip = view.findViewById(target);
            if (chip != null && !chip.isChecked()) {
                chip.setChecked(true);
            }
            updatingCategoryChip = false;
        });

        viewModel.getAttendanceState().observe(getViewLifecycleOwner(), state -> {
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
                        () -> viewModel.refreshAttendance(),
                        () -> UiStateHelper.showServerUrlDialog(requireContext(), viewModel));
                return;
            }
            if (state.data != null) {
                if (state.data.totalSessions == 0 && state.data.totalBookings == 0) {
                    UiStateHelper.showEmpty(
                            stateOverlay,
                            contentContainer,
                            "No scheduled sessions or attendance records in "
                                    + state.data.startDateIst + " – " + state.data.endDateIst,
                            () -> viewModel.refreshAttendance());
                } else {
                    UiStateHelper.showContent(stateOverlay, contentContainer);
                    bindAttendance(state.data);
                }
                if (state.errorMessage != null) {
                    Snackbar.make(view, state.errorMessage, Snackbar.LENGTH_LONG)
                            .setAction(R.string.action_retry, v -> viewModel.refreshAttendance())
                            .show();
                }
            }
        });

        if (viewModel.getAttendanceState().getValue() == null) {
            viewModel.refreshAttendance();
        }
    }

    private void bindAttendance(AttendanceReportDto dto) {
        tvAttUtilization.setText(IndianFormatters.formatPercentage(dto.classUtilizationPercentage));
        tvAttCapRatio.setText(
                IndianFormatters.formatIndianInteger(dto.actualAttendance) + " / "
                        + IndianFormatters.formatIndianInteger(dto.totalScheduledCapacity) + " capacity");
        tvAttConversion.setText(IndianFormatters.formatPercentage(dto.bookingAttendanceConversionPercentage));
        tvAttSessions.setText(IndianFormatters.formatIndianInteger(dto.totalSessions) + " sessions");

        tvAttTotalBookings.setText(IndianFormatters.formatIndianInteger(dto.totalBookings) + " bookings");
        barAttFunnel.setSegments(Arrays.asList(
                new Segment(dto.actualAttendance, ContextCompat.getColor(requireContext(), R.color.emerald_primary)),
                new Segment(dto.cancellations, ContextCompat.getColor(requireContext(), R.color.status_warning)),
                new Segment(dto.noShows, ContextCompat.getColor(requireContext(), R.color.status_error)),
                new Segment(dto.pendingBookings, ContextCompat.getColor(requireContext(), R.color.status_info))
        ));

        tvAttActual.setText(IndianFormatters.formatIndianInteger(dto.actualAttendance));
        tvAttCancelled.setText(IndianFormatters.formatIndianInteger(dto.cancellations));
        tvAttNoShows.setText(IndianFormatters.formatIndianInteger(dto.noShows));
        tvAttPending.setText(IndianFormatters.formatIndianInteger(dto.pendingBookings));

        String syncSuffix = dto.lastSyncedAtIst != null ? " · Synced " + dto.lastSyncedAtIst : "";
        tvAttFormula.setText((dto.utilizationFormula != null ? dto.utilizationFormula : "") + syncSuffix);

        LayoutInflater inflater = LayoutInflater.from(requireContext());

        List<LocationAttendanceItem> locations = dto.locationBreakdown != null
                ? dto.locationBreakdown : Collections.emptyList();
        containerAttLocations.removeAllViews();
        for (int i = 0; i < locations.size(); i++) {
            LocationAttendanceItem loc = locations.get(i);
            View row = inflater.inflate(R.layout.item_attendance_row, containerAttLocations, false);
            ((TextView) row.findViewById(R.id.tvAttTitle)).setText(loc.locationName);
            ((TextView) row.findViewById(R.id.tvAttSubtitle)).setText(
                    loc.city + " · " + loc.locationCode + " · "
                            + IndianFormatters.formatIndianInteger(loc.totalSessions) + " sessions");
            ((TextView) row.findViewById(R.id.tvAttBadge)).setText(
                    IndianFormatters.formatPercentage(loc.classUtilizationPercentage));
            ((TextView) row.findViewById(R.id.tvAttMetrics)).setText(
                    "Attended " + IndianFormatters.formatIndianInteger(loc.actualAttendance)
                            + " / " + IndianFormatters.formatIndianInteger(loc.totalScheduledCapacity)
                            + " · Booked " + IndianFormatters.formatIndianInteger(loc.totalBookings)
                            + " · No-show " + IndianFormatters.formatIndianInteger(loc.noShows));
            ProgressBar pb = row.findViewById(R.id.progressAttUtil);
            pb.setProgress(loc.classUtilizationPercentage != null
                    ? Math.min(100, Math.round(loc.classUtilizationPercentage.floatValue())) : 0);
            if (i == locations.size() - 1) {
                row.findViewById(R.id.rowDivider).setVisibility(View.GONE);
            }
            containerAttLocations.addView(row);
        }

        List<ClassAttendanceItem> classes = dto.classBreakdown != null
                ? dto.classBreakdown : Collections.emptyList();
        int maxClasses = Math.min(classes.size(), 20);
        tvAttClassesHeader.setText(classes.size() > maxClasses
                ? "Top " + maxClasses + " Classes (of " + classes.size() + ")"
                : "Class Breakdown (" + classes.size() + ")");

        containerAttClasses.removeAllViews();
        for (int i = 0; i < maxClasses; i++) {
            ClassAttendanceItem cls = classes.get(i);
            View row = inflater.inflate(R.layout.item_attendance_row, containerAttClasses, false);
            ((TextView) row.findViewById(R.id.tvAttTitle)).setText(
                    cls.classTitle + " (" + cls.category + ")");
            ((TextView) row.findViewById(R.id.tvAttSubtitle)).setText(
                    cls.locationName + " · " + cls.discipline + " · "
                            + IndianFormatters.formatIndianInteger(cls.totalSessions) + " sessions");
            TextView badge = row.findViewById(R.id.tvAttBadge);
            badge.setText(IndianFormatters.formatPercentage(cls.classUtilizationPercentage));
            if ("YOGA".equalsIgnoreCase(cls.category)) {
                badge.setTextColor(ContextCompat.getColor(requireContext(), R.color.status_info));
            }
            ((TextView) row.findViewById(R.id.tvAttMetrics)).setText(
                    "Attended " + IndianFormatters.formatIndianInteger(cls.actualAttendance)
                            + " / " + IndianFormatters.formatIndianInteger(cls.totalScheduledCapacity)
                            + " · Cancels " + IndianFormatters.formatIndianInteger(cls.cancellations)
                            + " · No-show " + IndianFormatters.formatIndianInteger(cls.noShows));
            ProgressBar pb = row.findViewById(R.id.progressAttUtil);
            pb.setProgress(cls.classUtilizationPercentage != null
                    ? Math.min(100, Math.round(cls.classUtilizationPercentage.floatValue())) : 0);
            if (i == maxClasses - 1) {
                row.findViewById(R.id.rowDivider).setVisibility(View.GONE);
            }
            containerAttClasses.addView(row);
        }
    }
}
