package com.municipality.vendorpermit.entity.enums;

public enum ComplaintType {
    COMPLAINT("Complaint"),
    APPEAL("Permit / Violation Appeal");

    private final String displayName;

    ComplaintType(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
