package com.municipality.vendorpermit.dto;

import com.municipality.vendorpermit.entity.enums.ViolationType;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public class ViolationFormDto {

    @NotBlank(message = "Permit number is required")
    private String permitNumber;

    @NotNull(message = "Please select the inspected microzone")
    private Long inspectedZoneId;

    @NotNull(message = "Violation type is required")
    private ViolationType violationType;

    @NotNull(message = "Fine amount is required")
    @DecimalMin(value = "0.00", inclusive = true, message = "Fine amount cannot be negative")
    @Digits(integer = 8, fraction = 2, message = "Invalid fine amount format")
    private BigDecimal fineAmount;

    @NotBlank(message = "Inspector remarks are required")
    @Size(min = 5, max = 500, message = "Remarks must be between 5 and 500 characters")
    private String remarks;

    public String getPermitNumber() {
        return permitNumber;
    }

    public void setPermitNumber(String permitNumber) {
        this.permitNumber = permitNumber;
    }

    public Long getInspectedZoneId() {
        return inspectedZoneId;
    }

    public void setInspectedZoneId(Long inspectedZoneId) {
        this.inspectedZoneId = inspectedZoneId;
    }

    public ViolationType getViolationType() {
        return violationType;
    }

    public void setViolationType(ViolationType violationType) {
        this.violationType = violationType;
    }

    public BigDecimal getFineAmount() {
        return fineAmount;
    }

    public void setFineAmount(BigDecimal fineAmount) {
        this.fineAmount = fineAmount;
    }

    public String getRemarks() {
        return remarks;
    }

    public void setRemarks(String remarks) {
        this.remarks = remarks;
    }
}
