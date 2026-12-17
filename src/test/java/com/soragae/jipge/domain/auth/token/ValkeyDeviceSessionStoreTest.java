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
 * <p>회원별 세션 목록은 실제 회원과 겹치지 않도록 음수 회원 ID를 쓴다.
 *
 * <p>회전·폐기 스크립트(Lua)와 만료 시간은 Valkey에서만 확인할 수 있다. 시각은 인자로 넘기므로 유예 시간 경과를 기다리지
 * 않고 검증한다. 테스트마다 무작위 세션 ID를 쓰고 끝나면 지운다.
 */
@DataRedisTest
class ValkeyDeviceSessionStoreTest {

	private static final Instant NOW = Instant.parse("2026-12-17T03:00:00Z");

	private static final Duration TTL = Duration.ofDays(14);

	private static final Duration GRACE = Duration.ofSeconds(10);

	private static final Duration MAX = Duration.ofDays(30);

	private static final long MEMBER_ID = -7L;

	@Autowired
	private StringRedisTemplate redisTemplate;

	private final List<String> createdKeys = new ArrayList<>();

	@AfterEach
	void deleteKeys() {
		redisTemplate.delete(createdKeys);
		redisTemplate.delete(memberKey());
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
		Rotation rotation = store().rotate(sessionId, "h1", "h2", NOW, GRACE, TTL, MAX);

		// then
		assertThat(rotation).isEqualTo(new Rotation(Outcome.ROTATED, 7L, TTL));
		assertThat(store().rotate(sessionId, "h2", "h3", NOW, GRACE, TTL, MAX).outcome()).isEqualTo(Outcome.ROTATED);
	}

	@Test
	void 유예_시간_안의_직전_토큰은_대체_토큰을_발급하고_현재_토큰도_그대로_둔다() {
		// given: h1 → h2로 회전한 뒤, 응답을 받지 못한 클라이언트가 h1으로 다시 요청한다
		String sessionId = newSessionId();
		store().create(sessionId, 7L, "h1", NOW, TTL);
		store().rotate(sessionId, "h1", "h2", NOW, GRACE, TTL, MAX);

		// when
		Rotation grace = store().rotate(sessionId, "h1", "h2b", NOW.plusSeconds(5), GRACE, TTL, MAX);

		// then: h2와 h2b 중 브라우저에 남은 쪽으로 다음 회전을 할 수 있다
		assertThat(grace).isEqualTo(new Rotation(Outcome.GRACE, 7L, TTL));
		assertThat(store().findOwner(sessionId, "h2")).contains(7L);
		assertThat(store().rotate(sessionId, "h2b", "h3", NOW.plusSeconds(6), GRACE, TTL, MAX).outcome())
			.isEqualTo(Outcome.ROTATED);
	}

	@Test
	void 유예_시간이_지난_직전_토큰은_재사용으로_보고_세션을_지운다() {
		// given
		String sessionId = newSessionId();
		store().create(sessionId, 7L, "h1", NOW, TTL);
		store().rotate(sessionId, "h1", "h2", NOW, GRACE, TTL, MAX);

		// when
		Rotation reused = store().rotate(sessionId, "h1", "h3", NOW.plusSeconds(11), GRACE, TTL, MAX);

		// then: 정상 사용자의 h2도 함께 무효가 된다(탈취 의심 세션 전체 종료)
		assertThat(reused).isEqualTo(new Rotation(Outcome.REUSED, 7L, Duration.ZERO));
		assertThat(store().isActive(sessionId)).isFalse();
		assertThat(store().rotate(sessionId, "h2", "h4", NOW.plusSeconds(12), GRACE, TTL, MAX).outcome())
			.isEqualTo(Outcome.INVALID);
	}

	@Test
	void 세션이_없거나_모르는_토큰이면_회전하지_않는다() {
		// given
		String sessionId = newSessionId();
		store().create(sessionId, 7L, "h1", NOW, TTL);

		// when, then
		assertThat(store().rotate(sessionId, "unknown", "h2", NOW, GRACE, TTL, MAX)).isEqualTo(Rotation.INVALID);
		assertThat(store().rotate(newSessionId(), "h1", "h2", NOW, GRACE, TTL, MAX)).isEqualTo(Rotation.INVALID);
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

	@Test
	void 최대_수명에_가까우면_남은_기간만큼만_연장한다() {
		// given: 로그인한 지 20일이 지났다
		String sessionId = newSessionId();
		store().create(sessionId, 7L, "h1", NOW, TTL);

		// when
		Rotation rotation = store().rotate(sessionId, "h1", "h2", NOW.plus(Duration.ofDays(20)), GRACE, TTL, MAX);

		// then: 14일이 아니라 최대 수명까지 남은 10일
		assertThat(rotation.remaining()).isEqualTo(Duration.ofDays(10));
		assertThat(redisTemplate.getExpire("auth:session:" + sessionId)).isBetween(Duration.ofDays(10).toSeconds() - 5,
				Duration.ofDays(10).toSeconds());
	}

	@Test
	void 최대_수명이_지난_세션은_회전하지_않고_지운다() {
		// given
		String sessionId = newSessionId();
		store().create(sessionId, 7L, "h1", NOW, TTL);

		// when
		Rotation rotation = store().rotate(sessionId, "h1", "h2", NOW.plus(MAX), GRACE, TTL, MAX);

		// then
		assertThat(rotation).isEqualTo(new Rotation(Outcome.EXPIRED, 7L, Duration.ZERO));
		assertThat(rotation.succeeded()).isFalse();
		assertThat(store().isActive(sessionId)).isFalse();
	}

	@Test
	void 회원의_세션이_상한을_넘으면_가장_오래된_세션부터_지운다() {
		// given: 상한 2개에 세션 3개를 차례로 만든다
		String oldest = newSessionId();
		String middle = newSessionId();
		String newest = newSessionId();
		store().create(oldest, MEMBER_ID, "h1", NOW, TTL);
		store().register(MEMBER_ID, oldest, NOW, 2, MAX);
		store().create(middle, MEMBER_ID, "h2", NOW.plusSeconds(1), TTL);
		store().register(MEMBER_ID, middle, NOW.plusSeconds(1), 2, MAX);
		store().create(newest, MEMBER_ID, "h3", NOW.plusSeconds(2), TTL);

		// when
		List<String> evicted = store().register(MEMBER_ID, newest, NOW.plusSeconds(2), 2, MAX);

		// then
		assertThat(evicted).containsExactly(oldest);
		assertThat(store().isActive(oldest)).isFalse();
		assertThat(store().isActive(middle)).isTrue();
		assertThat(redisTemplate.opsForZSet().range(memberKey(), 0, -1)).containsExactly(middle, newest);
		assertThat(redisTemplate.getExpire(memberKey())).isBetween(MAX.toSeconds() - 5, MAX.toSeconds());
	}

	@Test
	void 이미_지워진_세션은_상한_계산에서_빼고_목록에서_정리한다() {
		// given: 첫 세션은 로그아웃으로 지워졌다
		String loggedOut = newSessionId();
		String current = newSessionId();
		store().create(loggedOut, MEMBER_ID, "h1", NOW, TTL);
		store().register(MEMBER_ID, loggedOut, NOW, 1, MAX);
		store().delete(loggedOut);
		store().create(current, MEMBER_ID, "h2", NOW.plusSeconds(1), TTL);

		// when
		List<String> evicted = store().register(MEMBER_ID, current, NOW.plusSeconds(1), 1, MAX);

		// then
		assertThat(evicted).isEmpty();
		assertThat(store().isActive(current)).isTrue();
		assertThat(redisTemplate.opsForZSet().range(memberKey(), 0, -1)).containsExactly(current);
	}

	@Test
	void 회원의_모든_세션을_지운다() {
		// given
		String first = newSessionId();
		String second = newSessionId();
		store().create(first, MEMBER_ID, "h1", NOW, TTL);
		store().register(MEMBER_ID, first, NOW, 5, MAX);
		store().create(second, MEMBER_ID, "h2", NOW, TTL);
		store().register(MEMBER_ID, second, NOW, 5, MAX);

		// when
		int deleted = store().deleteAll(MEMBER_ID);

		// then
		assertThat(deleted).isEqualTo(2);
		assertThat(store().isActive(first)).isFalse();
		assertThat(store().isActive(second)).isFalse();
		assertThat(redisTemplate.hasKey(memberKey())).isFalse();
	}

	private static String memberKey() {
		return "auth:member-sessions:" + MEMBER_ID;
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
