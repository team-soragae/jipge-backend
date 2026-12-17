package com.soragae.jipge.global.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.redis.test.autoconfigure.DataRedisTest;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 기본 설정({@code spring.data.redis.*})으로 jipge-infra의 Valkey에 연결되는지 검증한다(Valkey 실행 필요).
 *
 * <p>리프레시 토큰과 차단 목록은 만료 시간(TTL)으로 정리되므로, 값 저장과 함께 TTL이 적용되는지도 확인한다. 다른
 * 데이터와 겹치지 않도록 테스트 전용 키를 쓰고, 테스트가 끝나면 지운다.
 */
@DataRedisTest
class ValkeyConnectionTest {

	private final String key = "test:valkey-connection:" + UUID.randomUUID();

	@Autowired
	private StringRedisTemplate redisTemplate;

	@AfterEach
	void deleteKey() {
		redisTemplate.delete(key);
	}

	@Test
	void 만료_시간을_지정해_값을_저장하고_읽는다() {
		// when
		redisTemplate.opsForValue().set(key, "value", Duration.ofMinutes(1));

		// then
		assertThat(redisTemplate.opsForValue().get(key)).isEqualTo("value");
		assertThat(redisTemplate.getExpire(key)).isBetween(1L, 60L);
	}

}
