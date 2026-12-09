package com.municipality.vendorpermit.entity.enums;

public enum Role {
    VENDOR("Vendor"),
    VOLUNTEER("Community Volunteer"),
    INSPECTOR("Field Inspector"),
    ADMIN("Municipal Officer");

    private final String displayName;

    Role(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
