
package com.svp.model;

/** Result of checking whether a vendor can submit an application. */
public record EligibilityResult(
        boolean eligible,
        String reasonCode,
        String reasonText
) {
    public static EligibilityResult success() {
        return new EligibilityResult(
                true, null, "Vendor is eligible to apply."
        );
    }

    public static EligibilityResult rejected(
            String reasonCode, String reasonText) {
        return new EligibilityResult(
                false, reasonCode, reasonText
        );
    }
}
