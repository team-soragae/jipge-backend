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
import com.soragae.jipge.domain.auth.token.DeviceSessionStore.Ownership;
import com.soragae.jipge.domain.auth.token.DeviceSessionStore.OwnershipStatus;
import com.soragae.jipge.domain.auth.token.DeviceSessionStore.Rotation;

/**
 * {@link ValkeyDeviceSessionStore}를 실제 Valkey로 검증한다(Valkey 실행 필요).
 *
 * <p>스크립트는 Valkey 시계로 시각을 판단하므로, 시간이 지난 상황은 세션의 {@code createdAt}·{@code previousUntil}을
 * 직접 바꿔 만든다. 회원별 세션 목록은 실제 회원과 겹치지 않도록 음수 회원 ID를 쓴다. 테스트마다 무작위 세션 ID를 쓰고
 * 끝나면 지운다.
 */
@DataRedisTest
class ValkeyDeviceSessionStoreTest {

	private static final Instant NOW = Instant.parse("2026-12-17T03:00:00Z");

	private static final Duration TTL = Duration.ofDays(14);

	private static final Duration GRACE = Duration.ofSeconds(30);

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
	void 기기_세션을_해시_키로_만료_시간과_함께_저장하고_Valkey_시계로_로그인_시각을_기록한다() {
		// given
		String sessionId = newSessionId();
		Instant before = Instant.now().minusSeconds(5);

		// when
		Instant createdAt = store().create(sessionId, 7L, "h1", TTL);

		// then
		assertThat(createdAt).isBetween(before, Instant.now().plusSeconds(5));
		assertThat(field(sessionId, "createdAt")).isEqualTo(Long.toString(createdAt.toEpochMilli()));
		assertThat(field(sessionId, "member")).isEqualTo("7");
		assertThat(redisTemplate.getExpire(key(sessionId))).isBetween(TTL.toSeconds() - 5, TTL.toSeconds());
		assertThat(store().isActive(sessionId)).isTrue();
		assertThat(store().findOwner(sessionId, "h1")).isEqualTo(owned(7L));
		assertThat(store().findOwner(newSessionId(), "h1")).isEqualTo(Ownership.NONE);
	}

	@Test
	void 현재_토큰으로_회전하면_새_토큰이_현재_토큰이_되고_예전_토큰은_직전_토큰이_된다() {
		// given
		String sessionId = newSessionId();
		store().create(sessionId, 7L, "h1", TTL);

		// when
		Rotation rotation = store().rotate(sessionId, "h1", "h2", GRACE, TTL, MAX);

		// then
		assertThat(rotation).isEqualTo(new Rotation(Outcome.ROTATED, 7L, TTL));
		assertThat(field(sessionId, "previous")).isEqualTo("h1");
		assertThat(store().rotate(sessionId, "h2", "h3", GRACE, TTL, MAX).outcome()).isEqualTo(Outcome.ROTATED);
	}

	@Test
	void 유예_시간_안의_직전_토큰은_대체_토큰을_발급하고_어느_토큰으로든_다음_회전을_할_수_있다() {
		// given: h1 → h2로 회전한 뒤, 같은 h1으로 요청 두 개가 더 들어온다(응답 유실, 동시 재발급)
		String sessionId = newSessionId();
		store().create(sessionId, 7L, "h1", TTL);
		store().rotate(sessionId, "h1", "h2", GRACE, TTL, MAX);

		// when
		Rotation second = store().rotate(sessionId, "h1", "h2b", GRACE, TTL, MAX);
		Rotation third = store().rotate(sessionId, "h1", "h2c", GRACE, TTL, MAX);

		// then: 세 응답(h2, h2b, h2c) 중 어느 것이 브라우저에 남아도 쓸 수 있다
		assertThat(second).isEqualTo(new Rotation(Outcome.GRACE, 7L, TTL));
		assertThat(third.outcome()).isEqualTo(Outcome.GRACE);
		assertThat(store().findOwner(sessionId, "h2")).isEqualTo(owned(7L));
		assertThat(store().findOwner(sessionId, "h2b")).isEqualTo(owned(7L));
		assertThat(store().findOwner(sessionId, "h2c")).isEqualTo(owned(7L));
		assertThat(store().rotate(sessionId, "h2b", "h3", GRACE, TTL, MAX).outcome()).isEqualTo(Outcome.ROTATED);
	}

	@Test
	void 대체_토큰은_최근_몇_개만_기억한다() {
		// given
		String sessionId = newSessionId();
		store().create(sessionId, 7L, "h1", TTL);
		store().rotate(sessionId, "h1", "h2", GRACE, TTL, MAX);

		// when: 유예 시간 안에 직전 토큰이 상한보다 많이 들어온다
		for (int i = 1; i <= ValkeyDeviceSessionStore.MAX_ALTERNATES + 1; i++) {
			store().rotate(sessionId, "h1", "alt" + i, GRACE, TTL, MAX);
		}

		// then: 가장 먼저 발급한 대체 토큰만 잊는다. 잊은 토큰은 예전 토큰으로 보고 세션을 지운다
		assertThat(store().findOwner(sessionId, "alt" + (ValkeyDeviceSessionStore.MAX_ALTERNATES + 1)))
			.isEqualTo(owned(7L));
		assertThat(store().findOwner(sessionId, "alt2")).isEqualTo(owned(7L));
		assertThat(store().findOwner(sessionId, "alt1")).isEqualTo(new Ownership(OwnershipStatus.REUSED, 7L));
		assertThat(store().isActive(sessionId)).isFalse();
	}

	@Test
	void 유예_시간이_지난_직전_토큰은_재사용으로_보고_세션을_지운다() {
		// given: h1 → h2로 회전한 뒤 유예 시간이 지났다
		String sessionId = newSessionId();
		store().create(sessionId, 7L, "h1", TTL);
		store().rotate(sessionId, "h1", "h2", GRACE, TTL, MAX);
		setField(sessionId, "previousUntil", Instant.now().minusSeconds(1));

		// when
		Rotation reused = store().rotate(sessionId, "h1", "h3", GRACE, TTL, MAX);

		// then: 정상 사용자의 h2도 함께 무효가 된다(탈취 의심 세션 전체 종료)
		assertThat(reused).isEqualTo(new Rotation(Outcome.REUSED, 7L, Duration.ZERO));
		assertThat(store().isActive(sessionId)).isFalse();
		assertThat(store().rotate(sessionId, "h2", "h4", GRACE, TTL, MAX)).isEqualTo(Rotation.INVALID);
	}

	@Test
	void 세션이_없으면_회전하지_않는다() {
		assertThat(store().rotate(newSessionId(), "h1", "h2", GRACE, TTL, MAX)).isEqualTo(Rotation.INVALID);
	}

	@Test
	void 두_번_넘게_회전된_옛_토큰은_재사용으로_보고_세션을_지운다() {
		// given: 공격자가 훔친 h1을 h2, h3으로 두 번 회전했다
		String sessionId = newSessionId();
		store().create(sessionId, 7L, "h1", TTL);
		store().rotate(sessionId, "h1", "h2", GRACE, TTL, MAX);
		store().rotate(sessionId, "h2", "h3", GRACE, TTL, MAX);

		// when: 원래 사용자가 h1을 보낸다
		Ownership ownership = store().findOwner(sessionId, "h1");

		// then: 공격자의 h3도 함께 무효가 된다
		assertThat(ownership).isEqualTo(new Ownership(OwnershipStatus.REUSED, 7L));
		assertThat(store().isActive(sessionId)).isFalse();
		assertThat(store().rotate(sessionId, "h3", "h4", GRACE, TTL, MAX)).isEqualTo(Rotation.INVALID);
	}

	@Test
	void 회전할_때도_옛_토큰이면_재사용으로_보고_세션을_지운다() {
		// given
		String sessionId = newSessionId();
		store().create(sessionId, 7L, "h1", TTL);
		store().rotate(sessionId, "h1", "h2", GRACE, TTL, MAX);
		store().rotate(sessionId, "h2", "h3", GRACE, TTL, MAX);

		// when
		Rotation rotation = store().rotate(sessionId, "h1", "x", GRACE, TTL, MAX);

		// then
		assertThat(rotation).isEqualTo(new Rotation(Outcome.REUSED, 7L, Duration.ZERO));
		assertThat(store().isActive(sessionId)).isFalse();
	}

	@Test
	void 현재_토큰으로_회전하는_순간_다른_탭이_대체_토큰을_보내도_유예_시간_안이면_받아_준다() {
		// given: h1 → h2(현재), h2b(대체)가 발급된 뒤, 한 요청은 h2로 회전했다
		String sessionId = newSessionId();
		store().create(sessionId, 7L, "h1", TTL);
		store().rotate(sessionId, "h1", "h2", GRACE, TTL, MAX);
		store().rotate(sessionId, "h1", "h2b", GRACE, TTL, MAX);
		store().rotate(sessionId, "h2", "h3", GRACE, TTL, MAX);

		// when: 거의 동시에 다른 요청이 h2b를 보낸다
		Rotation rotation = store().rotate(sessionId, "h2b", "h3b", GRACE, TTL, MAX);

		// then: 같은 브라우저의 정상 요청이므로 세션을 지우지 않는다
		assertThat(rotation.outcome()).isEqualTo(Outcome.GRACE);
		assertThat(store().findOwner(sessionId, "h3")).isEqualTo(owned(7L));
		assertThat(store().findOwner(sessionId, "h3b")).isEqualTo(owned(7L));
	}

	@Test
	void 최대_수명에_가까우면_남은_기간만큼만_연장한다() {
		// given: 로그인한 지 20일이 지났다
		String sessionId = newSessionId();
		store().create(sessionId, 7L, "h1", TTL);
		setField(sessionId, "createdAt", Instant.now().minus(Duration.ofDays(20)));

		// when
		Rotation rotation = store().rotate(sessionId, "h1", "h2", GRACE, TTL, MAX);

		// then: 14일이 아니라 최대 수명까지 남은 약 10일
		assertThat(rotation.remaining()).isBetween(Duration.ofDays(10).minusSeconds(5), Duration.ofDays(10));
		assertThat(redisTemplate.getExpire(key(sessionId))).isBetween(Duration.ofDays(10).toSeconds() - 5,
				Duration.ofDays(10).toSeconds());
	}

	@Test
	void 최대_수명이_지난_세션은_회전하지_않고_지운다() {
		// given
		String sessionId = newSessionId();
		store().create(sessionId, 7L, "h1", TTL);
		setField(sessionId, "createdAt", Instant.now().minus(MAX).minusSeconds(1));

		// when
		Rotation rotation = store().rotate(sessionId, "h1", "h2", GRACE, TTL, MAX);

		// then
		assertThat(rotation).isEqualTo(new Rotation(Outcome.EXPIRED, 7L, Duration.ZERO));
		assertThat(rotation.succeeded()).isFalse();
		assertThat(store().isActive(sessionId)).isFalse();
	}

	@Test
	void 로그인_시각이_없는_손상된_세션은_회전하지_않고_지운다() {
		// given
		String sessionId = newSessionId();
		redisTemplate.opsForHash().put(key(sessionId), "member", "7");
		redisTemplate.opsForHash().put(key(sessionId), "current", "h1");

		// when
		Rotation rotation = store().rotate(sessionId, "h1", "h2", GRACE, TTL, MAX);

		// then: 스크립트 오류(500)가 반복되지 않고 세션이 정리된다
		assertThat(rotation.outcome()).isEqualTo(Outcome.EXPIRED);
		assertThat(store().isActive(sessionId)).isFalse();
	}

	@Test
	void 회원의_세션이_상한을_넘으면_가장_오래_쓰지_않은_세션부터_지운다() {
		// given: 상한 2개. 가장 먼저 만든 세션은 최근에 재발급해 썼다
		String recentlyUsed = newSessionId();
		String idle = newSessionId();
		String newest = newSessionId();
		createTracked(recentlyUsed, NOW);
		createTracked(idle, NOW.plusSeconds(1));
		store().track(MEMBER_ID, recentlyUsed, NOW.plusSeconds(2), MAX);
		createTracked(newest, NOW.plusSeconds(3));

		// when
		List<String> evicted = store().enforceLimit(MEMBER_ID, 2);

		// then: 만든 순서가 아니라 마지막 사용 순서로 정리한다
		assertThat(evicted).containsExactly(idle);
		assertThat(store().isActive(idle)).isFalse();
		assertThat(store().isActive(recentlyUsed)).isTrue();
		assertThat(redisTemplate.opsForZSet().range(memberKey(), 0, -1)).containsExactly(recentlyUsed, newest);
		assertThat(redisTemplate.getExpire(memberKey())).isBetween(MAX.toSeconds() - 5, MAX.toSeconds());
	}

	@Test
	void 이미_지워진_세션과_만들어지지_않은_세션은_상한_계산에서_빼고_목록에서_정리한다() {
		// given: 첫 세션은 로그아웃했고, 둘째는 목록에 넣은 뒤 생성에 실패했다
		String loggedOut = newSessionId();
		String failed = newSessionId();
		String current = newSessionId();
		createTracked(loggedOut, NOW);
		store().delete(loggedOut);
		store().track(MEMBER_ID, failed, NOW.plusSeconds(1), MAX);
		createTracked(current, NOW.plusSeconds(2));

		// when
		List<String> evicted = store().enforceLimit(MEMBER_ID, 1);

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
		createTracked(first, NOW);
		createTracked(second, NOW);

		// when
		int deleted = store().deleteAll(MEMBER_ID);

		// then
		assertThat(deleted).isEqualTo(2);
		assertThat(store().isActive(first)).isFalse();
		assertThat(store().isActive(second)).isFalse();
		assertThat(redisTemplate.hasKey(memberKey())).isFalse();
	}

	@Test
	void 세션의_토큰을_보내야만_세션을_지울_수_있다() {
		// given: 대체 토큰으로도 지울 수 있다
		String sessionId = newSessionId();
		store().create(sessionId, 7L, "h1", TTL);
		store().rotate(sessionId, "h1", "h2", GRACE, TTL, MAX);
		store().rotate(sessionId, "h1", "h2b", GRACE, TTL, MAX);

		// when
		var wrongToken = store().revoke(sessionId, "unknown");
		var alternateToken = store().revoke(sessionId, "h2b");

		// then
		assertThat(wrongToken).isEmpty();
		assertThat(alternateToken).contains(7L);
		assertThat(store().isActive(sessionId)).isFalse();
	}

	@Test
	void 세션_ID로_세션을_지운다() {
		// given
		String sessionId = newSessionId();
		store().create(sessionId, 7L, "h1", TTL);

		// when
		store().delete(sessionId);
		store().delete(newSessionId());

		// then
		assertThat(store().isActive(sessionId)).isFalse();
	}

	private static Ownership owned(long memberId) {
		return new Ownership(OwnershipStatus.OWNED, memberId);
	}

	private void createTracked(String sessionId, Instant usedAt) {
		store().track(MEMBER_ID, sessionId, usedAt, MAX);
		store().create(sessionId, MEMBER_ID, "h-" + sessionId, TTL);
	}

	private String field(String sessionId, String name) {
		Object value = redisTemplate.opsForHash().get(key(sessionId), name);
		return (value != null) ? value.toString() : null;
	}

	private void setField(String sessionId, String name, Instant value) {
		redisTemplate.opsForHash().put(key(sessionId), name, Long.toString(value.toEpochMilli()));
	}

	private ValkeyDeviceSessionStore store() {
		return new ValkeyDeviceSessionStore(redisTemplate);
	}

	private static String key(String sessionId) {
		return "auth:session:" + sessionId;
	}

	private static String memberKey() {
		return "auth:member-sessions:" + MEMBER_ID;
	}

	private String newSessionId() {
		String sessionId = "test-" + UUID.randomUUID();
		createdKeys.add(key(sessionId));
		return sessionId;
	}

}
