package com.finsana.shared.infrastructure

import org.testcontainers.containers.PostgreSQLContainer

/** PostgreSQL 16 para pruebas de integración (Testcontainers). */
class PostgresContainer(imagen: String = "postgres:16") : PostgreSQLContainer<PostgresContainer>(imagen)
