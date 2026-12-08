package com.fitnexus.location;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class LocationDtos {

    private LocationDtos() {}

    public record CreateLocationRequest(
            @NotBlank @Size(max = 20) String code,
            @NotBlank @Size(max = 120) String name,
            @NotNull StudioType studioType,
            @NotBlank @Size(max = 80) String city,
            @NotBlank @Size(max = 80) String state,
            @NotBlank @Pattern(regexp = "^[1-9][0-9]{5}$", message = "Indian pincode must be 6 digits") String pincode,
            @NotNull @Min(1) Integer totalCapacity
    ) {}

    public record UpdateLocationRequest(
            @NotBlank @Size(max = 120) String name,
            @NotNull StudioType studioType,
            @NotBlank @Size(max = 80) String city,
            @NotBlank @Size(max = 80) String state,
            @NotBlank @Pattern(regexp = "^[1-9][0-9]{5}$", message = "Indian pincode must be 6 digits") String pincode,
            @NotNull @Min(1) Integer totalCapacity
    ) {}

    public record LocationResponse(
            Long id,
            String code,
            String name,
            StudioType studioType,
            String city,
            String state,
            String pincode,
            String timezone,
            Integer totalCapacity,
            LocationStatus status
    ) {
        public static LocationResponse from(Location loc) {
            return new LocationResponse(
                    loc.getId(),
                    loc.getCode(),
                    loc.getName(),
                    loc.getStudioType(),
                    loc.getCity(),
                    loc.getState(),
                    loc.getPincode(),
                    loc.getTimezone(),
                    loc.getTotalCapacity(),
                    loc.getStatus()
            );
        }
    }
}
