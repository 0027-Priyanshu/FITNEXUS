package com.fitnexus.consistency;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class ConsistencyModels {

    private ConsistencyModels() {}

    public record BucketDiscrepancy(
            String domain,
            Long locationId,
            LocalDate metricDate,
            String metricName,
            String oltpValue,
            String olapValue
    ) {}

    public record DomainCheckResult(
            String domainName,
            BigDecimal oltpControlValue,
            BigDecimal olapControlValue,
            int discrepancyCount,
            boolean driftDetected,
            String remediationStatus,
            List<BucketDiscrepancy> discrepancies
    ) {}

    public record ConsistencyReport(
            LocalDate windowStartDate,
            LocalDate windowEndDate,
            String checkedAtIst,
            boolean overallHealthy,
            boolean autoHealAttempted,
            List<DomainCheckResult> domainResults
    ) {}

    public record ConsistencyHistoryEntry(
            Long checkId,
            String checkedAtIst,
            String domainName,
            LocalDate windowStartDate,
            LocalDate windowEndDate,
            BigDecimal oltpControlValue,
            BigDecimal olapControlValue,
            int discrepancyCount,
            boolean driftDetected,
            String remediationStatus,
            String detailsJson
    ) {}
}
