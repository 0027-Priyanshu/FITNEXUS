package com.example.fitnexus.model;

import java.math.BigDecimal;
import java.util.List;

public final class ConsistencyModels {

    private ConsistencyModels() {}

    public static class BucketDiscrepancy {
        public String domain;
        public long locationId;
        public String metricDate;
        public String metricName;
        public String oltpValue;
        public String olapValue;
    }

    public static class DomainCheckResult {
        public String domainName;
        public BigDecimal oltpControlValue;
        public BigDecimal olapControlValue;
        public int discrepancyCount;
        public boolean driftDetected;
        public String remediationStatus;
        public List<BucketDiscrepancy> discrepancies;
    }

    public static class ConsistencyReportDto {
        public String windowStartDate;
        public String windowEndDate;
        public String checkedAtIst;
        public boolean overallHealthy;
        public boolean autoHealAttempted;
        public List<DomainCheckResult> domainResults;
    }

    public static class ConsistencyHistoryEntry {
        public long checkId;
        public String checkedAtIst;
        public String domainName;
        public String windowStartDate;
        public String windowEndDate;
        public BigDecimal oltpControlValue;
        public BigDecimal olapControlValue;
        public int discrepancyCount;
        public boolean driftDetected;
        public String remediationStatus;
        public String detailsJson;
    }
}
