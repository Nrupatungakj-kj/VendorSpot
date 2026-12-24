package com.municipality.vendorpermit;

import com.municipality.vendorpermit.controller.AdminController;
import com.municipality.vendorpermit.controller.HomeController;
import com.municipality.vendorpermit.exception.GlobalExceptionHandler;
import com.municipality.vendorpermit.exception.ResourceNotFoundException;
import com.municipality.vendorpermit.service.JdbcReportQueryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.ui.Model;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ProductionSafetyRegressionTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    private static <T> ObjectProvider<T> providerOf(T value) {
        return new ObjectProvider<>() {
            @Override
            public T getObject() {
                if (value == null) throw new IllegalStateException("No bean");
                return value;
            }

            @Override
            public T getObject(Object... args) {
                return getObject();
            }

            @Override
            public T getIfAvailable() {
                return value;
            }

            @Override
            public T getIfUnique() {
                return value;
            }
        };
    }

    @Test
    void genericExceptionHtmlDoesNotLeakInternalDetails() {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/admin/zones");
        req.addHeader("Accept", MediaType.TEXT_HTML_VALUE);
        Model model = new ExtendedModelMap();

        Exception ex = new RuntimeException("Table 'railway.microzones' doesn't exist in SQL SELECT * FROM microzones");
        Object result = handler.handleGeneric(ex, req, model);

        assertEquals("error/500", result);
        assertEquals(500, model.getAttribute("status"));
        String msg = String.valueOf(model.getAttribute("errorMessage"));
        assertFalse(msg.contains("microzones"));
        assertFalse(msg.contains("railway"));
        assertFalse(msg.contains("SELECT"));
        assertEquals("An unexpected error occurred. Please try again later.", msg);
    }

    @Test
    void databaseExceptionJsonDoesNotLeakSqlDetails() {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/test");
        req.addHeader("Accept", MediaType.APPLICATION_JSON_VALUE);
        Model model = new ExtendedModelMap();

        SQLException sqlEx = new SQLException("Unknown column 'u1_0.id' in 'field list'");
        Object result = handler.handleDatabaseError(sqlEx, req, model);

        assertInstanceOf(ResponseEntity.class, result);
        @SuppressWarnings("unchecked")
        ResponseEntity<Map<String, Object>> resp = (ResponseEntity<Map<String, Object>>) result;
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, resp.getStatusCode());
        assertNotNull(resp.getBody());
        String bodyStr = resp.getBody().toString();
        assertFalse(bodyStr.contains("u1_0.id"));
        assertFalse(bodyStr.contains("Unknown column"));
    }

    @Test
    void dataAccessExceptionHtmlDoesNotLeakInternalDetails() {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/admin/vendors");
        req.addHeader("Accept", MediaType.TEXT_HTML_VALUE);
        Model model = new ExtendedModelMap();

        Object result = handler.handleDatabaseError(
                new DataAccessResourceFailureException("Table 'railway.vendors' doesn't exist"), req, model);

        assertEquals("error/500", result);
        String msg = String.valueOf(model.getAttribute("errorMessage"));
        assertFalse(msg.contains("vendors"));
        assertFalse(msg.contains("railway"));
    }

    @Test
    void noResourceFoundReturns404WithSafeMessage() {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/nonexistent");
        req.addHeader("Accept", MediaType.TEXT_HTML_VALUE);
        Model model = new ExtendedModelMap();

        NoResourceFoundException ex = new NoResourceFoundException(org.springframework.http.HttpMethod.GET, "nonexistent");
        Object result = handler.handleNoResourceFound(ex, req, model);

        assertEquals("error/404", result);
        assertEquals(404, model.getAttribute("status"));
        assertEquals("The requested resource was not found.", model.getAttribute("errorMessage"));
    }

    @Test
    void resourceNotFoundDoesNotLeakInternalMessage() {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/verify/foo");
        req.addHeader("Accept", MediaType.TEXT_HTML_VALUE);
        Model model = new ExtendedModelMap();

        Object result = handler.handleNotFound(
                new ResourceNotFoundException("SELECT secret_col FROM users WHERE id=99"), req, model);

        assertEquals("error/404", result);
        String msg = String.valueOf(model.getAttribute("errorMessage"));
        assertFalse(msg.contains("secret_col"));
        assertFalse(msg.contains("SELECT"));
    }

    @Test
    void bareVerifyRootReturns404ViewWithoutBreakingTokenRoute() throws Exception {
        HomeController controller = new HomeController(
                null,
                null,
                null,
                null,
                null,
                providerOf(null),
                providerOf(null),
                providerOf(null),
                providerOf(null),
                providerOf(null),
                providerOf(null),
                ""
        );
        Model model = new ExtendedModelMap();
        String view = controller.publicVerifyRoot(model);
        assertEquals("error/404", view);
        assertEquals(404, model.getAttribute("status"));
        assertNotNull(model.getAttribute("errorMessage"));

        // Ensure token verification route still renders verify view safely
        Model tokenModel = new ExtendedModelMap();
        String tokenView = controller.publicVerifyPermitByToken("invalid-token-value", tokenModel);
        assertEquals("verify", tokenView);
        assertEquals("INVALID_TOKEN", tokenModel.getAttribute("verificationBadge"));
    }

    @Test
    void legacyAdminRoutesRedirectSafelyInMysqlMode() {
        JdbcReportQueryService stubReportService = new JdbcReportQueryService(null, null);
        AdminController controller = new AdminController(
                null, null, null, null, null, null, null, null,
                providerOf(null),
                providerOf(null),
                providerOf(stubReportService),
                providerOf(null),
                providerOf(null)
        );

        Model model = new ExtendedModelMap();
        RedirectAttributesModelMap raZones = new RedirectAttributesModelMap();
        assertEquals("redirect:/admin/dashboard", controller.listZones(model, raZones));
        assertNotNull(raZones.getFlashAttributes().get("warningMessage"));

        RedirectAttributesModelMap raVendors = new RedirectAttributesModelMap();
        assertEquals("redirect:/admin/dashboard", controller.listVendors(null, model, raVendors));
        assertNotNull(raVendors.getFlashAttributes().get("warningMessage"));

        RedirectAttributesModelMap raUsers = new RedirectAttributesModelMap();
        assertEquals("redirect:/admin/dashboard", controller.listUsers(null, model, raUsers));
        assertNotNull(raUsers.getFlashAttributes().get("warningMessage"));
    }

    @Test
    void currencySymbolsUseInrInsteadOfUsdInAffectedTemplates() throws Exception {
        Path root = Path.of("src/main/resources/templates");
        for (String rel : new String[]{
                "admin/reports.html",
                "admin/violations.html",
                "inspector/dashboard.html",
                "vendor/violations.html"
        }) {
            String content = Files.readString(root.resolve(rel));
            assertFalse(content.contains("'$' +"), rel + " must not prefix currency with '$'");
            assertFalse(content.contains("$0.00"), rel + " must not display $0.00");
            assertFalse(content.contains("($)"), rel + " must not label fine amount in ($)");
            assertTrue(content.contains("₹"), rel + " should display ₹ currency symbol");
        }
    }
}
