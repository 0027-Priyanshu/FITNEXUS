package com.fitnexus.config;

import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManagerFactory;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.orm.jpa.EntityManagerFactoryBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

/**
 * Primary OLTP DataSource configuration for {@code fitnexus_transactional}.
 *
 * <p>Serves as the single source of truth for operational entities. Analytical reporting
 * queries must never target this DataSource.</p>
 */
@Configuration
@EnableTransactionManagement
@EnableJpaRepositories(
        basePackages = {
                "com.fitnexus.location",
                "com.fitnexus.member",
                "com.fitnexus.membership",
                "com.fitnexus.payment",
                "com.fitnexus.classmanagement",
                "com.fitnexus.attendance"
        },
        entityManagerFactoryRef = "transactionalEntityManagerFactory",
        transactionManagerRef = "transactionalTransactionManager"
)
public class TransactionalDataSourceConfig {

    @Primary
    @Bean(name = "transactionalDataSourceProperties")
    @ConfigurationProperties("fitnexus.datasource.transactional")
    public DataSourceProperties transactionalDataSourceProperties() {
        return new DataSourceProperties();
    }

    @Primary
    @Bean(name = "transactionalDataSource")
    @ConfigurationProperties("fitnexus.datasource.transactional.hikari")
    public HikariDataSource transactionalDataSource(
            @Qualifier("transactionalDataSourceProperties") DataSourceProperties properties) {
        return properties.initializeDataSourceBuilder()
                .type(HikariDataSource.class)
                .build();
    }

    @Primary
    @Bean(name = "transactionalEntityManagerFactory")
    public LocalContainerEntityManagerFactoryBean transactionalEntityManagerFactory(
            EntityManagerFactoryBuilder builder,
            @Qualifier("transactionalDataSource") DataSource dataSource) {
        return builder
                .dataSource(dataSource)
                .packages(
                        "com.fitnexus.location",
                        "com.fitnexus.member",
                        "com.fitnexus.membership",
                        "com.fitnexus.payment",
                        "com.fitnexus.classmanagement",
                        "com.fitnexus.attendance"
                )
                .persistenceUnit("transactional")
                .build();
    }

    @Primary
    @Bean(name = "transactionalTransactionManager")
    public PlatformTransactionManager transactionalTransactionManager(
            @Qualifier("transactionalEntityManagerFactory") EntityManagerFactory entityManagerFactory) {
        return new JpaTransactionManager(entityManagerFactory);
    }

    @Bean(name = "transactionalJdbcTemplate")
    public JdbcTemplate transactionalJdbcTemplate(
            @Qualifier("transactionalDataSource") DataSource dataSource) {
        return new JdbcTemplate(dataSource);
    }

    @Bean(name = "transactionalNamedParameterJdbcTemplate")
    public NamedParameterJdbcTemplate transactionalNamedParameterJdbcTemplate(
            @Qualifier("transactionalDataSource") DataSource dataSource) {
        return new NamedParameterJdbcTemplate(dataSource);
    }

    @Bean(name = "transactionalFlyway", initMethod = "migrate")
    @ConditionalOnProperty(prefix = "fitnexus.flyway.transactional", name = "enabled", havingValue = "true")
    public Flyway transactionalFlyway(
            @Qualifier("transactionalDataSource") DataSource dataSource,
            @Value("${fitnexus.flyway.transactional.locations:classpath:db/migration/transactional}") String locations) {
        return Flyway.configure()
                .dataSource(dataSource)
                .locations(locations)
                .baselineOnMigrate(true)
                .load();
    }

    /**
     * Ensures Flyway migrations execute on {@code fitnexus_transactional} before Hibernate
     * {@code ddl-auto: validate} inspects the schema.
     */
    @Bean
    public static org.springframework.beans.factory.config.BeanFactoryPostProcessor transactionalFlywayDependsOnPostProcessor() {
        return beanFactory -> {
            if (beanFactory.containsBeanDefinition("transactionalFlyway")
                    && beanFactory.containsBeanDefinition("transactionalEntityManagerFactory")) {
                beanFactory.getBeanDefinition("transactionalEntityManagerFactory")
                        .setDependsOn("transactionalFlyway");
            }
        };
    }
}
