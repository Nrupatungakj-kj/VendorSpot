package com.municipality.vendorpermit.util;

import com.municipality.vendorpermit.entity.enums.ComplaintType;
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

    public String localizedZoneName(String zoneName, Locale locale) {
        if (zoneName == null) {
            return "";
        }
        String lang = locale != null ? locale.getLanguage() : "en";
        String lower = zoneName.trim().toLowerCase(Locale.ROOT);
        if (lower.equals("market road") || lower.contains("kr market")) {
            return switch (lang) {
                case "kn" -> "ಕೆ.ಆರ್. ಮಾರ್ಕೆಟ್ / ಅವೆನ್ಯೂ ರಸ್ತೆ";
                case "hi" -> "के.आर. मार्केट / एवेन्यू रोड";
                default -> "KR Market / Avenue Road";
            };
        }
        if (lower.equals("bus stand") || lower.contains("majestic")) {
            return switch (lang) {
                case "kn" -> "ಮೆಜೆಸ್ಟಿಕ್ / ಕೆಂಪೇಗೌಡ ಬಸ್ ನಿಲ್ದಾಣ";
                case "hi" -> "मैजेस्टिक / केम्पेगौड़ा बस स्टेशन";
                default -> "Majestic / Kempegowda Bus Station";
            };
        }
        if (lower.equals("lake view park") || lower.contains("basavanagudi")) {
            return switch (lang) {
                case "kn" -> "ಬಸವನಗುಡಿ / ಬ್ಯೂಗಲ್ ರಾಕ್";
                case "hi" -> "बसवनागुड़ी / ब्यूगल रॉक";
                default -> "Basavanagudi / Bugle Rock";
            };
        }
        if (lower.contains("jayanagar")) {
            return switch (lang) {
                case "kn" -> "ಜಯನಗರ 4ನೇ ಬ್ಲಾಕ್";
                case "hi" -> "जयनगर 4th ब्लॉक";
                default -> "Jayanagar 4th Block";
            };
        }
        if (lower.contains("gandhi bazaar")) {
            return switch (lang) {
                case "kn" -> "ಗಾಂಧಿ ಬಜಾರ್";
                case "hi" -> "गांधी बाज़ार";
                default -> "Gandhi Bazaar";
            };
        }
        if (lower.contains("school gate")) {
            return switch (lang) {
                case "kn" -> "ಶಾಲಾ ಗೇಟ್ (ನಿರ್ಬಂಧಿತ)";
                case "hi" -> "स्कूल गेट (प्रतिबंधित)";
                default -> "School Gate";
            };
        }
        return zoneName;
    }

    public String localizedCategoryName(String rawCategory, Locale locale) {
        if (rawCategory == null) {
            return "";
        }
        String lower = rawCategory.toLowerCase(Locale.ROOT);
        if (lower.contains("vegetable")) return localizedCategory(VendorCategory.VEGETABLES, locale);
        if (lower.contains("fruit")) return localizedCategory(VendorCategory.FRUITS, locale);
        if (lower.contains("food") || lower.contains("beverage") || lower.contains("tea") || lower.contains("snack")) {
            return localizedCategory(VendorCategory.FOOD, locale);
        }
        if (lower.contains("cloth") || lower.contains("garment")) return localizedCategory(VendorCategory.CLOTHING, locale);
        if (lower.contains("flower")) return localizedCategory(VendorCategory.FLOWERS, locale);
        return rawCategory;
    }

    public String localizedShift(String shift, Locale locale) {
        if (shift == null) {
            return "";
        }
        String lang = locale != null ? locale.getLanguage() : "en";
        if ("MORNING".equalsIgnoreCase(shift)) {
            return switch (lang) {
                case "kn" -> "ಬೆಳಿಗ್ಗೆ ಪಾಳಿ (MORNING)";
                case "hi" -> "सुबह की शिफ्ट (MORNING)";
                default -> "MORNING";
            };
        }
        if ("EVENING".equalsIgnoreCase(shift)) {
            return switch (lang) {
                case "kn" -> "ಸಂಜೆ ಪಾಳಿ (EVENING)";
                case "hi" -> "शाम की शिफ्ट (EVENING)";
                default -> "EVENING";
            };
        }
        return shift;
    }

    public String localizedStatus(String status, Locale locale) {
        if (status == null) {
            return "";
        }
        String lang = locale != null ? locale.getLanguage() : "en";
        String key = status.trim().toUpperCase(Locale.ROOT);
        if ("kn".equals(lang)) {
            return switch (key) {
                case "SUBMITTED" -> "ಸಲ್ಲಿಸಲಾಗಿದೆ";
                case "SELECTED" -> "ಆಯ್ಕೆಯಾಗಿದೆ";
                case "WAITLISTED", "WAITING" -> "ಕಾಯುವ ಪಟ್ಟಿ";
                case "INELIGIBLE" -> "ಅನರ್ಹ";
                case "APPROVED" -> "ಅನುಮೋದಿತ";
                case "REJECTED" -> "ತಿರಸ್ಕೃತ";
                case "RESERVED" -> "ಕಾಯ್ದಿರಿಸಲಾಗಿದೆ";
                case "ACTIVE" -> "ಸಕ್ರಿಯ";
                case "EXPIRED" -> "ಅವಧಿ ಮುಗಿದಿದೆ";
                case "REVOKED" -> "ರದ್ದುಗೊಳಿಸಲಾಗಿದೆ";
                case "CANCELLED" -> "ರದ್ದಾಗಿದೆ";
                case "PENDING" -> "ಬಾಕಿ ಇದೆ";
                case "VERIFIED" -> "ಪರಿಶೀಲಿತ";
                case "OPEN" -> "ತೆರೆದಿದೆ";
                case "IN_REVIEW" -> "ಪರಿಶೀಲನೆಯಲ್ಲಿದೆ";
                case "RESOLVED" -> "ಪರಿಹರಿಸಲಾಗಿದೆ";
                case "DISMISSED" -> "ತಿರಸ್ಕರಿಸಲಾಗಿದೆ";
                case "UNPAID" -> "ಪಾವತಿಯಾಗಿಲ್ಲ";
                case "PAID" -> "ಪಾವತಿಸಲಾಗಿದೆ";
                case "WAIVED" -> "ಮನ್ನಾ ಮಾಡಲಾಗಿದೆ";
                default -> status;
            };
        }
        if ("hi".equals(lang)) {
            return switch (key) {
                case "SUBMITTED" -> "जमा किया गया";
                case "SELECTED" -> "चयनित";
                case "WAITLISTED", "WAITING" -> "प्रतीक्षा सूची";
                case "INELIGIBLE" -> "अपात्र";
                case "APPROVED" -> "स्वीकृत";
                case "REJECTED" -> "अस्वीकृत";
                case "RESERVED" -> "आरक्षित";
                case "ACTIVE" -> "सक्रिय";
                case "EXPIRED" -> "समाप्त";
                case "REVOKED" -> "निरस्त";
                case "CANCELLED" -> "रद्द";
                case "PENDING" -> "लंबित";
                case "VERIFIED" -> "सत्यापित";
                case "OPEN" -> "खुला";
                case "IN_REVIEW" -> "समीक्षाधीन";
                case "RESOLVED" -> "निपटारा हो गया";
                case "DISMISSED" -> "खारिज";
                case "UNPAID" -> "अवैतनिक";
                case "PAID" -> "भुगतान हो गया";
                case "WAIVED" -> "माफ़";
                default -> status;
            };
        }
        return status;
    }

    public String localizedComplaintType(ComplaintType type, Locale locale) {
        if (type == null) {
            return "";
        }
        String lang = locale != null ? locale.getLanguage() : "en";
        if (type == ComplaintType.COMPLAINT) {
            return switch (lang) {
                case "kn" -> "ದೂರು";
                case "hi" -> "शिकायत";
                default -> type.getDisplayName();
            };
        }
        if (type == ComplaintType.APPEAL) {
            return switch (lang) {
                case "kn" -> "ಪರವಾನಗಿ / ಉಲ್ಲಂಘನೆ ಮೇಲ್ಮನವಿ";
                case "hi" -> "परमिट / उल्लंघन अपील";
                default -> type.getDisplayName();
            };
        }
        return type.getDisplayName();
    }

    public String localizedZoneArea(String area, Locale locale) {
        if (area == null) {
            return "";
        }
        String lang = locale != null ? locale.getLanguage() : "en";
        if ("en".equals(lang)) {
            return area;
        }
        String lower = area.trim().toLowerCase(Locale.ROOT);
        if (lower.contains("kr market") || lower.contains("avenue road")) {
            return "kn".equals(lang) ? "ಕೆ.ಆರ್. ಮಾರ್ಕೆಟ್, ಅವೆನ್ಯೂ ರಸ್ತೆ" : "के.आर. मार्केट, एवेन्यू रोड";
        }
        if (lower.contains("majestic") || lower.contains("subhash nagar")) {
            return "kn".equals(lang) ? "ಮೆಜೆಸ್ಟಿಕ್, ಸುಭಾಷ್ ನಗರ" : "मैजेस्टिक, सुभाष नगर";
        }
        if (lower.contains("basavanagudi") && lower.contains("bull temple")) {
            return "kn".equals(lang) ? "ಬಸವನಗುಡಿ, ಬುಲ್ ಟೆಂಪಲ್ ರಸ್ತೆ" : "बसवनागुड़ी, बुल टेम्पल रोड";
        }
        if (lower.contains("jayanagar")) {
            return "kn".equals(lang) ? "ಜಯನಗರ 4ನೇ ಬ್ಲಾಕ್, 11ನೇ ಮುಖ್ಯ ರಸ್ತೆ" : "जयनगर 4th ब्लॉक, 11वीं मेन रोड";
        }
        if (lower.contains("gandhi bazaar")) {
            return "kn".equals(lang) ? "ಗಾಂಧಿ ಬಜಾರ್ ಮುಖ್ಯ ರಸ್ತೆ, ಬಸವನಗುಡಿ" : "गांधी बाज़ार मेन रोड, बसवनागुड़ी";
        }
        return area;
    }

    public String localizedZoneLandmark(String landmark, Locale locale) {
        if (landmark == null) {
            return "";
        }
        String lang = locale != null ? locale.getLanguage() : "en";
        if ("en".equals(lang)) {
            return landmark;
        }
        String lower = landmark.trim().toLowerCase(Locale.ROOT);
        if (lower.contains("kr market")) {
            return "kn".equals(lang) ? "ಕೆ.ಆರ್. ಮಾರ್ಕೆಟ್ ಮುಖ್ಯ ಕಟ್ಟಡ ಮತ್ತು ಹೂವಿನ ಮಾರುಕಟ್ಟೆ" : "के.आर. मार्केट मुख्य भवन और फूल मंडी";
        }
        if (lower.contains("kempegowda bus station") || lower.contains("kbs")) {
            return "kn".equals(lang) ? "ಕೆಂಪೇಗೌಡ ಬಸ್ ನಿಲ್ದಾಣ (KBS) / ಮೆಜೆಸ್ಟಿಕ್ ಮೆಟ್ರೋ" : "केम्पेगौड़ा बस स्टेशन (KBS) / मैजेस्टिक मेट्रो";
        }
        if (lower.contains("bugle rock")) {
            return "kn".equals(lang) ? "ಬ್ಯೂಗಲ್ ರಾಕ್ ಉದ್ಯಾನವನ ಮತ್ತು ದೊಡ್ಡ ಬಸವನ ಗುಡಿ" : "ब्यूगल रॉक पार्क और डोड्डा बसवना गुड़ी";
        }
        if (lower.contains("jayanagar")) {
            return "kn".equals(lang) ? "ಜಯನಗರ 4ನೇ ಬ್ಲಾಕ್ ಶಾಪಿಂಗ್ ಕಾಂಪ್ಲೆಕ್ಸ್" : "जयनगर 4th ब्लॉक शॉपिंग कॉम्प्लेक्स";
        }
        if (lower.contains("gandhi bazaar")) {
            return "kn".equals(lang) ? "ಗಾಂಧಿ ಬಜಾರ್ ಹೂವು ಮತ್ತು ತರಕಾರಿ ಮಾರುಕಟ್ಟೆ ಬೀದಿ" : "गांधी बाज़ार फूल एवं सब्ज़ी मंडी मार्ग";
        }
        return landmark;
    }

    public String localizedZoneDescription(String description, Locale locale) {
        if (description == null) {
            return "";
        }
        String lang = locale != null ? locale.getLanguage() : "en";
        if ("en".equals(lang)) {
            return description;
        }
        String lower = description.trim().toLowerCase(Locale.ROOT);
        if (lower.contains("simulated demonstration microzone")) {
            String zoneLabel = "";
            if (lower.contains("kr market")) {
                zoneLabel = "kn".equals(lang) ? "ಕೆ.ಆರ್. ಮಾರ್ಕೆಟ್" : "के.आर. मार्केट";
            } else if (lower.contains("majestic")) {
                zoneLabel = "kn".equals(lang) ? "ಮೆಜೆಸ್ಟಿಕ್ KBS" : "मैजेस्टिक KBS";
            } else if (lower.contains("basavanagudi")) {
                zoneLabel = "kn".equals(lang) ? "ಬಸವನಗುಡಿ ಬ್ಯೂಗಲ್ ರಾಕ್" : "बसवनागुड़ी ब्यूगल रॉक";
            } else if (lower.contains("jayanagar")) {
                zoneLabel = "kn".equals(lang) ? "ಜಯನಗರ 4ನೇ ಬ್ಲಾಕ್" : "जयनगर 4th ब्लॉक";
            } else if (lower.contains("gandhi bazaar")) {
                zoneLabel = "kn".equals(lang) ? "ಗಾಂಧಿ ಬಜಾರ್" : "गांधी बाज़ार";
            }
            if ("kn".equals(lang)) {
                return zoneLabel + " ಗಾಗಿ ನಿಜವಾದ OSM/Wikipedia ನಿರ್ದೇಶಾಂಕಗಳಿಗೆ ಜೋಡಿಸಲಾದ ಪ್ರಾಯೋಗಿಕ ಪ್ರದರ್ಶನ ಸೂಕ್ಷ್ಮ-ವಲಯ (ಅಧಿಕೃತ BBMP ವ್ಯಾಪಾರ ವಲಯ ಗಡಿ ಅಲ್ಲ).";
            }
            return zoneLabel + " के लिए वास्तविक OSM/Wikipedia निर्देशांकों से जुड़ा सिम्युलेटेड डेमो माइक्रो-ज़ोन (आधिकारिक BBMP विक्रय सीमा नहीं)।";
        }
        return description;
    }

    public String localizedLevel(String level, Locale locale) {
        if (level == null || level.isBlank()) {
            return "";
        }
        String lang = locale != null ? locale.getLanguage() : "en";
        String key = level.trim().toUpperCase(Locale.ROOT);
        if ("kn".equals(lang)) {
            return switch (key) {
                case "HIGH" -> "ಹೆಚ್ಚು";
                case "MEDIUM" -> "ಮಧ್ಯಮ";
                case "LOW" -> "ಕಡಿಮೆ";
                case "RESTRICTED" -> "ನಿರ್ಬಂಧಿತ";
                case "UNKNOWN" -> "ತಿಳಿದಿಲ್ಲ";
                default -> level;
            };
        }
        if ("hi".equals(lang)) {
            return switch (key) {
                case "HIGH" -> "उच्च";
                case "MEDIUM" -> "मध्यम";
                case "LOW" -> "कम";
                case "RESTRICTED" -> "प्रतिबंधित";
                case "UNKNOWN" -> "अज्ञात";
                default -> level;
            };
        }
        return key;
    }
}
