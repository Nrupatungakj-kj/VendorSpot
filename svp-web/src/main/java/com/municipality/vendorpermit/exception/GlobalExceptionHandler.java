package com.municipality.vendorpermit.exception;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.sql.SQLException;
import java.util.Map;

@ControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private static final String SAFE_404_MESSAGE = "The requested resource was not found.";
    private static final String SAFE_403_MESSAGE = "You do not have permission to access this resource.";
    private static final String SAFE_500_MESSAGE = "An unexpected error occurred. Please try again later.";

    @ExceptionHandler(ResourceNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Object handleNotFound(ResourceNotFoundException ex, HttpServletRequest request, Model model) {
        log.warn("Resource not found for {}: {}", request.getRequestURI(), ex.getMessage());
        if (wantsJson(request)) {
            return jsonError(HttpStatus.NOT_FOUND, "Resource Not Found", SAFE_404_MESSAGE);
        }
        model.addAttribute("status", 404);
        model.addAttribute("errorTitle", "Resource Not Found");
        model.addAttribute("errorMessage", SAFE_404_MESSAGE);
        return "error/404";
    }

    @ExceptionHandler(NoResourceFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Object handleNoResourceFound(NoResourceFoundException ex, HttpServletRequest request, Model model) {
        if (wantsJson(request)) {
            return jsonError(HttpStatus.NOT_FOUND, "Page Not Found", SAFE_404_MESSAGE);
        }
        model.addAttribute("status", 404);
        model.addAttribute("errorTitle", "Page Not Found");
        model.addAttribute("errorMessage", SAFE_404_MESSAGE);
        return "error/404";
    }

    @ExceptionHandler(BusinessRuleException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Object handleBusinessRule(BusinessRuleException ex, HttpServletRequest request, Model model) {
        if (wantsJson(request)) {
            return jsonError(HttpStatus.BAD_REQUEST, "Action Not Permitted", "The requested action could not be completed.");
        }
        model.addAttribute("status", 400);
        model.addAttribute("errorTitle", "Action Not Permitted");
        model.addAttribute("errorMessage", ex.getMessage());
        return "error/error";
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public String handleMaxUpload(MaxUploadSizeExceededException ex,
                                  HttpServletRequest request,
                                  RedirectAttributes redirectAttributes) {
        redirectAttributes.addFlashAttribute("errorMessage",
                "Uploaded file exceeds the maximum allowed size of 5 MB.");
        String referer = request.getHeader("Referer");
        if (referer != null && referer.contains("/vendor/apply")) {
            return "redirect:/vendor/apply";
        }
        return "redirect:/dashboard";
    }

    @ExceptionHandler(AccessDeniedException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public Object handleAccessDenied(AccessDeniedException ex, HttpServletRequest request, Model model) {
        if (wantsJson(request)) {
            return jsonError(HttpStatus.FORBIDDEN, "Access Denied", SAFE_403_MESSAGE);
        }
        model.addAttribute("status", 403);
        model.addAttribute("errorTitle", "Access Denied");
        model.addAttribute("errorMessage", SAFE_403_MESSAGE);
        return "error/403";
    }

    @ExceptionHandler({SQLException.class, DataAccessException.class})
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public Object handleDatabaseError(Exception ex, HttpServletRequest request, Model model) {
        log.error("Database error handling request {}", request.getRequestURI(), ex);
        if (wantsJson(request)) {
            return jsonError(HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected Server Error", SAFE_500_MESSAGE);
        }
        model.addAttribute("status", 500);
        model.addAttribute("errorTitle", "Unexpected Server Error");
        model.addAttribute("errorMessage", SAFE_500_MESSAGE);
        return "error/500";
    }

    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public Object handleGeneric(Exception ex, HttpServletRequest request, Model model) {
        log.error("Unhandled error handling request {}", request.getRequestURI(), ex);
        if (wantsJson(request)) {
            return jsonError(HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected Server Error", SAFE_500_MESSAGE);
        }
        model.addAttribute("status", 500);
        model.addAttribute("errorTitle", "Unexpected Server Error");
        model.addAttribute("errorMessage", SAFE_500_MESSAGE);
        return "error/500";
    }

    private static boolean wantsJson(HttpServletRequest request) {
        String accept = request.getHeader("Accept");
        return accept != null
                && accept.contains(MediaType.APPLICATION_JSON_VALUE)
                && !accept.contains(MediaType.TEXT_HTML_VALUE);
    }

    private static ResponseEntity<Map<String, Object>> jsonError(HttpStatus status, String error, String message) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of(
                        "status", status.value(),
                        "error", error,
                        "message", message
                ));
    }
}
