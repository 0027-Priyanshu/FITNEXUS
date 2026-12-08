package com.fitnexus.seed;

public record SeedSummary(
        boolean skippedBecauseAlreadySeeded,
        int locationsCreated,
        int plansCreated,
        int membersCreated,
        int subscriptionsCreated,
        int paymentsCreated,
        int refundsCreated,
        int classesCreated,
        int schedulesCreated,
        int bookingsCreated,
        int attendanceRecordsCreated,
        long durationMs
) {}
