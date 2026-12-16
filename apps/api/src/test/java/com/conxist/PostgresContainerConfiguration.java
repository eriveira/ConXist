package com.conxist;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * A real PostgreSQL in a container. Spring owns its lifecycle, so the database stops only after the application
 * context (and the event registry) has shut down.
 */
@TestConfiguration(proxyBeanMethods = false)
class PostgresContainerConfiguration {

    /** PostgreSQL 16 with pgvector, which knowledge search needs (ADR 0070). */
    static final String IMAGE = "pgvector/pgvector:pg16";

    @Bean
    @ServiceConnection
    PostgreSQLContainer postgres() {
        return new PostgreSQLContainer(DockerImageName.parse(IMAGE).asCompatibleSubstituteFor("postgres"));
    }
}
