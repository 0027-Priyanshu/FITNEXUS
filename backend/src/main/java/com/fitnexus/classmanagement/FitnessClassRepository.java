package com.fitnexus.classmanagement;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FitnessClassRepository extends JpaRepository<FitnessClass, Long> {
    boolean existsByClassCode(String classCode);
    List<FitnessClass> findByLocationIdAndActiveTrueOrderByTitleAsc(Long locationId);
}
