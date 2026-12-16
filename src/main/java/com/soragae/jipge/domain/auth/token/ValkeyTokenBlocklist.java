package com.soragae.jipge.domain.auth.token;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Valkey에 저장하는 차단 목록.
 *
 * <pre>
 * {@value #KEY_PREFIX}{jti} = "1"   (TTL = 세션 JWT의 남은 유효 시간)
 * </pre>
 *
 * FastAPI는 같은 키가 있는지만 확인하면 된다. 만료 시각에 맞춰 키가 사라지므로 따로 정리하지 않는다.
 */
@Component
public class ValkeyTokenBlocklist implements TokenBlocklist {

	/** 차단 목록 키 접두어. FastAPI와 공유하는 형식이다. */
	public static final String KEY_PREFIX = "auth:blocklist:";

	private static final String BLOCKED = "1";

	private final StringRedisTemplate redisTemplate;

	private final Clock clock;

	public ValkeyTokenBlocklist(StringRedisTemplate redisTemplate, Clock clock) {
		this.redisTemplate = redisTemplate;
		this.clock = clock;
	}

	@Override
	public void block(String tokenId, Instant expiresAt) {
		Duration remaining = Duration.between(Instant.now(this.clock), expiresAt);
		if (remaining.isNegative() || remaining.isZero()) {
			return;
		}
		this.redisTemplate.opsForValue().set(KEY_PREFIX + tokenId, BLOCKED, remaining);
	}

	@Override
	public boolean isBlocked(String tokenId) {
		return Boolean.TRUE.equals(this.redisTemplate.hasKey(KEY_PREFIX + tokenId));
	}

}
