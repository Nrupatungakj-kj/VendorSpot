package com.municipality.vendorpermit.entity.enums;

public enum ViolationType {
    UNAUTHORIZED_ZONE("Operating in Unauthorized Zone"),
    EXPIRED_PERMIT("Operating with Expired/Invalid Permit"),
    ENCROACHMENT("Footpath/Road Encroachment"),
    HYGIENE_VIOLATION("Sanitation & Hygiene Violation"),
    UNAPPROVED_CATEGORY("Selling Unapproved Category"),
    OTHER("Other Municipal Violation");

    private final String displayName;

    ViolationType(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
