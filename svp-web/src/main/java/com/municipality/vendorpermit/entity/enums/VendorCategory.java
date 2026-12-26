package com.municipality.vendorpermit.entity.enums;

public enum VendorCategory {
    VEGETABLES("Vegetables", "🥬", "सब्ज़ियाँ", "ತರಕಾರಿಗಳು"),
    FRUITS("Fruits", "🍎", "फल", "ಹಣ್ಣುಗಳು"),
    FOOD("Tea & Snacks", "☕", "चाय और नाश्ता", "ಚಹಾ ಮತ್ತು ತಿಂಡಿ"),
    CLOTHING("Clothes", "👕", "कपड़े", "ಬಟ್ಟೆ"),
    FLOWERS("Flowers", "💐", "फूल", "ಹೂವುಗಳು"),
    OTHER("Other", "📦", "अन्य", "ಇತರೆ");

    private final String displayName;
    private final String emoji;
    private final String hindiLabel;
    private final String kannadaLabel;

    VendorCategory(String displayName, String emoji, String hindiLabel, String kannadaLabel) {
        this.displayName = displayName;
        this.emoji = emoji;
        this.hindiLabel = hindiLabel;
        this.kannadaLabel = kannadaLabel;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getEmoji() {
        return emoji;
    }

    public String getHindiLabel() {
        return hindiLabel;
    }

    public String getKannadaLabel() {
        return kannadaLabel;
    }
}
