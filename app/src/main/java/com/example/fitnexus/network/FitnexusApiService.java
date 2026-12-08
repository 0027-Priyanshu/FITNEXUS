package com.example.fitnexus.network;

import com.example.fitnexus.model.ApiResponse;
import com.example.fitnexus.model.AttendanceReportDto;
import com.example.fitnexus.model.ConsistencyModels.ConsistencyHistoryEntry;
import com.example.fitnexus.model.ConsistencyModels.ConsistencyReportDto;
import com.example.fitnexus.model.LocationDto;
import com.example.fitnexus.model.MembershipReportDto;
import com.example.fitnexus.model.RevenueReportDto;
import com.example.fitnexus.model.SyncModels.SyncExecutionReportDto;
import com.example.fitnexus.model.SyncModels.SyncStatusOverviewDto;
import java.util.List;
import retrofit2.Call;
import retrofit2.http.GET;
import retrofit2.http.POST;
import retrofit2.http.Query;

public interface FitnexusApiService {

    @GET("api/v1/operations/locations")
    Call<ApiResponse<List<LocationDto>>> getLocations(@Query("status") String status);

    @GET("api/v1/reports/revenue")
    Call<ApiResponse<RevenueReportDto>> getRevenueReport(
            @Query("startDate") String startDate,
            @Query("endDate") String endDate,
            @Query("locationId") Long locationId,
            @Query("groupBy") String groupBy,
            @Query("page") int page,
            @Query("size") int size);

    @GET("api/v1/reports/memberships")
    Call<ApiResponse<MembershipReportDto>> getMembershipReport(
            @Query("startDate") String startDate,
            @Query("endDate") String endDate,
            @Query("locationId") Long locationId);

    @GET("api/v1/reports/attendance")
    Call<ApiResponse<AttendanceReportDto>> getAttendanceReport(
            @Query("startDate") String startDate,
            @Query("endDate") String endDate,
            @Query("locationId") Long locationId,
            @Query("category") String category);

    @GET("api/v1/admin/sync/status")
    Call<ApiResponse<SyncStatusOverviewDto>> getSyncStatus();

    @POST("api/v1/admin/sync/trigger")
    Call<ApiResponse<SyncExecutionReportDto>> triggerSync();

    @POST("api/v1/admin/consistency/check")
    Call<ApiResponse<ConsistencyReportDto>> runConsistencyCheck(
            @Query("startDate") String startDate,
            @Query("endDate") String endDate,
            @Query("autoHeal") boolean autoHeal);

    @GET("api/v1/admin/consistency/history")
    Call<ApiResponse<List<ConsistencyHistoryEntry>>> getConsistencyHistory(
            @Query("limit") int limit);
}
