package com.fitnexus.location;

import com.fitnexus.common.exception.DuplicateResourceException;
import com.fitnexus.common.exception.ResourceNotFoundException;
import com.fitnexus.location.LocationDtos.CreateLocationRequest;
import com.fitnexus.location.LocationDtos.LocationResponse;
import com.fitnexus.location.LocationDtos.UpdateLocationRequest;
import java.util.List;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(transactionManager = "transactionalTransactionManager")
public class LocationService {

    private final LocationRepository locationRepository;

    public LocationService(LocationRepository locationRepository) {
        this.locationRepository = locationRepository;
    }

    public LocationResponse createLocation(CreateLocationRequest request) {
        String normalizedCode = request.code().trim().toUpperCase();
        if (locationRepository.existsByCode(normalizedCode)) {
            throw new DuplicateResourceException("Location code already exists: " + normalizedCode);
        }
        Location location = new Location();
        location.setCode(normalizedCode);
        location.setName(request.name().trim());
        location.setStudioType(request.studioType());
        location.setCity(request.city().trim());
        location.setState(request.state().trim());
        location.setPincode(request.pincode().trim());
        location.setTimezone("Asia/Kolkata");
        location.setTotalCapacity(request.totalCapacity());
        location.setStatus(LocationStatus.ACTIVE);
        return LocationResponse.from(locationRepository.save(location));
    }

    @Transactional(transactionManager = "transactionalTransactionManager", readOnly = true)
    public List<LocationResponse> getAllLocations(LocationStatus status) {
        List<Location> locations = status == null
                ? locationRepository.findAll(Sort.by(Sort.Direction.ASC, "id"))
                : locationRepository.findByStatusOrderByNameAsc(status);
        return locations.stream().map(LocationResponse::from).toList();
    }

    @Transactional(transactionManager = "transactionalTransactionManager", readOnly = true)
    public LocationResponse getLocation(Long id) {
        return LocationResponse.from(findEntity(id));
    }

    public LocationResponse updateLocation(Long id, UpdateLocationRequest request) {
        Location location = findEntity(id);
        location.setName(request.name().trim());
        location.setStudioType(request.studioType());
        location.setCity(request.city().trim());
        location.setState(request.state().trim());
        location.setPincode(request.pincode().trim());
        location.setTotalCapacity(request.totalCapacity());
        return LocationResponse.from(locationRepository.save(location));
    }

    public LocationResponse updateStatus(Long id, LocationStatus status) {
        Location location = findEntity(id);
        location.setStatus(status);
        return LocationResponse.from(locationRepository.save(location));
    }

    @Transactional(transactionManager = "transactionalTransactionManager", readOnly = true)
    public Location findEntity(Long id) {
        return locationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Location not found: " + id));
    }
}
