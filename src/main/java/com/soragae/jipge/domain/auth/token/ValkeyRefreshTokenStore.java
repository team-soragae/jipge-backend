package com.soragae.jipge.domain.auth.token;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * Valkey에 저장하는 리프레시 토큰.
 *
 * <pre>
 * {@value #KEY_PREFIX}{토큰 해시}       = 회원 ID   (TTL = 리프레시 유효 기간, 14일)
 * {@value #GRACE_KEY_PREFIX}{토큰 해시} = 회원 ID   (TTL = 재사용 유예 시간, 10초. 회전된 토큰)
 * </pre>
 */
@Component
public class ValkeyRefreshTokenStore implements RefreshTokenStore {

	static final String KEY_PREFIX = "auth:refresh:";

	static final String GRACE_KEY_PREFIX = "auth:refresh-grace:";

	private static final String ROTATED = "ROTATED:";

	private static final String GRACE = "GRACE:";

	/**
	 * 유효한 토큰이면 지우고 유예 키로 옮긴 뒤 {@code ROTATED:회원ID}, 이미 회전된 토큰이 유예 시간 안이면
	 * {@code GRACE:회원ID}, 둘 다 아니면 nil을 돌려준다. 스크립트는 Valkey에서 한 번에 실행되어 다른 요청이 끼어들지 않는다.
	 */
	private static final RedisScript<String> CONSUME_SCRIPT = RedisScript.of("""
			local memberId = redis.call('GETDEL', KEYS[1])
			if memberId then
			  if tonumber(ARGV[1]) > 0 then
			    redis.call('SET', KEYS[2], memberId, 'PX', ARGV[1])
			  end
			  return 'ROTATED:' .. memberId
			end
			memberId = redis.call('GET', KEYS[2])
			if memberId then
			  return 'GRACE:' .. memberId
			end
			return false
			""", String.class);

	private final StringRedisTemplate redisTemplate;

	public ValkeyRefreshTokenStore(StringRedisTemplate redisTemplate) {
		this.redisTemplate = redisTemplate;
	}

	@Override
	public void save(String tokenHash, long memberId, Duration ttl) {
		this.redisTemplate.opsForValue().set(KEY_PREFIX + tokenHash, Long.toString(memberId), ttl);
	}

	@Override
	public Optional<RefreshTokenUse> consume(String tokenHash, Duration reuseGrace) {
		String result = this.redisTemplate.execute(CONSUME_SCRIPT,
				List.of(KEY_PREFIX + tokenHash, GRACE_KEY_PREFIX + tokenHash), Long.toString(reuseGrace.toMillis()));
		if (result == null) {
			return Optional.empty();
		}
		if (result.startsWith(ROTATED)) {
			return Optional.of(new RefreshTokenUse(Long.parseLong(result.substring(ROTATED.length())), false));
		}
		return Optional.of(new RefreshTokenUse(Long.parseLong(result.substring(GRACE.length())), true));
	}

	@Override
	public void delete(String tokenHash) {
		this.redisTemplate.delete(List.of(KEY_PREFIX + tokenHash, GRACE_KEY_PREFIX + tokenHash));
	}

}
