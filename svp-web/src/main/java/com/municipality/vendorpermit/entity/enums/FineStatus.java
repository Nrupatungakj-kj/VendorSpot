package com.municipality.vendorpermit.entity.enums;

public enum FineStatus {
    UNPAID("Unpaid"),
    PAID("Paid"),
    WAIVED("Waived");

    private final String displayName;

    FineStatus(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
