
package com.svp.service;

import com.svp.dao.ApplicationDao;
import com.svp.dao.VendorDao;
import com.svp.dao.WindowDao;
import com.svp.model.EligibilityResult;
import com.svp.model.Vendor;
import com.svp.model.Window;

import java.sql.Connection;
import java.sql.SQLException;

public final class EligibilityService {

    private EligibilityService() { }

    public static EligibilityResult check(
            Connection c, int vendorId, int windowId)
            throws SQLException {

        // 1. Check whether the vendor exists
        Vendor vendor = VendorDao.findById(c, vendorId);

        if (vendor == null) {
            return EligibilityResult.rejected(
                    "VENDOR_NOT_FOUND",
                    "Vendor account or profile was not found."
            );
        }

        // 2. Check vendor verification
        if (!"VERIFIED".equals(vendor.verification())) {
            return EligibilityResult.rejected(
                    "VENDOR_NOT_VERIFIED",
                    "Vendor must be verified before applying."
            );
        }

        // 3. Check vendor category
        if (vendor.category() == null
                || vendor.category().isBlank()) {
            return EligibilityResult.rejected(
                    "INVALID_VENDOR_CATEGORY",
                    "Vendor category is missing."
            );
        }

        // 4. Check allocation window
       Window window = WindowDao.getForUpdate(c, windowId);

        if (window == null) {
            return EligibilityResult.rejected(
                    "WINDOW_NOT_FOUND",
                    "Allocation window does not exist."
            );
        }

        if (!"OPEN".equals(window.status())) {
            return EligibilityResult.rejected(
                    "WINDOW_CLOSED",
                    "Applications are not being accepted."
            );
        }

        // 5. Prevent duplicate applications
        if (ApplicationDao.hasApplication(
                c, vendorId, windowId)) {
            return EligibilityResult.rejected(
                    "DUPLICATE_APPLICATION",
                    "Vendor has already applied for this window."
            );
        }

        return EligibilityResult.success();
    }
}
