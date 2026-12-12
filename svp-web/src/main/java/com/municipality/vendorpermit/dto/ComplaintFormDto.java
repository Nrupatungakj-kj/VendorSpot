package com.municipality.vendorpermit.dto;

import com.municipality.vendorpermit.entity.enums.ComplaintType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class ComplaintFormDto {

    @NotNull(message = "Please choose complaint or appeal")
    private ComplaintType type = ComplaintType.COMPLAINT;

    @NotBlank(message = "Subject is required")
    @Size(min = 4, max = 150, message = "Subject must be between 4 and 150 characters")
    private String subject;

    @NotBlank(message = "Description is required")
    @Size(min = 10, max = 1000, message = "Description must be between 10 and 1000 characters")
    private String description;

    public ComplaintType getType() {
        return type;
    }

    public void setType(ComplaintType type) {
        this.type = type;
    }

    public String getSubject() {
        return subject;
    }

    public void setSubject(String subject) {
        this.subject = subject;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }
}
