package com.soragae.jipge.domain.auth.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;

import org.junit.jupiter.api.Test;

/** 토큰 검사를 켠 서버가 잘못된 서비스 토큰으로 시작되지 않는지 검증한다. */
class InternalApiPropertiesTest {

	private static final Duration TTL = Duration.ofHours(1);

	private static final String API = "a".repeat(32);

	private static final String WORKER = "b".repeat(32);

	@Test
	void 검사를_켰는데_서비스_토큰이_없거나_짧으면_실패한다() {
		assertThatThrownBy(() -> new InternalApiProperties(true, "", WORKER, TTL, TTL))
			.hasMessageContaining("INTERNAL_AI_API_TOKEN");
		assertThatThrownBy(() -> new InternalApiProperties(true, API, "b".repeat(31), TTL, TTL))
			.hasMessageContaining("INTERNAL_AI_WORKER_TOKEN");
	}

	@Test
	void 두_서비스의_토큰이_같으면_실패한다() {
		assertThatThrownBy(() -> new InternalApiProperties(true, API, API, TTL, TTL)).hasMessageContaining("different");
	}

	@Test
	void 검사를_끄면_서비스_토큰이_없어도_된다() {
		assertThatCode(() -> new InternalApiProperties(false, null, null, TTL, TTL)).doesNotThrowAnyException();
	}

	@Test
	void 문자열로_바꿔도_토큰이_드러나지_않는다() {
		assertThat(new InternalApiProperties(true, API, WORKER, TTL, TTL).toString()).doesNotContain(API, WORKER);
	}

}
