package com.municipality.vendorpermit.entity.enums;

public enum ApplicationStatus {
    PENDING("Pending"),
    WAITLISTED("Waitlisted"),
    APPROVED("Approved"),
    REJECTED("Rejected"),
    EXPIRED("Expired");

    private final String displayName;

    ApplicationStatus(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
