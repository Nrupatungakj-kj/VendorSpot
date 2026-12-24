
package com.svp.service;

import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import com.svp.dao.ApplicationDao;
import com.svp.model.ApplicationSubmissionResult;
import com.svp.model.Choice;
import com.svp.model.Shift;
import com.svp.util.Db;
import com.svp.util.TestDbGuard;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(TestDbGuard.class)
class ApplicationServiceIntegrationTest {

    private final List<Integer> createdVendorIds = new ArrayList<>();

    @AfterEach
    void cleanUp() throws SQLException {
        // Delete test vendors and their applications.
        // Audit records remain because audit_log is append-only.
        try (Connection c = Db.get();
             PreparedStatement ps = c.prepareStatement(
                     "DELETE FROM users WHERE user_id = ?")) {

            for (int vendorId : createdVendorIds) {
                ps.setInt(1, vendorId);
                ps.executeUpdate();
            }
        }
    }
@Test
void shouldPreventConcurrentDuplicateApplications() throws Exception {

    int vendorId = createVerifiedVendor();

    List<Choice> choices = List.of(
            new Choice(1, Shift.MORNING)
    );

    ExecutorService executor = Executors.newFixedThreadPool(2);

    try {
        CyclicBarrier barrier = new CyclicBarrier(2);

        Future<ApplicationSubmissionResult> resultA =
                executor.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);

                    return ApplicationService.submit(
                            vendorId, 1, 1, choices
                    );
                });

        Future<ApplicationSubmissionResult> resultB =
                executor.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);

                    return ApplicationService.submit(
                            vendorId, 1, 1, choices
                    );
                });

        ApplicationSubmissionResult outcomeA =
                resultA.get(15, TimeUnit.SECONDS);

        ApplicationSubmissionResult outcomeB =
                resultB.get(15, TimeUnit.SECONDS);

        // Exactly one request must succeed.
        int successfulSubmissions = 0;

        if (outcomeA.submitted()) {
            successfulSubmissions++;
        }

        if (outcomeB.submitted()) {
            successfulSubmissions++;
        }

        assertEquals(1, successfulSubmissions);

        // The unsuccessful request must receive a duplicate response.
        ApplicationSubmissionResult rejected =
                outcomeA.submitted() ? outcomeB : outcomeA;

        assertFalse(rejected.submitted());

        assertEquals(
                "DUPLICATE_APPLICATION",
                rejected.eligibility().reasonCode()
        );

        try (Connection c = Db.get()) {

            // Exactly one application must exist.
            assertTrue(ApplicationDao.hasApplication(
                    c, vendorId, 1
            ));

            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT COUNT(*)
                    FROM application
                    WHERE vendor_id = ?
                      AND window_id = 1
                    """)) {

                ps.setInt(1, vendorId);

                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals(1, rs.getInt(1));
                }
            }

            // Exactly one submission audit record must exist.
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT COUNT(*)
                    FROM audit_log
                    WHERE entity_type = 'APPLICATION'
                      AND actor_id = ?
                      AND new_status = 'SUBMITTED'
                    """)) {

                ps.setInt(1, vendorId);

                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals(1, rs.getInt(1));
                }
            }
        }

        System.out.println(
                "Concurrent application submission test passed. "
                + "Exactly one application was created."
        );

    } finally {
    executor.shutdownNow();

    if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
        throw new IllegalStateException(
                "Application test threads did not terminate."
        );
    }
}
}
    @Test
    void shouldSubmitApplicationSuccessfully() throws Exception {
        int vendorId = createVerifiedVendor();

        List<Choice> choices = List.of(
                new Choice(1, Shift.MORNING),
                new Choice(2, Shift.EVENING)
        );

        ApplicationSubmissionResult result =
                ApplicationService.submit(vendorId, 1, 1, choices);

        assertTrue(result.submitted());
        assertNotNull(result.appId());
        assertTrue(result.eligibility().eligible());

        try (Connection c = Db.get()) {

            // Verify preferred zone and application status.
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT status, preferred_zone_id
                    FROM application
                    WHERE app_id = ?
                    """)) {

                ps.setLong(1, result.appId());

                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals("SUBMITTED", rs.getString("status"));
                    assertEquals(1, rs.getInt("preferred_zone_id"));
                }
            }

            // Verify ranked choices.
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT rank_no, slot_id, shift
                    FROM application_choice
                    WHERE app_id = ?
                    ORDER BY rank_no
                    """)) {

                ps.setLong(1, result.appId());

                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals(1, rs.getInt("rank_no"));
                    assertEquals(1, rs.getInt("slot_id"));
                    assertEquals("MORNING", rs.getString("shift"));

                    assertTrue(rs.next());
                    assertEquals(2, rs.getInt("rank_no"));
                    assertEquals(2, rs.getInt("slot_id"));
                    assertEquals("EVENING", rs.getString("shift"));

                    assertFalse(rs.next());
                }
            }

            // Verify audit record.
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT COUNT(*)
                    FROM audit_log
                    WHERE entity_type = 'APPLICATION'
                      AND entity_id = ?
                      AND actor_id = ?
                      AND new_status = 'SUBMITTED'
                    """)) {

                ps.setLong(1, result.appId());
                ps.setInt(2, vendorId);

                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals(1, rs.getInt(1));
                }
            }
        }
    }

    @Test
    void shouldRejectDuplicateApplication() throws Exception {
        int vendorId = createVerifiedVendor();

        List<Choice> choices = List.of(
                new Choice(1, Shift.MORNING)
        );

        ApplicationSubmissionResult first =
                ApplicationService.submit(vendorId, 1, 1, choices);

        assertTrue(first.submitted());

        ApplicationSubmissionResult second =
                ApplicationService.submit(vendorId, 1, 1, choices);

        assertFalse(second.submitted());
        assertEquals(
                "DUPLICATE_APPLICATION",
                second.eligibility().reasonCode()
        );
    }

    @Test
    void shouldRollbackApplicationWhenChoiceInsertionFails()
            throws Exception {

        int vendorId = createVerifiedVendor();

        // Slot ID 999999 does not exist.
        List<Choice> invalidChoices = List.of(
                new Choice(999999, Shift.MORNING)
        );

        assertThrows(SQLException.class, () ->
                ApplicationService.submit(
                        vendorId, 1, 1, invalidChoices
                )
        );

        try (Connection c = Db.get()) {

            // The application must have been rolled back.
            assertFalse(
                    ApplicationDao.hasApplication(c, vendorId, 1)
            );

            // Its audit record must also have been rolled back.
            try (PreparedStatement ps = c.prepareStatement("""
                    SELECT COUNT(*)
                    FROM audit_log
                    WHERE actor_id = ?
                      AND entity_type = 'APPLICATION'
                    """)) {

                ps.setInt(1, vendorId);

                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals(0, rs.getInt(1));
                }
            }
        }
    }

    private int createVerifiedVendor() throws SQLException {

        String uniqueEmail =
                "integration-" + UUID.randomUUID() + "@example.com";

        try (Connection c = Db.get()) {
            c.setAutoCommit(false);

            try {
                int vendorId;

                String userSql = """
                        INSERT INTO users
                            (full_name, email, password_hash, role)
                        VALUES (?, ?, ?, 'VENDOR')
                        """;

                try (PreparedStatement ps = c.prepareStatement(
                        userSql, Statement.RETURN_GENERATED_KEYS)) {

                    ps.setString(1, "Integration Test Vendor");
                    ps.setString(2, uniqueEmail);
                    ps.setString(3, "test-password-hash");

                    ps.executeUpdate();

                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        if (!keys.next()) {
                            throw new SQLException(
                                    "Could not create test vendor."
                            );
                        }

                        vendorId = keys.getInt(1);
                    }
                }

                String profileSql = """
                        INSERT INTO vendor_profile
                            (vendor_id, phone, business_name,
                             category, verification)
                        VALUES (?, ?, ?, ?, 'VERIFIED')
                        """;

                try (PreparedStatement ps = c.prepareStatement(profileSql)) {
                    ps.setInt(1, vendorId);
                    ps.setString(2, "9999999999");
                    ps.setString(3, "Integration Test Shop");
                    ps.setString(4, "Fruits & vegetables");
                    ps.executeUpdate();
                }

                c.commit();
                createdVendorIds.add(vendorId);

                return vendorId;

            } catch (SQLException | RuntimeException e) {
                try {
                    c.rollback();
                } catch (SQLException rollbackError) {
                    e.addSuppressed(rollbackError);
                }

                throw e;
            }
        }
    }

    @Test
    void shouldPersistApplicationChoicesStallDetailsDocumentAndAuditAtomically() throws Exception {
        int vendorId = createVerifiedVendor();
        byte[] pdfBytes = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        List<Choice> choices = List.of(
                new Choice(1, Shift.MORNING),
                new Choice(2, Shift.EVENING)
        );

        ApplicationSubmissionResult result = ApplicationService.submit(
                vendorId, 1, 1, choices,
                "Fresh produce cart with umbrella",
                "stall-proof.pdf",
                "application/pdf",
                pdfBytes
        );

        assertTrue(result.submitted());
        assertNotNull(result.appId());

        try (Connection c = Db.get()) {
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT stall_details, document_original_name, document_content_type, document_data FROM application WHERE app_id = ?")) {
                ps.setLong(1, result.appId());
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals("Fresh produce cart with umbrella", rs.getString("stall_details"));
                    assertEquals("stall-proof.pdf", rs.getString("document_original_name"));
                    assertEquals("application/pdf", rs.getString("document_content_type"));
                    assertArrayEquals(pdfBytes, rs.getBytes("document_data"));
                }
            }
            try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM application_choice WHERE app_id = ?")) {
                ps.setLong(1, result.appId());
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals(2, rs.getInt(1));
                }
            }
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT COUNT(*) FROM audit_log WHERE entity_type = 'APPLICATION' AND entity_id = ? AND new_status = 'SUBMITTED'")) {
                ps.setLong(1, result.appId());
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals(1, rs.getInt(1));
                }
            }
        }
    }

    @Test
    void shouldRejectInvalidStallDetailsOrSpoofedDocumentBytes() throws Exception {
        int vendorId = createVerifiedVendor();
        List<Choice> choices = List.of(new Choice(1, Shift.MORNING));

        assertThrows(IllegalArgumentException.class, () ->
                ApplicationService.submit(vendorId, 1, 1, choices, "x".repeat(501), null, null, null));

        assertThrows(IllegalArgumentException.class, () ->
                ApplicationService.submit(vendorId, 1, 1, choices, "Valid stall", "big.txt", "text/plain",
                        new byte[ApplicationService.MAX_DOCUMENT_BYTES + 1]));

        assertThrows(IllegalArgumentException.class, () ->
                ApplicationService.submit(vendorId, 1, 1, choices, "Valid stall", "fake.pdf", "application/pdf",
                        "NOT_A_PDF".getBytes(java.nio.charset.StandardCharsets.UTF_8)));

        assertThrows(IllegalArgumentException.class, () ->
                ApplicationService.submit(vendorId, 1, 1, choices, "Valid stall", "../evil.txt", "text/plain",
                        "hello".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    @Test
    void shouldRollbackApplicationAndChoicesWhenMetadataUpdateFails() throws Exception {
        int vendorId = createVerifiedVendor();
        List<Choice> choices = List.of(new Choice(1, Shift.MORNING));

        try (Connection c = Db.get(); Statement st = c.createStatement()) {
            st.execute("""
                    CREATE TRIGGER trg_test_fail_app_meta
                    BEFORE UPDATE ON application
                    FOR EACH ROW
                    BEGIN
                        IF NEW.stall_details = 'TRIGGER_META_FAIL' THEN
                            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Simulated metadata failure';
                        END IF;
                    END
                    """);
        }

        try {
            assertThrows(SQLException.class, () ->
                    ApplicationService.submit(vendorId, 1, 1, choices, "TRIGGER_META_FAIL", null, null, null));
        } finally {
            try (Connection c = Db.get(); Statement st = c.createStatement()) {
                st.execute("DROP TRIGGER IF EXISTS trg_test_fail_app_meta");
            }
        }

        try (Connection c = Db.get()) {
            assertFalse(ApplicationDao.hasApplication(c, vendorId, 1));
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT COUNT(*) FROM audit_log WHERE entity_type = 'APPLICATION' AND actor_id = ?")) {
                ps.setInt(1, vendorId);
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals(0, rs.getInt(1));
                }
            }
        }
    }

    @Test
    void shouldRollbackApplicationChoicesAndMetadataWhenAuditFails() throws Exception {
        int vendorId = createVerifiedVendor();
        List<Choice> choices = List.of(new Choice(1, Shift.MORNING));
        byte[] txtBytes = "Valid text proof".getBytes(java.nio.charset.StandardCharsets.UTF_8);

        try (Connection c = Db.get(); Statement st = c.createStatement()) {
            st.execute("""
                    CREATE TRIGGER trg_test_fail_app_audit
                    BEFORE INSERT ON audit_log
                    FOR EACH ROW
                    BEGIN
                        IF NEW.entity_type = 'APPLICATION' AND NEW.actor_id = %d THEN
                            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Simulated audit failure';
                        END IF;
                    END
                    """.formatted(vendorId));
        }

        try {
            assertThrows(SQLException.class, () ->
                    ApplicationService.submit(vendorId, 1, 1, choices, "Atomic stall", "note.txt", "text/plain", txtBytes));
        } finally {
            try (Connection c = Db.get(); Statement st = c.createStatement()) {
                st.execute("DROP TRIGGER IF EXISTS trg_test_fail_app_audit");
            }
        }

        try (Connection c = Db.get()) {
            assertFalse(ApplicationDao.hasApplication(c, vendorId, 1));
        }
    }
}
