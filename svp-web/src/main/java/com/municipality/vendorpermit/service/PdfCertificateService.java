package com.municipality.vendorpermit.service;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.municipality.vendorpermit.entity.Microzone;
import com.municipality.vendorpermit.entity.Permit;
import com.municipality.vendorpermit.entity.Vendor;
import com.municipality.vendorpermit.exception.BusinessRuleException;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;

@Service
public class PdfCertificateService {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd MMM yyyy");

    private final String issuingAuthority;

    public PdfCertificateService(
            @Value("${app.issuing-authority:Municipal Street Vending Authority}") String issuingAuthority) {
        this.issuingAuthority = issuingAuthority;
    }

    public byte[] generateCertificatePdf(Vendor vendor, Permit permit, String verifyUrl) {
        if (permit == null || !permit.isCurrentlyValid()) {
            throw new BusinessRuleException(
                    "Certificate PDF is only available for approved vendors with an active, non-expired permit.");
        }

        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);

            PDFont notoRegular = loadFont(doc, "fonts/NotoSans-Regular.ttf");
            PDFont notoBold = loadFont(doc, "fonts/NotoSans-Bold.ttf");
            PDFont notoDevanagari = loadFont(doc, "fonts/NotoSansDevanagari-Regular.ttf");
            PDFont notoKannada = loadFont(doc, "fonts/NotoSansKannada-Regular.ttf");

            float pageWidth = PDRectangle.A4.getWidth();   // 595
            float pageHeight = PDRectangle.A4.getHeight(); // 842

            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                // Outer & inner official borders
                cs.setStrokingColor(new Color(15, 76, 129));
                cs.setLineWidth(3f);
                cs.addRect(22, 22, pageWidth - 44, pageHeight - 44);
                cs.stroke();

                cs.setStrokingColor(new Color(13, 148, 136));
                cs.setLineWidth(1.2f);
                cs.addRect(30, 30, pageWidth - 60, pageHeight - 60);
                cs.stroke();

                // Top header banner
                cs.setNonStrokingColor(new Color(15, 76, 129));
                cs.addRect(30, pageHeight - 135, pageWidth - 60, 105);
                cs.fill();

                cs.setNonStrokingColor(new Color(13, 148, 136));
                cs.addRect(30, pageHeight - 141, pageWidth - 60, 6);
                cs.fill();

                // Header text
                cs.setNonStrokingColor(Color.WHITE);
                drawLine(cs, 48, pageHeight - 62, 11f, issuingAuthority.toUpperCase(Locale.ROOT),
                        notoBold, notoRegular, notoDevanagari, notoKannada);
                drawLine(cs, 48, pageHeight - 88, 16.5f,
                        "Certificate of Street Vending / Vendor Identity",
                        notoBold, notoRegular, notoDevanagari, notoKannada);
                drawLine(cs, 48, pageHeight - 109, 10.5f,
                        "स्ट्रीट वेंडिंग प्रमाणपत्र / विक्रेता पहचान पत्र",
                        notoDevanagari, notoRegular, notoDevanagari, notoKannada);
                drawLine(cs, 48, pageHeight - 125, 10.5f,
                        "ಬೀದಿ ವ್ಯಾಪಾರ ಪ್ರಮಾಣಪತ್ರ / ವ್ಯಾಪಾರಿ ಗುರುತಿನ ಚೀಟಿ",
                        notoKannada, notoRegular, notoDevanagari, notoKannada);

                // Vendor Photo box (top-right inside body)
                float photoX = pageWidth - 165;
                float photoY = pageHeight - 300;
                float photoW = 115;
                float photoH = 132;
                cs.setStrokingColor(new Color(15, 76, 129));
                cs.setLineWidth(1.5f);
                cs.addRect(photoX, photoY, photoW, photoH);
                cs.stroke();

                boolean photoDrawn = false;
                if (vendor.hasPhoto()) {
                    try {
                        PDImageXObject photoImg = PDImageXObject.createFromByteArray(
                                doc, vendor.getPhotoData(), "vendor-photo");
                        cs.drawImage(photoImg, photoX + 2, photoY + 2, photoW - 4, photoH - 4);
                        photoDrawn = true;
                    } catch (Exception ignored) {
                        photoDrawn = false;
                    }
                }
                if (!photoDrawn) {
                    cs.setNonStrokingColor(new Color(100, 116, 139));
                    drawLine(cs, photoX + 18, photoY + 62, 10f, "VENDOR PHOTO",
                            notoBold, notoRegular, notoDevanagari, notoKannada);
                }

                // Active Status Pill
                cs.setNonStrokingColor(new Color(220, 252, 231));
                cs.addRect(48, pageHeight - 190, 225, 28);
                cs.fill();
                cs.setNonStrokingColor(new Color(21, 128, 61));
                drawLine(cs, 58, pageHeight - 172, 11.5f,
                        "STATUS: ACTIVE & AUTHORIZED",
                        notoBold, notoRegular, notoDevanagari, notoKannada);

                // Details rows
                float y = pageHeight - 222;
                float leftX = 48;
                float maxTextRight = photoX - 18;

                y = drawField(cs, leftX, y, maxTextRight,
                        "Vendor Name / नाम / ಹೆಸರು",
                        vendor.getUser().getName(),
                        notoBold, notoRegular, notoDevanagari, notoKannada);

                y = drawField(cs, leftX, y, maxTextRight,
                        "Vendor ID / विक्रेता आईडी / ವ್ಯಾಪಾರಿ ಐಡಿ",
                        vendor.getVendorCode(),
                        notoBold, notoRegular, notoDevanagari, notoKannada);

                y = drawField(cs, leftX, y, pageWidth - 48,
                        "Permit Number / परमिट संख्या / ಪರವಾನಗಿ ಸಂಖ್ಯೆ",
                        permit.getPermitNumber(),
                        notoBold, notoRegular, notoDevanagari, notoKannada);

                String catText = vendor.getCategory().getDisplayName()
                        + "  |  " + vendor.getCategory().getHindiLabel()
                        + "  |  " + vendor.getCategory().getKannadaLabel();
                y = drawField(cs, leftX, y, pageWidth - 48,
                        "Vendor Category / श्रेणी / ವರ್ಗ",
                        catText,
                        notoBold, notoRegular, notoDevanagari, notoKannada);

                String verText = vendor.getVerificationStatus().getDisplayName()
                        + "  |  " + vendor.getVerificationStatus().getHindiLabel()
                        + "  |  " + vendor.getVerificationStatus().getKannadaLabel();
                y = drawField(cs, leftX, y, pageWidth - 48,
                        "Verification / सत्यापन / ಪರಿಶೀಲನೆ",
                        verText,
                        notoBold, notoRegular, notoDevanagari, notoKannada);

                Microzone zone = permit.getMicrozone();
                String slotDisplay = permit.getRawSlotNo() != null ? permit.getRawSlotNo() : permit.getSpotNumber();
                y = drawField(cs, leftX, y, pageWidth - 48,
                        "Allotted Microzone & Spot / आवंटित क्षेत्र व स्थान / ಹಂಚಿಕೆಯಾದ ವಲಯ",
                        zone.getCode() + " - " + zone.getName() + "   (Slot: " + slotDisplay + ")",
                        notoBold, notoRegular, notoDevanagari, notoKannada);

                if (permit.getShift() != null && !permit.getShift().isBlank()) {
                    y = drawField(cs, leftX, y, pageWidth - 48,
                            "Authorised Shift / अधिकृत पाली / ಅಧಿಕೃತ ಪಾಳಿ",
                            permit.getShift(),
                            notoBold, notoRegular, notoDevanagari, notoKannada);
                }

                StringBuilder loc = new StringBuilder(zone.getArea());
                String landmark = permit.getSpotLandmark() != null && !permit.getSpotLandmark().isBlank()
                        ? permit.getSpotLandmark() : zone.getLandmark();
                if (landmark != null && !landmark.isBlank()) {
                    loc.append(" | Landmark: ").append(landmark);
                }
                Double lat = permit.getSpotLatitude() != null ? permit.getSpotLatitude() : zone.getLatitude();
                Double lon = permit.getSpotLongitude() != null ? permit.getSpotLongitude() : zone.getLongitude();
                if (lat != null && lon != null) {
                    loc.append(String.format(Locale.US, " (%.5f, %.5f)", lat, lon));
                }
                y = drawField(cs, leftX, y, pageWidth - 48,
                        "Location & Coordinates / स्थान और निर्देशांक / ಸ್ಥಳ ಮತ್ತು ನಿರ್ದೇಶಾಂಕಗಳು",
                        loc.toString(),
                        notoBold, notoRegular, notoDevanagari, notoKannada);

                y = drawField(cs, leftX, y, pageWidth - 48,
                        "Valid From & Valid To / वैधता अवधि / ಮಾನ್ಯತೆ ಅವಧಿ",
                        permit.getIssueDate().format(DATE_FMT) + "   to   " + permit.getExpiryDate().format(DATE_FMT),
                        notoBold, notoRegular, notoDevanagari, notoKannada);

                drawField(cs, leftX, y, pageWidth - 48,
                        "Issuing Authority / जारीकर्ता प्राधिकरण / ವಿತರಿಸುವ ಪ್ರಾಧಿಕಾರ",
                        issuingAuthority,
                        notoBold, notoRegular, notoDevanagari, notoKannada);

                // Divider line above QR footer
                float footerTop = 175;
                cs.setStrokingColor(new Color(203, 213, 225));
                cs.setLineWidth(1f);
                cs.moveTo(48, footerTop);
                cs.lineTo(pageWidth - 48, footerTop);
                cs.stroke();

                // QR Code
                byte[] qrBytes = generateQrPng(verifyUrl, 130);
                PDImageXObject qrImage = PDImageXObject.createFromByteArray(doc, qrBytes, "verify-qr");
                cs.drawImage(qrImage, 48, 42, 118, 118);

                cs.setNonStrokingColor(new Color(15, 76, 129));
                drawLine(cs, 182, 135, 11.5f, "Scan QR Code to Verify Live Permit Status",
                        notoBold, notoRegular, notoDevanagari, notoKannada);

                cs.setNonStrokingColor(new Color(51, 65, 85));
                drawLine(cs, 182, 115, 9.5f,
                        "ऑनलाइन सत्यापन के लिए QR कोड स्कैन करें",
                        notoDevanagari, notoRegular, notoDevanagari, notoKannada);
                drawLine(cs, 182, 98, 9.5f,
                        "ಆನ್‌ಲೈನ್ ಪರಿಶೀಲನೆಗಾಗಿ QR ಕೋಡ್ ಸ್ಕ್ಯಾನ್ ಮಾಡಿ",
                        notoKannada, notoRegular, notoDevanagari, notoKannada);
                drawLine(cs, 182, 76, 8.8f,
                        "Verify URL: " + verifyUrl,
                        notoRegular, notoRegular, notoDevanagari, notoKannada);
                drawLine(cs, 182, 56, 8.5f,
                        "Display this certificate clearly at your vending cart/stall during operating hours.",
                        notoRegular, notoRegular, notoDevanagari, notoKannada);
            }

            doc.save(out);
            return out.toByteArray();
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to generate PDF certificate.", ex);
        }
    }

    private float drawField(PDPageContentStream cs, float x, float y, float maxRight,
                            String label, String value,
                            PDFont bold, PDFont regular, PDFont devanagari, PDFont kannada) throws IOException {
        cs.setNonStrokingColor(new Color(82, 98, 119));
        drawLine(cs, x, y, 9.2f, label, bold, regular, devanagari, kannada);

        cs.setNonStrokingColor(new Color(15, 23, 42));
        String safeVal = value != null && !value.isBlank() ? value : "-";
        float maxWidth = Math.max(180f, maxRight - x);
        if (safeVal.length() > 75 && maxWidth < 400f) {
            safeVal = safeVal.substring(0, 72) + "...";
        }
        drawLine(cs, x, y - 16, 12.2f, safeVal, bold, regular, devanagari, kannada);
        return y - 44;
    }

    private void drawLine(PDPageContentStream cs, float x, float y, float fontSize, String text,
                          PDFont primary, PDFont latinFallback, PDFont devanagari, PDFont kannada) throws IOException {
        if (text == null || text.isEmpty()) {
            return;
        }
        cs.beginText();
        cs.newLineAtOffset(x, y);

        StringBuilder run = new StringBuilder();
        PDFont currentFont = null;

        int i = 0;
        while (i < text.length()) {
            int cp = text.codePointAt(i);
            int charCount = Character.charCount(cp);
            String ch = text.substring(i, i + charCount);

            PDFont targetFont = pickFontForChar(cp, ch, primary, latinFallback, devanagari, kannada);
            if (targetFont == null) {
                i += charCount;
                continue;
            }
            if (currentFont == null) {
                currentFont = targetFont;
            }
            if (targetFont != currentFont) {
                cs.setFont(currentFont, fontSize);
                cs.showText(run.toString());
                run.setLength(0);
                currentFont = targetFont;
            }
            run.append(ch);
            i += charCount;
        }

        if (run.length() > 0 && currentFont != null) {
            cs.setFont(currentFont, fontSize);
            cs.showText(run.toString());
        }
        cs.endText();
    }

    private PDFont pickFontForChar(int cp, String ch,
                                   PDFont primary, PDFont latinFallback, PDFont devanagari, PDFont kannada) {
        if (Character.isISOControl(cp)) {
            return null;
        }
        Character.UnicodeBlock block = Character.UnicodeBlock.of(cp);
        if (block == Character.UnicodeBlock.DEVANAGARI || block == Character.UnicodeBlock.DEVANAGARI_EXTENDED) {
            return canEncode(devanagari, ch) ? devanagari : null;
        }
        if (block == Character.UnicodeBlock.KANNADA) {
            return canEncode(kannada, ch) ? kannada : null;
        }
        if (canEncode(primary, ch)) {
            return primary;
        }
        if (canEncode(latinFallback, ch)) {
            return latinFallback;
        }
        if (canEncode(devanagari, ch)) {
            return devanagari;
        }
        if (canEncode(kannada, ch)) {
            return kannada;
        }
        return null;
    }

    private boolean canEncode(PDFont font, String ch) {
        try {
            font.encode(ch);
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    private PDFont loadFont(PDDocument doc, String classpathLocation) throws IOException {
        ClassPathResource res = new ClassPathResource(classpathLocation);
        try (InputStream is = res.getInputStream()) {
            return PDType0Font.load(doc, is, true);
        }
    }

    private byte[] generateQrPng(String content, int size) {
        try {
            QRCodeWriter writer = new QRCodeWriter();
            BitMatrix matrix = writer.encode(content, BarcodeFormat.QR_CODE, size, size,
                    Map.of(EncodeHintType.MARGIN, 1));
            BufferedImage image = MatrixToImageWriter.toBufferedImage(matrix);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ImageIO.write(image, "PNG", baos);
            return baos.toByteArray();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to generate QR code.", ex);
        }
    }
}
