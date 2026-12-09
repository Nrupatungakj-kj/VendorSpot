package com.municipality.vendorpermit.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class PermitApplicationDto {

    @NotNull(message = "Please select a preferred microzone")
    private Long preferredZoneId;

    @NotBlank(message = "Please describe your stall setup and goods")
    @Size(min = 10, max = 500, message = "Stall details must be between 10 and 500 characters")
    private String stallDetails;

    public Long getPreferredZoneId() {
        return preferredZoneId;
    }

    public void setPreferredZoneId(Long preferredZoneId) {
        this.preferredZoneId = preferredZoneId;
    }

    public String getStallDetails() {
        return stallDetails;
    }

    public void setStallDetails(String stallDetails) {
        this.stallDetails = stallDetails;
    }
}
