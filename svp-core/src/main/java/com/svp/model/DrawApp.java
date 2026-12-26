
package com.svp.model;

import java.time.LocalDateTime;
import java.util.List;

/**
 * An application waiting to be drawn, with its vendor details
 * and ranked choices (rank 1 first).
 */
public record DrawApp(
        long appId,
        int vendorId,
        String category,
        Integer preferredZoneId,
        LocalDateTime createdAt,
        List<Choice> choices
) { }
