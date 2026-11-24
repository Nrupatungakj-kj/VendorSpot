
package com.svp.model;

/** Result returned after attempting to submit an application. */
public record ApplicationSubmissionResult(
        Long appId,
        EligibilityResult eligibility
) {
    public boolean submitted() {
        return appId != null && eligibility.eligible();
    }
}
