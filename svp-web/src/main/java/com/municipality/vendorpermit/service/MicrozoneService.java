package com.municipality.vendorpermit.service;

import com.municipality.vendorpermit.dto.MicrozoneFormDto;
import com.municipality.vendorpermit.entity.Microzone;
import com.municipality.vendorpermit.entity.enums.PermitStatus;
import com.municipality.vendorpermit.entity.enums.ZoneStatus;
import com.municipality.vendorpermit.exception.BusinessRuleException;
import com.municipality.vendorpermit.exception.ResourceNotFoundException;
import com.municipality.vendorpermit.repository.MicrozoneRepository;
import com.municipality.vendorpermit.repository.PermitRepository;
import com.municipality.vendorpermit.util.MapLinkParser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class MicrozoneService {

    private final MicrozoneRepository microzoneRepository;
    private final PermitRepository permitRepository;
    private final PermitService permitService;

    public MicrozoneService(MicrozoneRepository microzoneRepository,
                            PermitRepository permitRepository,
                            PermitService permitService) {
        this.microzoneRepository = microzoneRepository;
        this.permitRepository = permitRepository;
        this.permitService = permitService;
    }

    public List<Microzone> findAll() {
        return microzoneRepository.findAllByOrderByNameAsc();
    }

    public List<Microzone> findAllActive() {
        return microzoneRepository.findByStatusOrderByNameAsc(ZoneStatus.ACTIVE);
    }

    public Microzone findById(Long id) {
        return microzoneRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Microzone not found (ID: " + id + ")."));
    }

    public Map<Long, Long> getOccupancyMap() {
        List<Microzone> zones = findAll();
        Map<Long, Long> map = new HashMap<>();
        for (Microzone zone : zones) {
            map.put(zone.getId(), permitRepository.countByMicrozoneIdAndStatus(zone.getId(), PermitStatus.ACTIVE));
        }
        return map;
    }

    @Transactional
    public Microzone createZone(MicrozoneFormDto dto) {
        String code = dto.getCode().trim().toUpperCase();
        String name = dto.getName().trim();

        if (microzoneRepository.existsByCodeIgnoreCase(code)) {
            throw new BusinessRuleException("A microzone with code '" + code + "' already exists.");
        }
        if (microzoneRepository.existsByNameIgnoreCase(name)) {
            throw new BusinessRuleException("A microzone with name '" + name + "' already exists.");
        }

        double[] coords = resolveCoordinates(dto);

        Microzone zone = new Microzone(
                code,
                name,
                dto.getArea().trim(),
                blankToNull(dto.getAddress()),
                blankToNull(dto.getLandmark()),
                coords != null ? coords[0] : null,
                coords != null ? coords[1] : null,
                dto.getCapacity(),
                dto.getAllowedCategories(),
                dto.getStatus(),
                blankToNull(dto.getDescription())
        );
        return microzoneRepository.save(zone);
    }

    @Transactional
    public int updateZone(Long id, MicrozoneFormDto dto) {
        Microzone existing = findById(id);
        String code = dto.getCode().trim().toUpperCase();
        String name = dto.getName().trim();

        if (!existing.getCode().equalsIgnoreCase(code) && microzoneRepository.existsByCodeIgnoreCase(code)) {
            throw new BusinessRuleException("Another microzone already uses code '" + code + "'.");
        }
        if (!existing.getName().equalsIgnoreCase(name) && microzoneRepository.existsByNameIgnoreCase(name)) {
            throw new BusinessRuleException("Another microzone already uses name '" + name + "'.");
        }

        long activePermits = permitRepository.countByMicrozoneIdAndStatus(id, PermitStatus.ACTIVE);
        if (dto.getCapacity() < activePermits) {
            throw new BusinessRuleException("Capacity cannot be reduced below currently active permits (" + activePermits + ").");
        }

        double[] coords = resolveCoordinates(dto);

        existing.setCode(code);
        existing.setName(name);
        existing.setArea(dto.getArea().trim());
        existing.setAddress(blankToNull(dto.getAddress()));
        existing.setLandmark(blankToNull(dto.getLandmark()));
        if (coords != null) {
            existing.setLatitude(coords[0]);
            existing.setLongitude(coords[1]);
        } else {
            existing.setLatitude(null);
            existing.setLongitude(null);
        }
        existing.setCapacity(dto.getCapacity());
        existing.setAllowedCategories(dto.getAllowedCategories());
        existing.setStatus(dto.getStatus());
        existing.setDescription(blankToNull(dto.getDescription()));

        microzoneRepository.save(existing);

        if (existing.getStatus() == ZoneStatus.ACTIVE && existing.getCapacity() > activePermits) {
            return permitService.promoteWaitlistForZone(existing.getId());
        }
        return 0;
    }

    @Transactional
    public void deleteZone(Long id) {
        Microzone zone = findById(id);
        long activePermits = permitRepository.countByMicrozoneIdAndStatus(id, PermitStatus.ACTIVE);
        if (activePermits > 0) {
            throw new BusinessRuleException("Cannot delete microzone '" + zone.getName()
                    + "' because it has " + activePermits + " active permit(s). Set status to Inactive instead.");
        }
        try {
            microzoneRepository.delete(zone);
            microzoneRepository.flush();
        } catch (Exception ex) {
            throw new BusinessRuleException("Cannot delete microzone '" + zone.getName()
                    + "' because historical permits, applications, or violations reference it. Set its status to Inactive instead.");
        }
    }

    private double[] resolveCoordinates(MicrozoneFormDto dto) {
        if (dto.getMapsLink() != null && !dto.getMapsLink().isBlank()) {
            return MapLinkParser.parseCoordinates(dto.getMapsLink());
        }
        if (dto.getLatitude() != null && dto.getLongitude() != null) {
            MapLinkParser.validateRange(dto.getLatitude(), dto.getLongitude());
            return new double[]{dto.getLatitude(), dto.getLongitude()};
        }
        return null;
    }

    private String blankToNull(String value) {
        return (value != null && !value.isBlank()) ? value.trim() : null;
    }
}
