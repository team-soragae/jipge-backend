package com.soragae.jipge.global.config;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.auditing.DateTimeProvider;
import org.springframework.data.jpa.repository.config.EnableJpaAuditing;

/**
 * JPA Auditing을 켜서 {@link com.soragae.jipge.global.entity.BaseTimeEntity}의 생성·수정 시각을 기록한다.
 *
 * <ul>
 *   <li>{@code JipgeApplication}에 붙이면 DB 없이 실행하는 {@code @WebMvcTest}가 JPA 설정을 찾다가 실패하므로
 *       별도 설정 클래스로 둔다.</li>
 *   <li>Spring Data 기본 공급자는 JVM 기본 시간대(KST)의 {@code LocalDateTime}을 쓰므로, 시간대 변환 없이
 *       {@link Clock}에서 {@link Instant}를 직접 만드는 공급자로 바꾼다.</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
@EnableJpaAuditing(dateTimeProviderRef = JpaAuditingConfig.DATE_TIME_PROVIDER_BEAN)
public class JpaAuditingConfig {

	static final String DATE_TIME_PROVIDER_BEAN = "auditingDateTimeProvider";

	@Bean(DATE_TIME_PROVIDER_BEAN)
	public DateTimeProvider auditingDateTimeProvider(Clock clock) {
		return () -> Optional.of(Instant.now(clock));
	}

}
