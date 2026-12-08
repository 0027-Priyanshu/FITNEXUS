package com.example.fitnexus;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.example.fitnexus.data.FitnexusRepository;
import com.example.fitnexus.data.Result;
import com.example.fitnexus.model.AttendanceReportDto;
import com.example.fitnexus.model.MembershipReportDto;
import com.example.fitnexus.model.RevenueReportDto;
import com.example.fitnexus.network.ApiClientFactory;
import java.math.BigDecimal;
import java.util.concurrent.Executors;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class FitnexusRepositoryTest {

    private MockWebServer mockWebServer;
    private FitnexusRepository repository;

    @Before
    public void setUp() throws Exception {
        mockWebServer = new MockWebServer();
        mockWebServer.start();
        String baseUrl = mockWebServer.url("/").toString();
        repository = new FitnexusRepository(
                ApiClientFactory.create(baseUrl),
                baseUrl,
                Executors.newSingleThreadExecutor(),
                ApiClientFactory.gson());
    }

    @After
    public void tearDown() throws Exception {
        mockWebServer.shutdown();
    }

    @Test
    public void fetchRevenueReport_parsesRealEnvelopeAndBreakdowns() {
        String body = "{"
                + "\"success\":true,"
                + "\"timestampIst\":\"07/12/2026 15:17:08 IST\","
                + "\"timezone\":\"Asia/Kolkata\","
                + "\"data\":{"
                + "  \"startDate\":\"2026-06-07\","
                + "  \"startDateIst\":\"07/06/2026\","
                + "  \"endDate\":\"2026-12-07\","
                + "  \"endDateIst\":\"07/12/2026\","
                + "  \"currency\":\"INR\","
                + "  \"timezone\":\"Asia/Kolkata\","
                + "  \"groupBy\":\"MONTH\","
                + "  \"lastSyncedAtIst\":\"07/12/2026 13:55:15 IST\","
                + "  \"totalRevenue\":17355102.60,"
                + "  \"totalRevenueFormatted\":\"₹1,73,55,102.60\","
                + "  \"totalRevenueCompact\":\"₹1.74 crore\","
                + "  \"totalRefunds\":830932.95,"
                + "  \"totalRefundsFormatted\":\"₹8,30,932.95\","
                + "  \"netRevenue\":16524169.65,"
                + "  \"netRevenueFormatted\":\"₹1,65,24,169.65\","
                + "  \"netRevenueCompact\":\"₹1.65 crore\","
                + "  \"transactionCount\":1630,"
                + "  \"refundCount\":100,"
                + "  \"locationBreakdown\":[{"
                + "    \"locationId\":5,"
                + "    \"locationCode\":\"FNX-PUN-01\","
                + "    \"locationName\":\"FITNEXUS Koregaon Park Serenity\","
                + "    \"city\":\"Pune\","
                + "    \"totalRevenue\":1754849.00,"
                + "    \"totalRevenueFormatted\":\"₹17,54,849.00\","
                + "    \"totalRefunds\":47496.00,"
                + "    \"totalRefundsFormatted\":\"₹47,496.00\","
                + "    \"netRevenue\":1707353.00,"
                + "    \"netRevenueFormatted\":\"₹17,07,353.00\","
                + "    \"transactionCount\":154,"
                + "    \"refundCount\":7"
                + "  }],"
                + "  \"periodBreakdown\":{"
                + "    \"items\":[{"
                + "      \"periodKey\":\"2026-11\","
                + "      \"periodDisplay\":\"November 2026\","
                + "      \"indianFinancialYear\":\"FY 2026-27\","
                + "      \"totalRevenue\":2747193.40,"
                + "      \"totalRevenueFormatted\":\"₹27,47,193.40\","
                + "      \"totalRefunds\":147390.85,"
                + "      \"netRevenue\":2599802.55,"
                + "      \"netRevenueFormatted\":\"₹25,99,802.55\","
                + "      \"transactionCount\":262"
                + "    }],"
                + "    \"page\":0,\"size\":50,\"totalElements\":1,\"totalPages\":1"
                + "  }"
                + "}}";
        mockWebServer.enqueue(new MockResponse().setResponseCode(200).setBody(body));

        Result<RevenueReportDto> result = repository.fetchRevenueReportSync(
                "2026-06-07", "2026-12-07", null, "MONTH", 0, 50);

        assertTrue(result.isSuccess());
        RevenueReportDto dto = result.getData();
        assertEquals("₹1,65,24,169.65", dto.netRevenueFormatted);
        assertEquals(1630, dto.transactionCount);
        assertEquals(1, dto.locationBreakdown.size());
        assertEquals("FNX-PUN-01", dto.locationBreakdown.get(0).locationCode);
        assertEquals("November 2026", dto.periodBreakdown.items.get(0).periodDisplay);
    }

    @Test
    public void fetchMembershipAndAttendance_parseCorrectly() {
        String memJson = "{"
                + "\"success\":true,"
                + "\"data\":{"
                + "  \"startDateIst\":\"07/06/2026\","
                + "  \"endDateIst\":\"07/12/2026\","
                + "  \"activeMemberships\":875,"
                + "  \"expiredMemberships\":670,"
                + "  \"pausedMemberships\":0,"
                + "  \"newRegistrations\":1500,"
                + "  \"renewals\":222,"
                + "  \"cancellations\":177,"
                + "  \"churnRate\":10.28,"
                + "  \"monthlyRecurringValueFormatted\":\"₹20,56,143.96\""
                + "}}";
        String attJson = "{"
                + "\"success\":true,"
                + "\"data\":{"
                + "  \"totalSessions\":2184,"
                + "  \"totalScheduledCapacity\":49868,"
                + "  \"totalBookings\":30654,"
                + "  \"actualAttendance\":23123,"
                + "  \"cancellations\":4239,"
                + "  \"noShows\":2996,"
                + "  \"pendingBookings\":296,"
                + "  \"classUtilizationPercentage\":46.37,"
                + "  \"bookingAttendanceConversionPercentage\":87.54"
                + "}}";
        mockWebServer.enqueue(new MockResponse().setResponseCode(200).setBody(memJson));
        mockWebServer.enqueue(new MockResponse().setResponseCode(200).setBody(attJson));

        Result<MembershipReportDto> memRes = repository.fetchMembershipReportSync("2026-06-07", "2026-12-07", null);
        Result<AttendanceReportDto> attRes = repository.fetchAttendanceReportSync("2026-06-07", "2026-12-07", null, null);

        assertTrue(memRes.isSuccess());
        assertEquals(875L, memRes.getData().activeMemberships);
        assertEquals(new BigDecimal("10.28"), memRes.getData().churnRate);

        assertTrue(attRes.isSuccess());
        assertEquals(2184L, attRes.getData().totalSessions);
        assertEquals(new BigDecimal("46.37"), attRes.getData().classUtilizationPercentage);
    }

    @Test
    public void apiError422_parsesGlobalExceptionHandlerEnvelope() {
        String errorJson = "{"
                + "\"success\":false,"
                + "\"status\":422,"
                + "\"error\":\"BUSINESS_RULE_VIOLATION\","
                + "\"message\":\"endDate (2026-06-01) must not be before startDate (2026-12-07)\","
                + "\"path\":\"/api/v1/reports/revenue\","
                + "\"timestampIst\":\"07/12/2026 15:20:00 IST\""
                + "}";
        mockWebServer.enqueue(new MockResponse().setResponseCode(422).setBody(errorJson));

        Result<RevenueReportDto> res = repository.fetchRevenueReportSync(
                "2026-12-07", "2026-06-01", null, "DAY", 0, 50);

        assertFalse(res.isSuccess());
        assertEquals(Result.ErrorType.API_ERROR, res.getErrorType());
        assertEquals(422, res.getHttpStatus());
        assertEquals("BUSINESS_RULE_VIOLATION", res.getErrorCode());
        assertNotNull(res.getMessage());
        assertTrue(res.getMessage().contains("must not be before startDate"));
    }

    @Test
    public void unreachableServer_returnsOfflineError() throws Exception {
        mockWebServer.shutdown();
        Result<RevenueReportDto> res = repository.fetchRevenueReportSync(
                "2026-06-07", "2026-12-07", null, "MONTH", 0, 50);

        assertFalse(res.isSuccess());
        assertTrue(res.isOffline());
        assertEquals("OFFLINE", res.getErrorCode());
    }
}
