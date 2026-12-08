package com.fitnexus.config;

import com.zaxxer.hikari.HikariDataSource;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Isolated OLAP / Read-Model DataSource configuration for {@code fitnexus_reporting}.
 *
 * <p>Uses Spring JDBC ({@link JdbcTemplate} and {@link NamedParameterJdbcTemplate}) rather than JPA
 * to support high-throughput batch upserts from the ETL service and predictable analytical queries
 * for the Reporting API layer.</p>
 */
@Configuration
public class ReportingDataSourceConfig {

    @Bean(name = "reportingDataSourceProperties")
    @ConfigurationProperties("fitnexus.datasource.reporting")
    public DataSourceProperties reportingDataSourceProperties() {
        return new DataSourceProperties();
    }

    @Bean(name = "reportingDataSource")
    @ConfigurationProperties("fitnexus.datasource.reporting.hikari")
    public HikariDataSource reportingDataSource(
            @Qualifier("reportingDataSourceProperties") DataSourceProperties properties) {
        return properties.initializeDataSourceBuilder()
                .type(HikariDataSource.class)
                .build();
    }

    @Bean(name = "reportingTransactionManager")
    public PlatformTransactionManager reportingTransactionManager(
            @Qualifier("reportingDataSource") DataSource dataSource) {
        return new DataSourceTransactionManager(dataSource);
    }

    @Bean(name = "reportingJdbcTemplate")
    public JdbcTemplate reportingJdbcTemplate(
            @Qualifier("reportingDataSource") DataSource dataSource) {
        return new JdbcTemplate(dataSource);
    }

    @Bean(name = "reportingNamedParameterJdbcTemplate")
    public NamedParameterJdbcTemplate reportingNamedParameterJdbcTemplate(
            @Qualifier("reportingDataSource") DataSource dataSource) {
        return new NamedParameterJdbcTemplate(dataSource);
    }

    @Bean(name = "reportingFlyway", initMethod = "migrate")
    @ConditionalOnProperty(prefix = "fitnexus.flyway.reporting", name = "enabled", havingValue = "true")
    public Flyway reportingFlyway(
            @Qualifier("reportingDataSource") DataSource dataSource,
            @Value("${fitnexus.flyway.reporting.locations:classpath:db/migration/reporting}") String locations) {
        return Flyway.configure()
                .dataSource(dataSource)
                .locations(locations)
                .baselineOnMigrate(true)
                .load();
    }
}
