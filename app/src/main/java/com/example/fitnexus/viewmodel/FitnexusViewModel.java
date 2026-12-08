package com.example.fitnexus.viewmodel;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import com.example.fitnexus.data.DashboardSummaryBundle;
import com.example.fitnexus.data.FitnexusRepository;
import com.example.fitnexus.data.FitnexusRepository.SyncAndConsistencyBundle;
import com.example.fitnexus.data.Result;
import com.example.fitnexus.model.AttendanceReportDto;
import com.example.fitnexus.model.ConsistencyModels.ConsistencyReportDto;
import com.example.fitnexus.model.LocationDto;
import com.example.fitnexus.model.MembershipReportDto;
import com.example.fitnexus.model.RevenueReportDto;
import com.example.fitnexus.model.SyncModels.SyncExecutionReportDto;
import com.example.fitnexus.network.ServerConfigStore;
import com.example.fitnexus.util.IndianFormatters;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;

/**
 * Shared Activity-scoped ViewModel managing FITNEXUS filter state, network fetches,
 * ETL sync triggers, consistency checks, and UI state across all 5 BI tabs.
 */
public class FitnexusViewModel extends AndroidViewModel {

    public enum DatePreset {
        LAST_7_DAYS("7D"),
        LAST_30_DAYS("30D"),
        LAST_90_DAYS("90D"),
        LAST_6_MONTHS("6M"),
        CUSTOM("Custom");

        public final String shortLabel;

        DatePreset(String shortLabel) {
            this.shortLabel = shortLabel;
        }
    }

    public static final class FilterState {
        public final LocalDate startDate;
        public final LocalDate endDate;
        public final DatePreset preset;
        public final Long locationId;
        public final String locationLabel;

        public FilterState(
                LocalDate startDate,
                LocalDate endDate,
                DatePreset preset,
                Long locationId,
                String locationLabel) {
            this.startDate = startDate;
            this.endDate = endDate;
            this.preset = preset;
            this.locationId = locationId;
            this.locationLabel = locationLabel;
        }

        public String getIsoStart() {
            return IndianFormatters.formatIsoDate(startDate);
        }

        public String getIsoEnd() {
            return IndianFormatters.formatIsoDate(endDate);
        }

        public String getRecommendedRevenueGroupBy() {
            long days = ChronoUnit.DAYS.between(startDate, endDate);
            return days > 45 ? "MONTH" : "DAY";
        }
    }

    public static final class UiState<T> {
        public final boolean loading;
        public final T data;
        public final Result.ErrorType errorType;
        public final String errorCode;
        public final String errorMessage;

        private UiState(boolean loading, T data, Result.ErrorType errorType, String errorCode, String errorMessage) {
            this.loading = loading;
            this.data = data;
            this.errorType = errorType;
            this.errorCode = errorCode;
            this.errorMessage = errorMessage;
        }

        public static <T> UiState<T> loading(T existingData) {
            return new UiState<>(true, existingData, Result.ErrorType.NONE, null, null);
        }

        public static <T> UiState<T> success(T data) {
            return new UiState<>(false, data, Result.ErrorType.NONE, null, null);
        }

        public static <T> UiState<T> error(Result<?> result, T existingData) {
            return new UiState<>(false, existingData, result.getErrorType(),
                    result.getErrorCode(), result.getMessage());
        }
    }

    private final ServerConfigStore serverConfigStore;
    private final FitnexusRepository repository;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private final MutableLiveData<FilterState> filterState = new MutableLiveData<>();
    private final MutableLiveData<List<LocationDto>> locations = new MutableLiveData<>(Collections.emptyList());
    private final MutableLiveData<String> serverBaseUrl = new MutableLiveData<>();

    private final MutableLiveData<UiState<DashboardSummaryBundle>> dashboardState = new MutableLiveData<>();
    private final MutableLiveData<UiState<RevenueReportDto>> revenueState = new MutableLiveData<>();
    private final MutableLiveData<String> revenueGroupBy = new MutableLiveData<>("MONTH");
    private final MutableLiveData<UiState<MembershipReportDto>> membershipState = new MutableLiveData<>();
    private final MutableLiveData<UiState<AttendanceReportDto>> attendanceState = new MutableLiveData<>();
    private final MutableLiveData<String> attendanceCategory = new MutableLiveData<>(null);

    private final MutableLiveData<UiState<SyncAndConsistencyBundle>> syncState = new MutableLiveData<>();
    private final MutableLiveData<Boolean> actionInProgress = new MutableLiveData<>(false);
    private final MutableLiveData<Result<SyncExecutionReportDto>> lastSyncExecution = new MutableLiveData<>();
    private final MutableLiveData<Result<ConsistencyReportDto>> lastConsistencyCheck = new MutableLiveData<>();

    public FitnexusViewModel(@NonNull Application application) {
        super(application);
        this.serverConfigStore = new ServerConfigStore(application);
        String baseUrl = serverConfigStore.getBaseUrl();
        this.repository = new FitnexusRepository(baseUrl);
        this.serverBaseUrl.setValue(baseUrl);

        LocalDate today = IndianFormatters.todayIst();
        this.filterState.setValue(new FilterState(
                today.minusMonths(6),
                today,
                DatePreset.LAST_6_MONTHS,
                null,
                "All Locations"
        ));
    }

    public void loadInitialDataIfNeeded() {
        List<LocationDto> currentLocs = locations.getValue();
        if (currentLocs == null || currentLocs.isEmpty()) {
            loadLocations();
        }
        if (dashboardState.getValue() == null) {
            refreshDashboard();
        }
    }

    public LiveData<FilterState> getFilterState() {
        return filterState;
    }

    public LiveData<List<LocationDto>> getLocations() {
        return locations;
    }

    public LiveData<String> getServerBaseUrl() {
        return serverBaseUrl;
    }

    public String getDefaultServerBaseUrl() {
        return serverConfigStore.getDefaultBaseUrl();
    }

    public LiveData<UiState<DashboardSummaryBundle>> getDashboardState() {
        return dashboardState;
    }

    public LiveData<UiState<RevenueReportDto>> getRevenueState() {
        return revenueState;
    }

    public LiveData<String> getRevenueGroupBy() {
        return revenueGroupBy;
    }

    public LiveData<UiState<MembershipReportDto>> getMembershipState() {
        return membershipState;
    }

    public LiveData<UiState<AttendanceReportDto>> getAttendanceState() {
        return attendanceState;
    }

    public LiveData<String> getAttendanceCategory() {
        return attendanceCategory;
    }

    public LiveData<UiState<SyncAndConsistencyBundle>> getSyncState() {
        return syncState;
    }

    public LiveData<Boolean> getActionInProgress() {
        return actionInProgress;
    }

    public LiveData<Result<SyncExecutionReportDto>> getLastSyncExecution() {
        return lastSyncExecution;
    }

    public LiveData<Result<ConsistencyReportDto>> getLastConsistencyCheck() {
        return lastConsistencyCheck;
    }

    public void loadLocations() {
        repository.fetchLocations(result -> {
            if (result.isSuccess()) {
                locations.postValue(result.getData());
            }
        });
    }

    public void applyDatePreset(DatePreset preset) {
        LocalDate end = IndianFormatters.todayIst();
        LocalDate start;
        switch (preset) {
            case LAST_7_DAYS:
                start = end.minusDays(6);
                break;
            case LAST_30_DAYS:
                start = end.minusDays(29);
                break;
            case LAST_90_DAYS:
                start = end.minusDays(89);
                break;
            case LAST_6_MONTHS:
            default:
                start = end.minusMonths(6);
                break;
        }
        FilterState current = filterState.getValue();
        Long locId = current != null ? current.locationId : null;
        String locLabel = current != null ? current.locationLabel : "All Locations";
        filterState.setValue(new FilterState(start, end, preset, locId, locLabel));
        adjustRevenueGroupByForSpan(start, end);
        refreshLoadedReports();
    }

    public void applyCustomDateRange(LocalDate start, LocalDate end) {
        if (start == null || end == null) {
            return;
        }
        FilterState current = filterState.getValue();
        Long locId = current != null ? current.locationId : null;
        String locLabel = current != null ? current.locationLabel : "All Locations";
        filterState.setValue(new FilterState(start, end, DatePreset.CUSTOM, locId, locLabel));
        adjustRevenueGroupByForSpan(start, end);
        refreshLoadedReports();
    }

    public void applyLocationFilter(Long locationId, String locationLabel) {
        FilterState current = filterState.getValue();
        if (current == null) {
            return;
        }
        filterState.setValue(new FilterState(
                current.startDate,
                current.endDate,
                current.preset,
                locationId,
                locationLabel != null ? locationLabel : "All Locations"
        ));
        refreshLoadedReports();
    }

    private void adjustRevenueGroupByForSpan(LocalDate start, LocalDate end) {
        String currentGroup = revenueGroupBy.getValue();
        if (!"LOCATION".equals(currentGroup)) {
            long days = ChronoUnit.DAYS.between(start, end);
            revenueGroupBy.setValue(days > 45 ? "MONTH" : "DAY");
        }
    }

    public void setRevenueGroupBy(String groupBy) {
        revenueGroupBy.setValue(groupBy);
        refreshRevenue();
    }

    public void setAttendanceCategory(String category) {
        attendanceCategory.setValue(category);
        refreshAttendance();
    }

    public void updateServerBaseUrl(String newUrl) {
        serverConfigStore.setBaseUrl(newUrl);
        String normalized = serverConfigStore.getBaseUrl();
        repository.updateBaseUrl(normalized);
        serverBaseUrl.setValue(normalized);
        loadLocations();
        refreshAll();
    }

    public void resetServerBaseUrl() {
        serverConfigStore.resetToDefault();
        String normalized = serverConfigStore.getBaseUrl();
        repository.updateBaseUrl(normalized);
        serverBaseUrl.setValue(normalized);
        loadLocations();
        refreshAll();
    }

    public void refreshAll() {
        refreshDashboard();
        if (revenueState.getValue() != null) {
            refreshRevenue();
        }
        if (membershipState.getValue() != null) {
            refreshMemberships();
        }
        if (attendanceState.getValue() != null) {
            refreshAttendance();
        }
        if (syncState.getValue() != null) {
            refreshSyncStatus();
        }
    }

    public void refreshLoadedReports() {
        refreshDashboard();
        if (revenueState.getValue() != null) {
            refreshRevenue();
        }
        if (membershipState.getValue() != null) {
            refreshMemberships();
        }
        if (attendanceState.getValue() != null) {
            refreshAttendance();
        }
    }

    public void refreshDashboard() {
        FilterState fs = filterState.getValue();
        if (fs == null) {
            return;
        }
        UiState<DashboardSummaryBundle> prev = dashboardState.getValue();
        dashboardState.setValue(UiState.loading(prev != null ? prev.data : null));

        repository.fetchDashboard(
                fs.getIsoStart(),
                fs.getIsoEnd(),
                fs.locationId,
                fs.getRecommendedRevenueGroupBy(),
                result -> {
                    if (result.isSuccess()) {
                        dashboardState.postValue(UiState.success(result.getData()));
                    } else {
                        dashboardState.postValue(UiState.error(result, prev != null ? prev.data : null));
                    }
                });
    }

    public void refreshRevenue() {
        FilterState fs = filterState.getValue();
        if (fs == null) {
            return;
        }
        String groupBy = revenueGroupBy.getValue() != null ? revenueGroupBy.getValue() : "MONTH";
        UiState<RevenueReportDto> prev = revenueState.getValue();
        revenueState.setValue(UiState.loading(prev != null ? prev.data : null));

        repository.fetchRevenueReport(
                fs.getIsoStart(),
                fs.getIsoEnd(),
                fs.locationId,
                groupBy,
                0,
                100,
                result -> {
                    if (result.isSuccess()) {
                        revenueState.postValue(UiState.success(result.getData()));
                    } else {
                        revenueState.postValue(UiState.error(result, prev != null ? prev.data : null));
                    }
                });
    }

    public void refreshMemberships() {
        FilterState fs = filterState.getValue();
        if (fs == null) {
            return;
        }
        UiState<MembershipReportDto> prev = membershipState.getValue();
        membershipState.setValue(UiState.loading(prev != null ? prev.data : null));

        repository.fetchMembershipReport(
                fs.getIsoStart(),
                fs.getIsoEnd(),
                fs.locationId,
                result -> {
                    if (result.isSuccess()) {
                        membershipState.postValue(UiState.success(result.getData()));
                    } else {
                        membershipState.postValue(UiState.error(result, prev != null ? prev.data : null));
                    }
                });
    }

    public void refreshAttendance() {
        FilterState fs = filterState.getValue();
        if (fs == null) {
            return;
        }
        String cat = attendanceCategory.getValue();
        UiState<AttendanceReportDto> prev = attendanceState.getValue();
        attendanceState.setValue(UiState.loading(prev != null ? prev.data : null));

        repository.fetchAttendanceReport(
                fs.getIsoStart(),
                fs.getIsoEnd(),
                fs.locationId,
                cat,
                result -> {
                    if (result.isSuccess()) {
                        attendanceState.postValue(UiState.success(result.getData()));
                    } else {
                        attendanceState.postValue(UiState.error(result, prev != null ? prev.data : null));
                    }
                });
    }

    public void refreshSyncStatus() {
        UiState<SyncAndConsistencyBundle> prev = syncState.getValue();
        syncState.setValue(UiState.loading(prev != null ? prev.data : null));

        repository.fetchSyncAndConsistency(result -> {
            if (result.isSuccess()) {
                syncState.postValue(UiState.success(result.getData()));
            } else {
                syncState.postValue(UiState.error(result, prev != null ? prev.data : null));
            }
        });
    }

    public void triggerEtlSync() {
        actionInProgress.setValue(true);
        repository.triggerSync(result -> {
            actionInProgress.postValue(false);
            lastSyncExecution.postValue(result);
            mainHandler.post(() -> {
                refreshSyncStatus();
                if (result.isSuccess()) {
                    refreshLoadedReports();
                }
            });
        });
    }

    public void runConsistencyCheck() {
        FilterState fs = filterState.getValue();
        String start = fs != null ? fs.getIsoStart() : null;
        String end = fs != null ? fs.getIsoEnd() : null;
        actionInProgress.setValue(true);
        repository.runConsistencyCheck(start, end, true, result -> {
            actionInProgress.postValue(false);
            lastConsistencyCheck.postValue(result);
            mainHandler.post(this::refreshSyncStatus);
        });
    }
}
