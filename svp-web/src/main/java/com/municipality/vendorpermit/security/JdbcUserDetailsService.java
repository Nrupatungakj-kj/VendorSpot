package com.municipality.vendorpermit.security;

import com.municipality.vendorpermit.entity.User;
import com.municipality.vendorpermit.entity.enums.Role;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * JdbcTemplate-backed {@link UserDetailsService} reading directly from P1 {@code svp.users}
 * and {@code user_role_assignments}.
 */
@Service
@Profile({"mysql-test", "mysql"})
public class JdbcUserDetailsService implements UserDetailsService {

    private static final Set<String> SUPPORTED_AUTHORITIES =
            Set.of("VENDOR", "VOLUNTEER", "INSPECTOR", "ADMIN");

    private final JdbcTemplate jdbcTemplate;

    public JdbcUserDetailsService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public UserDetails loadUserByUsername(String identifier) throws UsernameNotFoundException {
        String trimmed = identifier == null ? "" : identifier.trim();
        if (trimmed.isEmpty()) {
            throw new UsernameNotFoundException("Enter your mobile number or email.");
        }

        String normalizedPhone = normalizePhone(trimmed);
        List<User> matches = jdbcTemplate.query(
                """
                SELECT user_id, full_name, email, phone, password_hash, role, enabled
                FROM users
                WHERE LOWER(email) = LOWER(?)
                   OR (phone IS NOT NULL AND (phone = ? OR phone = ?))
                """,
                (rs, rowNum) -> {
                    User u = new User();
                    u.setId(rs.getLong("user_id"));
                    u.setName(rs.getString("full_name"));
                    u.setEmail(rs.getString("email"));
                    u.setPhone(rs.getString("phone"));
                    u.setPasswordHash(rs.getString("password_hash"));
                    u.setEnabled(rs.getBoolean("enabled"));
                    String legacyRole = rs.getString("role");
                    u.setRole(parseSupportedRole(legacyRole));
                    return u;
                },
                trimmed, trimmed, normalizedPhone
        );

        if (matches.isEmpty()) {
            throw new UsernameNotFoundException("No account found for: " + trimmed);
        }
        if (matches.size() > 1) {
            throw new UsernameNotFoundException("Ambiguous login identifier.");
        }

        User user = matches.get(0);
        List<GrantedAuthority> authorities = resolveAuthorities(user.getId(), user.getRole());
        if (authorities.isEmpty()) {
            throw new UsernameNotFoundException("Account has no valid assigned authority.");
        }
        Role displayRole = highestRole(authorities, user.getRole());
        return new CustomUserDetails(user, authorities, displayRole);
    }

    List<GrantedAuthority> resolveAuthorities(Long userId, Role legacyRole) {
        List<String> rawExplicit = jdbcTemplate.queryForList(
                "SELECT authority FROM user_role_assignments WHERE user_id = ?",
                String.class,
                userId
        );

        Set<String> resolved = new LinkedHashSet<>();
        if (!rawExplicit.isEmpty()) {
            for (String raw : rawExplicit) {
                if (raw != null && SUPPORTED_AUTHORITIES.contains(raw.trim().toUpperCase())) {
                    resolved.add(raw.trim().toUpperCase());
                }
            }
        } else if (legacyRole == Role.VENDOR || legacyRole == Role.ADMIN) {
            resolved.add(legacyRole.name());
        }

        List<GrantedAuthority> granted = new ArrayList<>(resolved.size());
        for (String roleName : resolved) {
            granted.add(new SimpleGrantedAuthority("ROLE_" + roleName));
        }
        return granted;
    }

    private static Role parseSupportedRole(String raw) {
        if (raw == null) {
            return null;
        }
        String upper = raw.trim().toUpperCase();
        if (!SUPPORTED_AUTHORITIES.contains(upper)) {
            return null;
        }
        return Role.valueOf(upper);
    }

    private static Role highestRole(List<GrantedAuthority> authorities, Role fallback) {
        Set<String> names = new LinkedHashSet<>();
        for (GrantedAuthority ga : authorities) {
            names.add(ga.getAuthority());
        }
        if (names.contains("ROLE_ADMIN")) return Role.ADMIN;
        if (names.contains("ROLE_INSPECTOR")) return Role.INSPECTOR;
        if (names.contains("ROLE_VOLUNTEER")) return Role.VOLUNTEER;
        if (names.contains("ROLE_VENDOR")) return Role.VENDOR;
        return fallback != null ? fallback : Role.VENDOR;
    }

    public static String normalizePhone(String phone) {
        if (phone == null) {
            return "";
        }
        return phone.trim().replaceAll("[\\s\\-()]", "");
    }
}
