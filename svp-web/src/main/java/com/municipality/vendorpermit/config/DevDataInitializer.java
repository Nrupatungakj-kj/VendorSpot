package com.municipality.vendorpermit.config;

import com.municipality.vendorpermit.entity.Complaint;
import com.municipality.vendorpermit.entity.Microzone;
import com.municipality.vendorpermit.entity.Permit;
import com.municipality.vendorpermit.entity.PermitApplication;
import com.municipality.vendorpermit.entity.User;
import com.municipality.vendorpermit.entity.Vendor;
import com.municipality.vendorpermit.entity.VendorVouch;
import com.municipality.vendorpermit.entity.Violation;
import com.municipality.vendorpermit.entity.enums.ApplicationStatus;
import com.municipality.vendorpermit.entity.enums.ComplaintStatus;
import com.municipality.vendorpermit.entity.enums.ComplaintType;
import com.municipality.vendorpermit.entity.enums.FineStatus;
import com.municipality.vendorpermit.entity.enums.PermitStatus;
import com.municipality.vendorpermit.entity.enums.Role;
import com.municipality.vendorpermit.entity.enums.VendorCategory;
import com.municipality.vendorpermit.entity.enums.VerificationStatus;
import com.municipality.vendorpermit.entity.enums.ViolationType;
import com.municipality.vendorpermit.entity.enums.ZoneStatus;
import com.municipality.vendorpermit.repository.ComplaintRepository;
import com.municipality.vendorpermit.repository.MicrozoneRepository;
import com.municipality.vendorpermit.repository.PermitApplicationRepository;
import com.municipality.vendorpermit.repository.PermitRepository;
import com.municipality.vendorpermit.repository.UserRepository;
import com.municipality.vendorpermit.repository.VendorRepository;
import com.municipality.vendorpermit.repository.VendorVouchRepository;
import com.municipality.vendorpermit.repository.ViolationRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;

@Component
@Profile("dev")
public class DevDataInitializer implements CommandLineRunner {

    private final UserRepository userRepository;
    private final VendorRepository vendorRepository;
    private final VendorVouchRepository vouchRepository;
    private final MicrozoneRepository microzoneRepository;
    private final PermitApplicationRepository applicationRepository;
    private final PermitRepository permitRepository;
    private final ViolationRepository violationRepository;
    private final ComplaintRepository complaintRepository;
    private final PasswordEncoder passwordEncoder;

    public DevDataInitializer(UserRepository userRepository,
                              VendorRepository vendorRepository,
                              VendorVouchRepository vouchRepository,
                              MicrozoneRepository microzoneRepository,
                              PermitApplicationRepository applicationRepository,
                              PermitRepository permitRepository,
                              ViolationRepository violationRepository,
                              ComplaintRepository complaintRepository,
                              PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.vendorRepository = vendorRepository;
        this.vouchRepository = vouchRepository;
        this.microzoneRepository = microzoneRepository;
        this.applicationRepository = applicationRepository;
        this.permitRepository = permitRepository;
        this.violationRepository = violationRepository;
        this.complaintRepository = complaintRepository;
        this.passwordEncoder = passwordEncoder;
    }

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(DevDataInitializer.class);

    @Override
    @Transactional
    public void run(String... args) {
        log.info("DevDataInitializer: starting...");
        if (userRepository.count() > 0) {
            log.info("DevDataInitializer: already seeded.");
            return;
        }

        User admin = userRepository.save(new User(
                "Priya Nair", "admin@municipality.gov", "9000100001",
                passwordEncoder.encode("Admin@123"), Role.ADMIN));

        User inspector = userRepository.save(new User(
                "Vikram Rao", "inspector@municipality.gov", "9000100002",
                passwordEncoder.encode("Inspector@123"), Role.INSPECTOR));

        userRepository.save(new User(
                "Ananya Hegde", "volunteer@municipality.gov", "9000100003",
                passwordEncoder.encode("Volunteer@123"), Role.VOLUNTEER));

        Microzone zoneA = microzoneRepository.save(new Microzone(
                "MZ-A", "Central Station Plaza", "Ward 1 - Railway Forecourt",
                "Station Main Road, Platform 1 Exit", "Main Railway Gate",
                12.9767, 77.5713, 2,
                Set.of(VendorCategory.FOOD, VendorCategory.FRUITS, VendorCategory.FLOWERS),
                ZoneStatus.ACTIVE,
                "High-footfall commuter plaza; capacity capped at 2 stalls for pedestrian safety."));

        Microzone zoneB = microzoneRepository.save(new Microzone(
                "MZ-B", "Green Market Promenade", "Ward 3 - Civic Park East",
                "East Park Boulevard", "Municipal Park Gate",
                12.9716, 77.5946, 8,
                Set.of(VendorCategory.VEGETABLES, VendorCategory.FRUITS, VendorCategory.FLOWERS),
                ZoneStatus.ACTIVE,
                "Shaded morning & evening produce market lane."));

        Microzone zoneC = microzoneRepository.save(new Microzone(
                "MZ-C", "Heritage Bazaar Lane", "Ward 5 - Old Town Square",
                "Clock Tower Pedestrian Street", "Old Clock Tower",
                12.9610, 77.5840, 6,
                Set.of(VendorCategory.CLOTHING, VendorCategory.OTHER),
                ZoneStatus.ACTIVE,
                "Designated pedestrian lane for textiles, crafts, and general merchandise."));

        microzoneRepository.save(new Microzone(
                "MZ-D", "Riverfront Food Court", "Ward 2 - Waterfront Walk",
                "Waterfront Walk North", "Riverfront Promenade",
                12.9815, 77.6050, 5,
                Set.of(VendorCategory.FOOD, VendorCategory.OTHER),
                ZoneStatus.ACTIVE,
                "Evening culinary & beverage vending microzone with waste bins."));

        // Vendors login via Mobile + 4-digit PIN (1234) OR Email + 1234
        Vendor ravi = createVendor("VND-2026-10001", "Ravi Sharma", "ravi.sharma@vendor.com", "9811100011",
                "NID-2026-0101", VendorCategory.FOOD, "Sharma Hot Snacks",
                "Ward 1 - Railway Station & Forecourt", "Main Railway Gate",
                12.9765, 77.5710, VerificationStatus.FIELD_VERIFIED, inspector, 15, 76, 129);

        Vendor meena = createVendor("VND-2026-10002", "Meena Patel", "meena.patel@vendor.com", "9811100022",
                "NID-2026-0202", VendorCategory.FRUITS, "Fresh Orchard Cart",
                "Ward 1 - Railway Station & Forecourt", "Central Bus Terminal",
                12.9772, 77.5720, VerificationStatus.VOUCHED, null, 13, 148, 136);

        Vendor arjun = createVendor("VND-2026-10003", "Arjun Verma", "arjun.verma@vendor.com", "9811100033",
                null, VendorCategory.FOOD, "Verma Tea & Tiffin",
                "Ward 1 - Railway Station & Forecourt", "Main Railway Gate",
                12.9760, 77.5705, VerificationStatus.UNVERIFIED, null, 180, 83, 9);

        Vendor fatima = createVendor("VND-2026-10004", "Fatima Begum", "fatima.begum@vendor.com", "9811100044",
                "NID-2026-0404", VendorCategory.VEGETABLES, "Green Leaf Produce",
                "Ward 3 - Civic Park & Green Market", "Municipal Park Gate",
                12.9718, 77.5949, VerificationStatus.FIELD_VERIFIED, inspector, 21, 128, 61);

        Vendor kabir = createVendor("VND-2026-10005", "Kabir Das", "kabir.das@vendor.com", "9811100055",
                null, VendorCategory.CLOTHING, "Kabir Cotton Wear",
                "Ward 5 - Old Town & Heritage Bazaar", "Old Clock Tower",
                12.9612, 77.5842, VerificationStatus.UNVERIFIED, null, 109, 40, 217);

        // Seed 2 vouches for Meena so VOUCHED matches vouch records
        vouchRepository.save(new VendorVouch(ravi, meena));
        vouchRepository.save(new VendorVouch(fatima, meena));

        PermitApplication raviApp = createApplication(
                ravi, zoneA, "Compact stainless-steel snack cart with solar lamp and covered waste bin.",
                "ravi-id-proof.txt", ApplicationStatus.APPROVED, null,
                "Verified documents and hygiene checklist. Allotted Spot MZ-A-01.", admin);
        LocalDate raviIssue = LocalDate.now().minusDays(60);
        Permit raviPermit = createPermit(
                "SVP-2026-100001", ravi, zoneA, "MZ-A-01",
                raviIssue, raviIssue.plusYears(1), PermitStatus.ACTIVE, raviApp);

        PermitApplication meenaApp = createApplication(
                meena, zoneA, "Seasonal fruit handcart with digital weighing scale.",
                "meena-id-proof.txt", ApplicationStatus.APPROVED, null,
                "Approved for Station Plaza fruit stall.", admin);
        LocalDate meenaExpiry = LocalDate.now().plusDays(14);
        createPermit(
                "SVP-2026-100002", meena, zoneA, "MZ-A-02",
                meenaExpiry.minusYears(1), meenaExpiry, PermitStatus.ACTIVE, meenaApp);

        createApplication(
                arjun, zoneA, "Morning tea kettle & steamed snacks pushcart.",
                null, ApplicationStatus.WAITLISTED, 1,
                "Zone MZ-A is currently at capacity (2/2). Placed at Waitlist #1.", admin);

        PermitApplication fatimaApp = createApplication(
                fatima, zoneB, "Fresh local vegetables wooden stall (6ft x 4ft).",
                "fatima-id-proof.txt", ApplicationStatus.APPROVED, null,
                "Approved for Green Market Promenade.", admin);
        LocalDate fatimaIssue = LocalDate.now().minusDays(20);
        createPermit(
                "SVP-2026-100003", fatima, zoneB, "MZ-B-01",
                fatimaIssue, fatimaIssue.plusYears(1), PermitStatus.ACTIVE, fatimaApp);

        createApplication(
                kabir, zoneC, "Foldable garment rack for handloom shirts and scarves.",
                null, ApplicationStatus.PENDING, null, null, null);

        Violation violation = new Violation();
        violation.setVendor(ravi);
        violation.setPermit(raviPermit);
        violation.setInspectedZone(zoneA);
        violation.setRecordedBy(inspector);
        violation.setViolationType(ViolationType.ENCROACHMENT);
        violation.setFineAmount(new BigDecimal("25.00"));
        violation.setFineStatus(FineStatus.UNPAID);
        violation.setRemarks("Display crates placed 1.5 feet beyond marked boundary of Spot MZ-A-01.");
        violationRepository.save(violation);

        Complaint appeal = new Complaint();
        appeal.setVendor(ravi);
        appeal.setType(ComplaintType.APPEAL);
        appeal.setSubject("Appeal regarding Spot MZ-A-01 boundary marking");
        appeal.setDescription("The chalk marking near the east pillar faded after yesterday's rain.");
        appeal.setStatus(ComplaintStatus.IN_REVIEW);
        appeal.setAdminResponse("Public works team scheduled to repaint MZ-A spot lines this week.");
        appeal.setResolvedBy(admin);
        complaintRepository.save(appeal);

        Complaint complaint = new Complaint();
        complaint.setVendor(meena);
        complaint.setType(ComplaintType.COMPLAINT);
        complaint.setSubject("Streetlight outage near Spot MZ-A-02");
        complaint.setDescription("Pole #4 near the north exit has been flickering after 7 PM.");
        complaint.setStatus(ComplaintStatus.OPEN);
        complaintRepository.save(complaint);
        log.info("DevDataInitializer: completed seeding successfully.");
    }

    private Vendor createVendor(String vendorCode, String name, String email, String phone, String idNumber,
                                VendorCategory category, String businessName, String ward, String landmark,
                                Double lat, Double lon, VerificationStatus verificationStatus,
                                User registeredBy, int r, int g, int b) {
        User user = userRepository.save(new User(
                name, email, phone, passwordEncoder.encode("1234"), Role.VENDOR));
        Vendor v = new Vendor(user, vendorCode, idNumber, category, businessName, ward);
        v.setWard(ward);
        v.setLandmark(landmark);
        v.setLatitude(lat);
        v.setLongitude(lon);
        v.setVerificationStatus(verificationStatus);
        v.setRegisteredByUser(registeredBy);
        v.setPhotoData(generateAvatarPng(r, g, b));
        v.setPhotoContentType("image/png");
        return vendorRepository.save(v);
    }

    private PermitApplication createApplication(Vendor vendor, Microzone zone, String stallDetails,
                                                  String originalDocName, ApplicationStatus status,
                                                  Integer waitlistPos, String remarks, User reviewer) {
        PermitApplication app = new PermitApplication();
        app.setVendor(vendor);
        app.setPreferredZone(zone);
        app.setStallDetails(stallDetails);
        if (originalDocName != null) {
            app.setDocumentOriginalName(originalDocName);
            app.setDocumentContentType("text/plain");
            app.setDocumentData(("Verification Document for " + vendor.getUser().getName()
                    + " (" + vendor.getVendorCode() + ")").getBytes(StandardCharsets.UTF_8));
        }
        app.setStatus(status);
        app.setWaitlistPosition(waitlistPos);
        app.setAdminRemarks(remarks);
        if (reviewer != null) {
            app.setReviewedBy(reviewer);
            app.setReviewedAt(LocalDateTime.now().minusDays(1));
        }
        return applicationRepository.save(app);
    }

    private Permit createPermit(String permitNumber, Vendor vendor, Microzone zone, String spotNumber,
                                LocalDate issueDate, LocalDate expiryDate, PermitStatus status,
                                PermitApplication app) {
        Permit permit = new Permit();
        permit.setPermitNumber(permitNumber);
        permit.setVendor(vendor);
        permit.setMicrozone(zone);
        permit.setSpotNumber(spotNumber);
        permit.setSpotAddress(zone.getAddress());
        permit.setSpotLandmark(zone.getLandmark());
        permit.setSpotLatitude(zone.getLatitude());
        permit.setSpotLongitude(zone.getLongitude());
        permit.setIssueDate(issueDate);
        permit.setExpiryDate(expiryDate);
        permit.setStatus(status);
        permit.setApplication(app);
        return permitRepository.save(permit);
    }

    private byte[] generateAvatarPng(int r, int g, int b) {
        int width = 96;
        int height = 108;
        try {
            ByteArrayOutputStream raw = new ByteArrayOutputStream();
            for (int y = 0; y < height; y++) {
                raw.write(0); // filter type None
                for (int x = 0; x < width; x++) {
                    int dx = x - (width / 2);
                    int dyHead = y - 34;
                    int dyBody = y - 92;
                    boolean inHead = (dx * dx + dyHead * dyHead) <= 18 * 18;
                    boolean inBody = (y >= 62 && (dx * dx) / 900.0 + (dyBody * dyBody) / 900.0 <= 1.0);
                    if (inHead || inBody) {
                        raw.write(235);
                        raw.write(242);
                        raw.write(250);
                    } else {
                        raw.write(r);
                        raw.write(g);
                        raw.write(b);
                    }
                }
            }
            ByteArrayOutputStream compressed = new ByteArrayOutputStream();
            try (DeflaterOutputStream dos = new DeflaterOutputStream(compressed)) {
                dos.write(raw.toByteArray());
            }
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            png.write(new byte[]{(byte) 137, 80, 78, 71, 13, 10, 26, 10});

            ByteArrayOutputStream ihdr = new ByteArrayOutputStream();
            DataOutputStream ihdrOut = new DataOutputStream(ihdr);
            ihdrOut.writeInt(width);
            ihdrOut.writeInt(height);
            ihdrOut.writeByte(8); // bit depth
            ihdrOut.writeByte(2); // RGB
            ihdrOut.writeByte(0);
            ihdrOut.writeByte(0);
            ihdrOut.writeByte(0);
            writeChunk(png, "IHDR", ihdr.toByteArray());
            writeChunk(png, "IDAT", compressed.toByteArray());
            writeChunk(png, "IEND", new byte[0]);
            return png.toByteArray();
        } catch (IOException ex) {
            return null;
        }
    }

    private void writeChunk(ByteArrayOutputStream out, String type, byte[] data) throws IOException {
        DataOutputStream dos = new DataOutputStream(out);
        dos.writeInt(data.length);
        byte[] typeBytes = type.getBytes(StandardCharsets.US_ASCII);
        dos.write(typeBytes);
        dos.write(data);
        CRC32 crc = new CRC32();
        crc.update(typeBytes);
        crc.update(data);
        dos.writeInt((int) crc.getValue());
    }
}
