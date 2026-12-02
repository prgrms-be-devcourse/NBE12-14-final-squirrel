package com.squirrel.tickting;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

	// 운영과 메이저 버전을 맞춘다. latest 는 새 메이저 버전이 나오면 CI 가 갑자기 깨지거나, 테스트는 통과하는데 운영에서 실패할 수 있다.
	// 운영 버전을 올리면 여기도 함께 올린다. (DB 는 RDS PostgreSQL 17, Redis 는 deploy/prod-v1/compose.prod.yaml, v2 는 ElastiCache)
	@Bean
	@ServiceConnection
	PostgreSQLContainer postgresContainer() {
		return new PostgreSQLContainer(DockerImageName.parse("postgres:17"));
	}

	@Bean
	@ServiceConnection(name = "redis")
	GenericContainer<?> redisContainer() {
		return new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);
	}

}
