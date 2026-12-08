package com.example.fitnexus.data;

import com.example.fitnexus.model.ApiErrorResponse;
import com.example.fitnexus.model.ApiResponse;
import com.example.fitnexus.model.AttendanceReportDto;
import com.example.fitnexus.model.ConsistencyModels.ConsistencyHistoryEntry;
import com.example.fitnexus.model.ConsistencyModels.ConsistencyReportDto;
import com.example.fitnexus.model.LocationDto;
import com.example.fitnexus.model.MembershipReportDto;
import com.example.fitnexus.model.RevenueReportDto;
import com.example.fitnexus.model.SyncModels.SyncExecutionReportDto;
import com.example.fitnexus.model.SyncModels.SyncStatusOverviewDto;
import com.example.fitnexus.network.ApiClientFactory;
import com.example.fitnexus.network.FitnexusApiService;
import com.google.gson.Gson;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Response;

/**
 * Thread-safe repository executing FITNEXUS REST API calls off the main thread.
 */
public class FitnexusRepository {

    public interface Callback<T> {
        void onComplete(Result<T> result);
    }

    public static class SyncAndConsistencyBundle {
        public final SyncStatusOverviewDto syncStatus;
        public final List<ConsistencyHistoryEntry> consistencyHistory;

        public SyncAndConsistencyBundle(
                SyncStatusOverviewDto syncStatus,
                List<ConsistencyHistoryEntry> consistencyHistory) {
            this.syncStatus = syncStatus;
            this.consistencyHistory = consistencyHistory;
        }
    }

    private final ExecutorService executor;
    private final Gson gson;
    private volatile String currentBaseUrl;
    private volatile FitnexusApiService apiService;

    public FitnexusRepository(String initialBaseUrl) {
        this(ApiClientFactory.create(initialBaseUrl), initialBaseUrl,
                Executors.newCachedThreadPool(), ApiClientFactory.gson());
    }

    public FitnexusRepository(
            FitnexusApiService apiService,
            String baseUrl,
            ExecutorService executor,
            Gson gson) {
        this.apiService = apiService;
        this.currentBaseUrl = baseUrl;
        this.executor = executor;
        this.gson = gson;
    }

    public synchronized void updateBaseUrl(String baseUrl) {
        this.currentBaseUrl = baseUrl;
        this.apiService = ApiClientFactory.create(baseUrl);
    }

    public String getCurrentBaseUrl() {
        return currentBaseUrl;
    }

    public void fetchLocations(Callback<List<LocationDto>> callback) {
        executor.execute(() -> callback.onComplete(fetchLocationsSync()));
    }

    public Result<List<LocationDto>> fetchLocationsSync() {
        return executeApiCall(apiService.getLocations("ACTIVE"));
    }

    public void fetchDashboard(
            String startDate,
            String endDate,
            Long locationId,
            String revenueGroupBy,
            Callback<DashboardSummaryBundle> callback) {
        executor.execute(() -> callback.onComplete(
                fetchDashboardSync(startDate, endDate, locationId, revenueGroupBy)));
    }

    public Result<DashboardSummaryBundle> fetchDashboardSync(
            String startDate,
            String endDate,
            Long locationId,
            String revenueGroupBy) {
        FitnexusApiService service = this.apiService;
        Future<Result<RevenueReportDto>> revFuture = executor.submit(() ->
                executeApiCall(service.getRevenueReport(startDate, endDate, locationId, revenueGroupBy, 0, 60)));
        Future<Result<MembershipReportDto>> memFuture = executor.submit(() ->
                executeApiCall(service.getMembershipReport(startDate, endDate, locationId)));
        Future<Result<AttendanceReportDto>> attFuture = executor.submit(() ->
                executeApiCall(service.getAttendanceReport(startDate, endDate, locationId, null)));
        Future<Result<SyncStatusOverviewDto>> syncFuture = executor.submit(() ->
                executeApiCall(service.getSyncStatus()));

        try {
            Result<RevenueReportDto> revRes = revFuture.get();
            if (!revRes.isSuccess()) {
                return propagateError(revRes);
            }
            Result<MembershipReportDto> memRes = memFuture.get();
            if (!memRes.isSuccess()) {
                return propagateError(memRes);
            }
            Result<AttendanceReportDto> attRes = attFuture.get();
            if (!attRes.isSuccess()) {
                return propagateError(attRes);
            }
            Result<SyncStatusOverviewDto> syncRes = syncFuture.get();
            SyncStatusOverviewDto syncData = syncRes.isSuccess() ? syncRes.getData() : null;
            return Result.success(new DashboardSummaryBundle(
                    revRes.getData(),
                    memRes.getData(),
                    attRes.getData(),
                    syncData
            ));
        } catch (Exception ex) {
            return Result.unknownError("Failed to aggregate dashboard data: " + ex.getMessage());
        }
    }

    public void fetchRevenueReport(
            String startDate,
            String endDate,
            Long locationId,
            String groupBy,
            int page,
            int size,
            Callback<RevenueReportDto> callback) {
        executor.execute(() -> callback.onComplete(
                fetchRevenueReportSync(startDate, endDate, locationId, groupBy, page, size)));
    }

    public Result<RevenueReportDto> fetchRevenueReportSync(
            String startDate,
            String endDate,
            Long locationId,
            String groupBy,
            int page,
            int size) {
        return executeApiCall(apiService.getRevenueReport(startDate, endDate, locationId, groupBy, page, size));
    }

    public void fetchMembershipReport(
            String startDate,
            String endDate,
            Long locationId,
            Callback<MembershipReportDto> callback) {
        executor.execute(() -> callback.onComplete(
                fetchMembershipReportSync(startDate, endDate, locationId)));
    }

    public Result<MembershipReportDto> fetchMembershipReportSync(
            String startDate,
            String endDate,
            Long locationId) {
        return executeApiCall(apiService.getMembershipReport(startDate, endDate, locationId));
    }

    public void fetchAttendanceReport(
            String startDate,
            String endDate,
            Long locationId,
            String category,
            Callback<AttendanceReportDto> callback) {
        executor.execute(() -> callback.onComplete(
                fetchAttendanceReportSync(startDate, endDate, locationId, category)));
    }

    public Result<AttendanceReportDto> fetchAttendanceReportSync(
            String startDate,
            String endDate,
            Long locationId,
            String category) {
        return executeApiCall(apiService.getAttendanceReport(startDate, endDate, locationId, category));
    }

    public void fetchSyncAndConsistency(Callback<SyncAndConsistencyBundle> callback) {
        executor.execute(() -> callback.onComplete(fetchSyncAndConsistencySync()));
    }

    public Result<SyncAndConsistencyBundle> fetchSyncAndConsistencySync() {
        FitnexusApiService service = this.apiService;
        Future<Result<SyncStatusOverviewDto>> syncFuture = executor.submit(() ->
                executeApiCall(service.getSyncStatus()));
        Future<Result<List<ConsistencyHistoryEntry>>> historyFuture = executor.submit(() ->
                executeApiCall(service.getConsistencyHistory(20)));

        try {
            Result<SyncStatusOverviewDto> syncRes = syncFuture.get();
            if (!syncRes.isSuccess()) {
                return propagateError(syncRes);
            }
            Result<List<ConsistencyHistoryEntry>> histRes = historyFuture.get();
            if (!histRes.isSuccess()) {
                return propagateError(histRes);
            }
            return Result.success(new SyncAndConsistencyBundle(syncRes.getData(), histRes.getData()));
        } catch (Exception ex) {
            return Result.unknownError("Failed to load sync status: " + ex.getMessage());
        }
    }

    public void triggerSync(Callback<SyncExecutionReportDto> callback) {
        executor.execute(() -> callback.onComplete(triggerSyncSync()));
    }

    public Result<SyncExecutionReportDto> triggerSyncSync() {
        return executeApiCall(apiService.triggerSync());
    }

    public void runConsistencyCheck(
            String startDate,
            String endDate,
            boolean autoHeal,
            Callback<ConsistencyReportDto> callback) {
        executor.execute(() -> callback.onComplete(
                runConsistencyCheckSync(startDate, endDate, autoHeal)));
    }

    public Result<ConsistencyReportDto> runConsistencyCheckSync(
            String startDate,
            String endDate,
            boolean autoHeal) {
        return executeApiCall(apiService.runConsistencyCheck(startDate, endDate, autoHeal));
    }

    private <T> Result<T> executeApiCall(Call<ApiResponse<T>> call) {
        try {
            Response<ApiResponse<T>> response = call.execute();
            if (response.isSuccessful() && response.body() != null) {
                ApiResponse<T> envelope = response.body();
                if (envelope.success && envelope.data != null) {
                    return Result.success(envelope.data);
                }
                return Result.unknownError("Server returned an empty payload.");
            }
            return parseErrorResponse(response);
        } catch (IOException ioEx) {
            return Result.offline("Could not connect to " + currentBaseUrl
                    + ". Ensure the Spring Boot backend is running on port 8080.");
        } catch (Exception ex) {
            return Result.unknownError("Unexpected client error: " + ex.getMessage());
        }
    }

    private <T> Result<T> parseErrorResponse(Response<?> response) {
        int code = response.code();
        try (ResponseBody errorBody = response.errorBody()) {
            if (errorBody != null) {
                String raw = errorBody.string();
                ApiErrorResponse parsed = gson.fromJson(raw, ApiErrorResponse.class);
                if (parsed != null && parsed.message != null && !parsed.message.isEmpty()) {
                    String errCode = parsed.error != null ? parsed.error : "HTTP_" + code;
                    return Result.apiError(code, errCode, parsed.message);
                }
            }
        } catch (Exception ignored) {
            // Fall through to generic HTTP error message.
        }
        return Result.apiError(code, "HTTP_" + code, "Server returned HTTP " + code + " (" + response.message() + ")");
    }

    private static <R, S> Result<R> propagateError(Result<S> source) {
        if (source.getErrorType() == Result.ErrorType.OFFLINE) {
            return Result.offline(source.getMessage());
        }
        if (source.getErrorType() == Result.ErrorType.API_ERROR) {
            return Result.apiError(source.getHttpStatus(), source.getErrorCode(), source.getMessage());
        }
        return Result.unknownError(source.getMessage());
    }
}
