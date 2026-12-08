package com.example.fitnexus;

import android.os.Bundle;
import android.view.View;
import android.widget.ImageButton;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.util.Pair;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentTransaction;
import androidx.lifecycle.ViewModelProvider;
import com.example.fitnexus.model.LocationDto;
import com.example.fitnexus.ui.AttendanceFragment;
import com.example.fitnexus.ui.DashboardFragment;
import com.example.fitnexus.ui.MembershipsFragment;
import com.example.fitnexus.ui.RevenueFragment;
import com.example.fitnexus.ui.SyncStatusFragment;
import com.example.fitnexus.ui.common.UiStateHelper;
import com.example.fitnexus.util.IndianFormatters;
import com.example.fitnexus.viewmodel.FitnexusViewModel;
import com.example.fitnexus.viewmodel.FitnexusViewModel.DatePreset;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.datepicker.MaterialDatePicker;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends AppCompatActivity {

    private static final String STATE_SELECTED_NAV = "selected_nav_id";

    private FitnexusViewModel viewModel;
    private BottomNavigationView bottomNav;
    private View globalFilterBar;
    private TextView tvGlobalDateRange;
    private TextView tvGlobalLocation;

    private int currentNavId = R.id.nav_dashboard;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.enableEdgeToEdge(getWindow());
        setContentView(R.layout.activity_main);

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main), (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        viewModel = new ViewModelProvider(this).get(FitnexusViewModel.class);

        globalFilterBar = findViewById(R.id.globalFilterBar);
        tvGlobalDateRange = findViewById(R.id.tvGlobalDateRange);
        tvGlobalLocation = findViewById(R.id.tvGlobalLocation);
        bottomNav = findViewById(R.id.bottomNavigation);

        ImageButton btnTopRefresh = findViewById(R.id.btnTopRefresh);
        ImageButton btnTopSettings = findViewById(R.id.btnTopSettings);
        View cardDateFilter = findViewById(R.id.cardDateFilter);
        View cardLocationFilter = findViewById(R.id.cardLocationFilter);

        btnTopRefresh.setOnClickListener(v -> refreshCurrentTab());
        btnTopSettings.setOnClickListener(v -> UiStateHelper.showServerUrlDialog(this, viewModel));
        cardDateFilter.setOnClickListener(v -> showDatePresetDialog());
        cardLocationFilter.setOnClickListener(v -> showLocationSelectorDialog());

        viewModel.getFilterState().observe(this, fs -> {
            if (fs != null) {
                tvGlobalDateRange.setText(
                        IndianFormatters.formatDateRangeIst(fs.startDate, fs.endDate)
                                + " · " + fs.preset.shortLabel);
                tvGlobalLocation.setText(fs.locationLabel);
            }
        });

        if (savedInstanceState != null) {
            currentNavId = savedInstanceState.getInt(STATE_SELECTED_NAV, R.id.nav_dashboard);
        }
        bottomNav.getMenu().findItem(currentNavId).setChecked(true);
        showTab(currentNavId);

        bottomNav.setOnItemSelectedListener(item -> {
            int itemId = item.getItemId();
            showTab(itemId);
            return true;
        });

        viewModel.loadInitialDataIfNeeded();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_SELECTED_NAV, currentNavId);
    }

    public void navigateToTab(int navItemId) {
        if (bottomNav != null) {
            bottomNav.setSelectedItemId(navItemId);
        }
    }

    public void openCustomDateRangePicker() {
        FitnexusViewModel.FilterState fs = viewModel.getFilterState().getValue();
        MaterialDatePicker.Builder<Pair<Long, Long>> builder =
                MaterialDatePicker.Builder.dateRangePicker()
                        .setTitleText("Select Reporting Range (IST)");
        if (fs != null) {
            long startMs = fs.startDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
            long endMs = fs.endDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
            builder.setSelection(new Pair<>(startMs, endMs));
        }
        MaterialDatePicker<Pair<Long, Long>> picker = builder.build();
        picker.addOnPositiveButtonClickListener(selection -> {
            if (selection != null && selection.first != null && selection.second != null) {
                LocalDate start = Instant.ofEpochMilli(selection.first).atZone(ZoneOffset.UTC).toLocalDate();
                LocalDate end = Instant.ofEpochMilli(selection.second).atZone(ZoneOffset.UTC).toLocalDate();
                viewModel.applyCustomDateRange(start, end);
            }
        });
        picker.show(getSupportFragmentManager(), "fitnexus_date_range_picker");
    }

    private void showDatePresetDialog() {
        String[] options = new String[]{
                "Last 7 Days",
                "Last 30 Days",
                "Last 90 Days",
                "Last 6 Months (Full Seeded History)",
                "Custom Date Range…"
        };
        new MaterialAlertDialogBuilder(this)
                .setTitle("Reporting Period (Asia/Kolkata)")
                .setItems(options, (dialog, which) -> {
                    switch (which) {
                        case 0:
                            viewModel.applyDatePreset(DatePreset.LAST_7_DAYS);
                            break;
                        case 1:
                            viewModel.applyDatePreset(DatePreset.LAST_30_DAYS);
                            break;
                        case 2:
                            viewModel.applyDatePreset(DatePreset.LAST_90_DAYS);
                            break;
                        case 3:
                            viewModel.applyDatePreset(DatePreset.LAST_6_MONTHS);
                            break;
                        case 4:
                            openCustomDateRangePicker();
                            break;
                        default:
                            break;
                    }
                })
                .show();
    }

    private void showLocationSelectorDialog() {
        List<LocationDto> locs = viewModel.getLocations().getValue();
        List<String> labels = new ArrayList<>();
        List<Long> ids = new ArrayList<>();
        labels.add("All Locations");
        ids.add(null);

        if (locs != null) {
            for (LocationDto loc : locs) {
                labels.add(loc.getDisplayLabel() + " · " + loc.studioType);
                ids.add(loc.id);
            }
        }

        if (labels.size() == 1) {
            viewModel.loadLocations();
        }

        new MaterialAlertDialogBuilder(this)
                .setTitle("Filter by Studio Location")
                .setItems(labels.toArray(new String[0]), (dialog, which) -> {
                    Long id = ids.get(which);
                    String display = which == 0
                            ? "All Locations"
                            : (locs != null && which - 1 < locs.size()
                            ? locs.get(which - 1).name
                            : labels.get(which));
                    viewModel.applyLocationFilter(id, display);
                })
                .show();
    }

    private void refreshCurrentTab() {
        viewModel.loadLocations();
        if (currentNavId == R.id.nav_dashboard) {
            viewModel.refreshDashboard();
        } else if (currentNavId == R.id.nav_revenue) {
            viewModel.refreshRevenue();
        } else if (currentNavId == R.id.nav_memberships) {
            viewModel.refreshMemberships();
        } else if (currentNavId == R.id.nav_attendance) {
            viewModel.refreshAttendance();
        } else if (currentNavId == R.id.nav_sync) {
            viewModel.refreshSyncStatus();
        }
    }

    private void showTab(int itemId) {
        currentNavId = itemId;
        globalFilterBar.setVisibility(itemId == R.id.nav_sync ? View.GONE : View.VISIBLE);

        String tag = "tab_" + itemId;
        FragmentManager fm = getSupportFragmentManager();
        FragmentTransaction tx = fm.beginTransaction();

        for (Fragment existing : fm.getFragments()) {
            if (existing != null && existing.isAdded() && !tag.equals(existing.getTag())) {
                tx.hide(existing);
            }
        }

        Fragment target = fm.findFragmentByTag(tag);
        if (target == null) {
            target = createFragmentForTab(itemId);
            tx.add(R.id.fragmentContainer, target, tag);
        } else {
            tx.show(target);
        }
        tx.commit();
    }

    private Fragment createFragmentForTab(int itemId) {
        if (itemId == R.id.nav_revenue) {
            return new RevenueFragment();
        }
        if (itemId == R.id.nav_memberships) {
            return new MembershipsFragment();
        }
        if (itemId == R.id.nav_attendance) {
            return new AttendanceFragment();
        }
        if (itemId == R.id.nav_sync) {
            return new SyncStatusFragment();
        }
        return new DashboardFragment();
    }
}
