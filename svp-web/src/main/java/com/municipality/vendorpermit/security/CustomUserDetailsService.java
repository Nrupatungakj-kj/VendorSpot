package com.municipality.vendorpermit.security;

import com.municipality.vendorpermit.entity.User;
import com.municipality.vendorpermit.repository.UserRepository;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;

@Service
@Profile("!mysql-test & !mysql")
public class CustomUserDetailsService implements UserDetailsService {

    private final UserRepository userRepository;

    public CustomUserDetailsService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public UserDetails loadUserByUsername(String identifier) throws UsernameNotFoundException {
        String trimmed = identifier == null ? "" : identifier.trim();
        if (trimmed.isEmpty()) {
            throw new UsernameNotFoundException("Enter your mobile number or email.");
        }

        User user = userRepository.findByEmailIgnoreCase(trimmed)
                .or(() -> userRepository.findByPhone(trimmed))
                .or(() -> userRepository.findByPhone(trimmed.replaceAll("[\\s\\-]", "")))
                .orElseThrow(() -> new UsernameNotFoundException("No account found for: " + trimmed));
        return new CustomUserDetails(user);
    }
}
