package com.municipality.vendorpermit.dto;

import com.municipality.vendorpermit.entity.enums.VendorCategory;

import java.math.BigDecimal;

public class CategoryReportRow {
    private final VendorCategory category;
    private final long vendorCount;
    private final long activePermits;
    private final long pendingOrWaitlistedApps;
    private final long violationCount;
    private final BigDecimal totalFines;

    public CategoryReportRow(VendorCategory category, long vendorCount, long activePermits,
                             long pendingOrWaitlistedApps, long violationCount, BigDecimal totalFines) {
        this.category = category;
        this.vendorCount = vendorCount;
        this.activePermits = activePermits;
        this.pendingOrWaitlistedApps = pendingOrWaitlistedApps;
        this.violationCount = violationCount;
        this.totalFines = totalFines;
    }

    public VendorCategory getCategory() {
        return category;
    }

    public long getVendorCount() {
        return vendorCount;
    }

    public long getActivePermits() {
        return activePermits;
    }

    public long getPendingOrWaitlistedApps() {
        return pendingOrWaitlistedApps;
    }

    public long getViolationCount() {
        return violationCount;
    }

    public BigDecimal getTotalFines() {
        return totalFines;
    }
}
