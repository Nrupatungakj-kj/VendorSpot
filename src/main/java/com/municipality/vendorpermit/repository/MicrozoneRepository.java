package com.municipality.vendorpermit.repository;

import com.municipality.vendorpermit.entity.Microzone;
import com.municipality.vendorpermit.entity.enums.ZoneStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface MicrozoneRepository extends JpaRepository<Microzone, Long> {
    boolean existsByCodeIgnoreCase(String code);
    boolean existsByNameIgnoreCase(String name);
    List<Microzone> findAllByOrderByNameAsc();
    List<Microzone> findByStatusOrderByNameAsc(ZoneStatus status);
}
