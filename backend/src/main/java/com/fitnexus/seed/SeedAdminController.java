package com.fitnexus.seed;

import com.fitnexus.common.api.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/seed")
@Tag(name = "Admin - Seed Data", description = "Administrative deterministic seed-data trigger")
public class SeedAdminController {

    private final FitnexusSeedDataGenerator seedDataGenerator;

    public SeedAdminController(FitnexusSeedDataGenerator seedDataGenerator) {
        this.seedDataGenerator = seedDataGenerator;
    }

    @PostMapping("/run")
    @Operation(summary = "Populate deterministic Indian fitness chain dataset if transactional DB is empty")
    public ApiResponse<SeedSummary> runSeed() {
        return ApiResponse.ok(seedDataGenerator.seedIfEmpty());
    }
}
