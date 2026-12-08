package com.fitnexus.location;

import com.fitnexus.common.api.ApiResponse;
import com.fitnexus.location.LocationDtos.CreateLocationRequest;
import com.fitnexus.location.LocationDtos.LocationResponse;
import com.fitnexus.location.LocationDtos.UpdateLocationRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/operations/locations")
@Tag(name = "Operations - Locations", description = "Operational gym/studio location management (OLTP)")
public class LocationController {

    private final LocationService locationService;

    public LocationController(LocationService locationService) {
        this.locationService = locationService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a gym or yoga studio location")
    public ApiResponse<LocationResponse> create(@Valid @RequestBody CreateLocationRequest request) {
        return ApiResponse.ok(locationService.createLocation(request));
    }

    @GetMapping
    @Operation(summary = "List locations with optional status filter")
    public ApiResponse<List<LocationResponse>> list(
            @RequestParam(required = false) LocationStatus status) {
        return ApiResponse.ok(locationService.getAllLocations(status));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get location by ID")
    public ApiResponse<LocationResponse> get(@PathVariable Long id) {
        return ApiResponse.ok(locationService.getLocation(id));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update location details")
    public ApiResponse<LocationResponse> update(
            @PathVariable Long id,
            @Valid @RequestBody UpdateLocationRequest request) {
        return ApiResponse.ok(locationService.updateLocation(id, request));
    }

    @PatchMapping("/{id}/activate")
    @Operation(summary = "Activate a location")
    public ApiResponse<LocationResponse> activate(@PathVariable Long id) {
        return ApiResponse.ok(locationService.updateStatus(id, LocationStatus.ACTIVE));
    }

    @PatchMapping("/{id}/deactivate")
    @Operation(summary = "Deactivate (close) a location")
    public ApiResponse<LocationResponse> deactivate(@PathVariable Long id) {
        return ApiResponse.ok(locationService.updateStatus(id, LocationStatus.CLOSED));
    }
}
