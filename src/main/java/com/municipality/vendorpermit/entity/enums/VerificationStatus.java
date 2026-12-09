package com.municipality.vendorpermit.entity.enums;

public enum VerificationStatus {
    UNVERIFIED("Unverified", "असत्यापित", "ಪರಿಶೀಲಿಸಲಾಗಿಲ್ಲ"),
    VOUCHED("Vouched", "सत्यापित (विक्रेता समर्थन)", "ದೃಢೀಕರಿಸಲಾಗಿದೆ"),
    FIELD_VERIFIED("Field-verified", "फील्ड-सत्यापित", "ಕ್ಷೇತ್ರ-ಪರಿಶೀಲಿತ");

    private final String displayName;
    private final String hindiLabel;
    private final String kannadaLabel;

    VerificationStatus(String displayName, String hindiLabel, String kannadaLabel) {
        this.displayName = displayName;
        this.hindiLabel = hindiLabel;
        this.kannadaLabel = kannadaLabel;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getHindiLabel() {
        return hindiLabel;
    }

    public String getKannadaLabel() {
        return kannadaLabel;
    }
}
