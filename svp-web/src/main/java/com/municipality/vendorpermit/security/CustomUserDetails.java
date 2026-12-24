package com.municipality.vendorpermit.security;

import com.municipality.vendorpermit.entity.User;
import com.municipality.vendorpermit.entity.enums.Role;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;

public class CustomUserDetails implements UserDetails {

    private final User user;
    private final Collection<? extends GrantedAuthority> authorities;
    private final Role primaryRole;

    public CustomUserDetails(User user) {
        this(user, List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name())), user.getRole());
    }

    public CustomUserDetails(User user,
                             Collection<? extends GrantedAuthority> authorities,
                             Role primaryRole) {
        this.user = user;
        this.authorities = List.copyOf(authorities);
        this.primaryRole = primaryRole;
    }

    public User getUser() {
        return user;
    }

    public Long getUserId() {
        return user.getId();
    }

    public String getFullName() {
        return user.getName();
    }

    public Role getRole() {
        return primaryRole;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return authorities;
    }

    @Override
    public String getPassword() {
        return user.getPasswordHash();
    }

    @Override
    public String getUsername() {
        if (user.getEmail() != null && !user.getEmail().isBlank()) {
            return user.getEmail();
        }
        return user.getPhone();
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return user.isEnabled();
    }
}
