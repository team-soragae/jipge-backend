package com.soragae.jipge.global.config;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 현재 시각의 기준을 UTC {@link Clock} 빈으로 둔다.
 *
 * <p>{@code Instant.now()}를 직접 부르면 테스트에서 시각을 고정할 수 없다. 현재 시각이 필요한 곳은 이 빈을 주입받아
 * {@code Instant.now(clock)}로 사용하고, 테스트에서는 모의 객체로 바꾼다. 팀 규칙(시간은 UTC로 저장)에 맞춰
 * JVM 기본 시간대(KST)와 관계없이 UTC를 사용한다.
 */
@Configuration(proxyBeanMethods = false)
public class ClockConfig {

	@Bean
	public Clock clock() {
		return Clock.systemUTC();
	}

}
