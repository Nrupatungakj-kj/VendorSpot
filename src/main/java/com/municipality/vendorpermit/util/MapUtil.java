package com.municipality.vendorpermit.util;

import com.municipality.vendorpermit.entity.enums.VendorCategory;
import com.municipality.vendorpermit.entity.enums.VerificationStatus;
import org.springframework.stereotype.Component;

import java.util.Locale;

@Component("mapUtil")
public class MapUtil {

    public String osmEmbedUrl(Double lat, Double lon) {
        if (lat == null || lon == null) {
            return "";
        }
        double minLon = lon - 0.0045;
        double minLat = lat - 0.0035;
        double maxLon = lon + 0.0045;
        double maxLat = lat + 0.0035;
        return String.format(Locale.US,
                "https://www.openstreetmap.org/export/embed.html?bbox=%.6f,%.6f,%.6f,%.6f&layer=mapnik&marker=%.6f,%.6f",
                minLon, minLat, maxLon, maxLat, lat, lon);
    }

    public String osmDirectUrl(Double lat, Double lon) {
        if (lat == null || lon == null) {
            return "https://www.openstreetmap.org/";
        }
        return String.format(Locale.US,
                "https://www.openstreetmap.org/?mlat=%.6f&mlon=%.6f#map=17/%.6f/%.6f",
                lat, lon, lat, lon);
    }

    public String localizedCategory(VendorCategory category, Locale locale) {
        if (category == null) {
            return "";
        }
        String lang = locale != null ? locale.getLanguage() : "en";
        if ("hi".equals(lang)) {
            return category.getHindiLabel();
        }
        if ("kn".equals(lang)) {
            return category.getKannadaLabel();
        }
        return category.getDisplayName();
    }

    public String localizedVerification(VerificationStatus status, Locale locale) {
        if (status == null) {
            return "";
        }
        String lang = locale != null ? locale.getLanguage() : "en";
        if ("hi".equals(lang)) {
            return status.getHindiLabel();
        }
        if ("kn".equals(lang)) {
            return status.getKannadaLabel();
        }
        return status.getDisplayName();
    }
}
