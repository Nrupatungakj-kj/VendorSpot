package com.municipality.vendorpermit.dto;

import com.municipality.vendorpermit.entity.enums.VendorCategory;
import com.municipality.vendorpermit.entity.enums.ZoneStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.HashSet;
import java.util.Set;

public class MicrozoneFormDto {

    private Long id;

    @NotBlank(message = "Zone code is required")
    @Size(min = 2, max = 20, message = "Zone code must be between 2 and 20 characters")
    private String code;

    @NotBlank(message = "Zone name is required")
    @Size(min = 3, max = 120, message = "Zone name must be between 3 and 120 characters")
    private String name;

    @NotBlank(message = "Area / locality is required")
    @Size(min = 2, max = 150, message = "Area must be between 2 and 150 characters")
    private String area;

    @Size(max = 255, message = "Address must be under 255 characters")
    private String address;

    @Size(max = 150, message = "Landmark must be under 150 characters")
    private String landmark;

    private Double latitude;

    private Double longitude;

    @Size(max = 500, message = "Google Maps link is too long")
    private String mapsLink;

    @NotNull(message = "Capacity is required")
    @Min(value = 1, message = "Capacity must be at least 1")
    @Max(value = 500, message = "Capacity cannot exceed 500")
    private Integer capacity;

    @NotEmpty(message = "Select at least one allowed vendor category")
    private Set<VendorCategory> allowedCategories = new HashSet<>();

    @NotNull(message = "Zone status is required")
    private ZoneStatus status = ZoneStatus.ACTIVE;

    @Size(max = 400, message = "Description must be under 400 characters")
    private String description;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getArea() {
        return area;
    }

    public void setArea(String area) {
        this.area = area;
    }

    public String getAddress() {
        return address;
    }

    public void setAddress(String address) {
        this.address = address;
    }

    public String getLandmark() {
        return landmark;
    }

    public void setLandmark(String landmark) {
        this.landmark = landmark;
    }

    public Double getLatitude() {
        return latitude;
    }

    public void setLatitude(Double latitude) {
        this.latitude = latitude;
    }

    public Double getLongitude() {
        return longitude;
    }

    public void setLongitude(Double longitude) {
        this.longitude = longitude;
    }

    public String getMapsLink() {
        return mapsLink;
    }

    public void setMapsLink(String mapsLink) {
        this.mapsLink = mapsLink;
    }

    public Integer getCapacity() {
        return capacity;
    }

    public void setCapacity(Integer capacity) {
        this.capacity = capacity;
    }

    public Set<VendorCategory> getAllowedCategories() {
        return allowedCategories;
    }

    public void setAllowedCategories(Set<VendorCategory> allowedCategories) {
        this.allowedCategories = allowedCategories;
    }

    public ZoneStatus getStatus() {
        return status;
    }

    public void setStatus(ZoneStatus status) {
        this.status = status;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }
}
