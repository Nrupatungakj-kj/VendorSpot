package com.municipality.vendorpermit.security;

import com.municipality.vendorpermit.entity.User;
import com.municipality.vendorpermit.entity.enums.Role;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JdbcUserDetailsServiceRoleTest {

    private static Set<String> names(List<GrantedAuthority> list) {
        return list.stream().map(GrantedAuthority::getAuthority).collect(Collectors.toSet());
    }

    @Test
    void noExplicitAssignmentsFallsBackToLegacyAdminOrVendor() {
        StubJdbcTemplate jdbc = new StubJdbcTemplate(Map.of(), Map.of());
        JdbcUserDetailsService service = new JdbcUserDetailsService(jdbc);

        assertThat(names(service.resolveAuthorities(1L, Role.ADMIN))).containsExactly("ROLE_ADMIN");
        assertThat(names(service.resolveAuthorities(2L, Role.VENDOR))).containsExactly("ROLE_VENDOR");
    }

    @Test
    void explicitInspectorOverridesLegacyAdmin() {
        StubJdbcTemplate jdbc = new StubJdbcTemplate(Map.of(), Map.of(3L, List.of("INSPECTOR")));
        JdbcUserDetailsService service = new JdbcUserDetailsService(jdbc);

        assertThat(names(service.resolveAuthorities(3L, Role.ADMIN))).containsExactly("ROLE_INSPECTOR");
    }

    @Test
    void explicitInvalidAssignmentDoesNotFallBackToLegacyAdminAndDeniesAccess() {
        User adminUser = new User("Admin", "x@svp.local", "9888800099", "hash", Role.ADMIN);
        adminUser.setId(4L);

        StubJdbcTemplate jdbc = new StubJdbcTemplate(
                Map.of("x@svp.local", List.of(adminUser)),
                Map.of(4L, Arrays.asList("SUPERUSER", "", null))
        );
        JdbcUserDetailsService service = new JdbcUserDetailsService(jdbc);

        assertThat(service.resolveAuthorities(4L, Role.ADMIN)).isEmpty();
        assertThatThrownBy(() -> service.loadUserByUsername("x@svp.local"))
                .isInstanceOf(UsernameNotFoundException.class)
                .hasMessageContaining("no valid assigned authority");
    }

    @Test
    void multipleAssignmentsGrantOnlyValidAuthoritiesAndIgnoreInvalidOnes() {
        User adminUser = new User("Staff", "y@svp.local", "9888800098", "hash", Role.ADMIN);
        adminUser.setId(5L);

        StubJdbcTemplate jdbc = new StubJdbcTemplate(
                Map.of("y@svp.local", List.of(adminUser)),
                Map.of(5L, Arrays.asList("BOGUS_ROLE", "VOLUNTEER", "FAKE_ADMIN"))
        );
        JdbcUserDetailsService service = new JdbcUserDetailsService(jdbc);
        UserDetails details = service.loadUserByUsername("y@svp.local");

        assertThat(details.getAuthorities().stream().map(GrantedAuthority::getAuthority).collect(Collectors.toSet()))
                .containsExactly("ROLE_VOLUNTEER");
    }

    private static class StubJdbcTemplate extends JdbcTemplate {
        private final Map<String, List<User>> usersByIdentifier;
        private final Map<Long, List<String>> rolesByUserId;

        StubJdbcTemplate(Map<String, List<User>> usersByIdentifier, Map<Long, List<String>> rolesByUserId) {
            this.usersByIdentifier = usersByIdentifier;
            this.rolesByUserId = rolesByUserId;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> List<T> query(String sql, RowMapper<T> rowMapper, Object... args) {
            String key = args != null && args.length > 0 ? String.valueOf(args[0]) : "";
            return (List<T>) usersByIdentifier.getOrDefault(key, Collections.emptyList());
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> List<T> queryForList(String sql, Class<T> elementType, Object... args) {
            Long userId = args != null && args.length > 0 ? ((Number) args[0]).longValue() : -1L;
            return (List<T>) rolesByUserId.getOrDefault(userId, Collections.emptyList());
        }
    }
}
