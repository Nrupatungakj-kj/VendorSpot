package com.municipality.vendorpermit.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Activates Spring scheduling for legacy JPA background jobs (such as
 * {@code PermitService.refreshExpiredPermits}) only outside the integrated
 * MySQL profiles ({@code mysql}, {@code mysql-test}).
 */
@Configuration
@Profile("!mysql & !mysql-test")
@EnableScheduling
public class LegacySchedulingConfig {
}
