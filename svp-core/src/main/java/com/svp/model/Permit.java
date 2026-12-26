
package com.svp.model;

import java.time.LocalDate;

public record Permit(
        long permitId,
        int vendorId,
        int slotId,
        Shift shift,
        LocalDate startDate,
        LocalDate endDate,
        String status,
        Long appId,
        Integer windowId
) { }
