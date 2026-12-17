package com.soragae.jipge.domain.auth.token;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.redis.test.autoconfigure.DataRedisTest;
import org.springframework.data.redis.core.StringRedisTemplate;

import com.soragae.jipge.domain.auth.token.DeviceSessionStore.Outcome;
import com.soragae.jipge.domain.auth.token.DeviceSessionStore.Rotation;

/**
 * {@link ValkeyDeviceSessionStore}를 실제 Valkey로 검증한다(Valkey 실행 필요).
 *
 * <p>회전·폐기 스크립트(Lua)와 만료 시간은 Valkey에서만 확인할 수 있다. 시각은 인자로 넘기므로 유예 시간 경과를 기다리지
 * 않고 검증한다. 테스트마다 무작위 세션 ID를 쓰고 끝나면 지운다.
 */
@DataRedisTest
class ValkeyDeviceSessionStoreTest {

	private static final Instant NOW = Instant.parse("2026-12-17T03:00:00Z");

	private static final Duration TTL = Duration.ofDays(14);

	private static final Duration GRACE = Duration.ofSeconds(10);

	@Autowired
	private StringRedisTemplate redisTemplate;

	private final List<String> createdKeys = new ArrayList<>();

	@AfterEach
	void deleteKeys() {
		redisTemplate.delete(createdKeys);
	}

	@Test
	void 기기_세션을_해시_키로_만료_시간과_함께_저장한다() {
		// given
		String sessionId = newSessionId();

		// when
		store().create(sessionId, 7L, "h1", NOW, TTL);

		// then
		assertThat(redisTemplate.opsForHash().get("auth:session:" + sessionId, "member")).isEqualTo("7");
		assertThat(redisTemplate.opsForHash().get("auth:session:" + sessionId, "current")).isEqualTo("h1");
		assertThat(redisTemplate.getExpire("auth:session:" + sessionId)).isBetween(TTL.toSeconds() - 5,
				TTL.toSeconds());
		assertThat(store().isActive(sessionId)).isTrue();
		assertThat(store().findOwner(sessionId, "h1")).contains(7L);
		assertThat(store().findOwner(sessionId, "other")).isEmpty();
	}

	@Test
	void 현재_토큰으로_회전하면_새_토큰이_현재_토큰이_되고_예전_토큰은_직전_토큰이_된다() {
		// given
		String sessionId = newSessionId();
		store().create(sessionId, 7L, "h1", NOW, TTL);

		// when
		Rotation rotation = store().rotate(sessionId, "h1", "h2", NOW, GRACE, TTL);

		// then
		assertThat(rotation).isEqualTo(new Rotation(Outcome.ROTATED, 7L));
		assertThat(store().rotate(sessionId, "h2", "h3", NOW, GRACE, TTL).outcome()).isEqualTo(Outcome.ROTATED);
	}

	@Test
	void 유예_시간_안의_직전_토큰은_대체_토큰을_발급하고_현재_토큰도_그대로_둔다() {
		// given: h1 → h2로 회전한 뒤, 응답을 받지 못한 클라이언트가 h1으로 다시 요청한다
		String sessionId = newSessionId();
		store().create(sessionId, 7L, "h1", NOW, TTL);
		store().rotate(sessionId, "h1", "h2", NOW, GRACE, TTL);

		// when
		Rotation grace = store().rotate(sessionId, "h1", "h2b", NOW.plusSeconds(5), GRACE, TTL);

		// then: h2와 h2b 중 브라우저에 남은 쪽으로 다음 회전을 할 수 있다
		assertThat(grace).isEqualTo(new Rotation(Outcome.GRACE, 7L));
		assertThat(store().findOwner(sessionId, "h2")).contains(7L);
		assertThat(store().rotate(sessionId, "h2b", "h3", NOW.plusSeconds(6), GRACE, TTL).outcome())
			.isEqualTo(Outcome.ROTATED);
	}

	@Test
	void 유예_시간이_지난_직전_토큰은_재사용으로_보고_세션을_지운다() {
		// given
		String sessionId = newSessionId();
		store().create(sessionId, 7L, "h1", NOW, TTL);
		store().rotate(sessionId, "h1", "h2", NOW, GRACE, TTL);

		// when
		Rotation reused = store().rotate(sessionId, "h1", "h3", NOW.plusSeconds(11), GRACE, TTL);

		// then: 정상 사용자의 h2도 함께 무효가 된다(탈취 의심 세션 전체 종료)
		assertThat(reused).isEqualTo(new Rotation(Outcome.REUSED, 7L));
		assertThat(store().isActive(sessionId)).isFalse();
		assertThat(store().rotate(sessionId, "h2", "h4", NOW.plusSeconds(12), GRACE, TTL).outcome())
			.isEqualTo(Outcome.INVALID);
	}

	@Test
	void 세션이_없거나_모르는_토큰이면_회전하지_않는다() {
		// given
		String sessionId = newSessionId();
		store().create(sessionId, 7L, "h1", NOW, TTL);

		// when, then
		assertThat(store().rotate(sessionId, "unknown", "h2", NOW, GRACE, TTL)).isEqualTo(Rotation.INVALID);
		assertThat(store().rotate(newSessionId(), "h1", "h2", NOW, GRACE, TTL)).isEqualTo(Rotation.INVALID);
		assertThat(store().findOwner(sessionId, "h1")).contains(7L);
	}

	@Test
	void 세션의_토큰을_보내야만_세션을_지울_수_있다() {
		// given
		String sessionId = newSessionId();
		store().create(sessionId, 7L, "h1", NOW, TTL);

		// when
		var wrongToken = store().revoke(sessionId, "unknown");
		var rightToken = store().revoke(sessionId, "h1");

		// then
		assertThat(wrongToken).isEmpty();
		assertThat(rightToken).contains(7L);
		assertThat(store().isActive(sessionId)).isFalse();
	}

	@Test
	void 세션_ID로_세션을_지운다() {
		// given
		String sessionId = newSessionId();
		store().create(sessionId, 7L, "h1", NOW, TTL);

		// when
		store().delete(sessionId);
		store().delete(newSessionId());

		// then
		assertThat(store().isActive(sessionId)).isFalse();
	}

	private ValkeyDeviceSessionStore store() {
		return new ValkeyDeviceSessionStore(redisTemplate);
	}

	private String newSessionId() {
		String sessionId = "test-" + UUID.randomUUID();
		createdKeys.add("auth:session:" + sessionId);
		return sessionId;
	}

}
