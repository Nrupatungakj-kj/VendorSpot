
package com.svp.model;

/** Basic vendor account and profile details used for eligibility checks. */
public record Vendor(
        int vendorId,
        String category,
        String verification,
        String role
) { }
