package com.municipality.vendorpermit.dto;

import com.municipality.vendorpermit.entity.Microzone;

import java.math.BigDecimal;

public class ZoneReportRow {
    private final Microzone microzone;
    private final long activePermits;
    private final int occupancyPercent;
    private final long waitlistedCount;
    private final long violationCount;
    private final BigDecimal totalFines;

    public ZoneReportRow(Microzone microzone, long activePermits, int occupancyPercent,
                         long waitlistedCount, long violationCount, BigDecimal totalFines) {
        this.microzone = microzone;
        this.activePermits = activePermits;
        this.occupancyPercent = occupancyPercent;
        this.waitlistedCount = waitlistedCount;
        this.violationCount = violationCount;
        this.totalFines = totalFines;
    }

    public Microzone getMicrozone() {
        return microzone;
    }

    public long getActivePermits() {
        return activePermits;
    }

    public int getOccupancyPercent() {
        return occupancyPercent;
    }

    public long getWaitlistedCount() {
        return waitlistedCount;
    }

    public long getViolationCount() {
        return violationCount;
    }

    public BigDecimal getTotalFines() {
        return totalFines;
    }
}
