package com.municipality.vendorpermit.config;

import com.svp.util.Db;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

/**
 * Binds Spring Boot's single managed {@link DataSource} (HikariCP) to {@code svp-core}'s
 * {@link Db} utility so P1 JDBC services and DAOs share the application connection pool
 * while retaining their own explicit JDBC transaction boundaries.
 */
@Configuration
public class P1DataSourceConfig {

    private static final Logger log = LoggerFactory.getLogger(P1DataSourceConfig.class);

    private final DataSource dataSource;

    public P1DataSourceConfig(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @PostConstruct
    public void bindP1DataSource() {
        Db.configureDataSource(dataSource);
        log.info("Bound P1 Db bridge to Spring-managed DataSource ({})",
                dataSource.getClass().getName());
    }

    @PreDestroy
    public void unbindP1DataSource() {
        Db.configureDataSource(null);
    }
}
