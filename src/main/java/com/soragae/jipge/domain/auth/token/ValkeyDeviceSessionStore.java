package com.soragae.jipge.domain.auth.token;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * Valkey에 저장하는 기기 세션.
 *
 * <pre>
 * {@value #KEY_PREFIX}{세션 ID} (해시, TTL = 리프레시 유효 기간 14일, 회전할 때마다 연장)
 *   member        회원 ID
 *   current       현재 리프레시 토큰 해시
 *   alternate     대체 리프레시 토큰 해시(없을 수 있음)
 *   previous      직전 리프레시 토큰 해시(없을 수 있음)
 *   previousUntil 직전 토큰 유예 종료 시각(epoch ms)
 *   createdAt     로그인 시각(epoch ms)
 *
 * {@value #MEMBER_KEY_PREFIX}{회원 ID} (정렬 집합, TTL = 세션 최대 수명, 로그인할 때마다 연장)
 *   세션 ID → 로그인 시각(epoch ms)
 * </pre>
 *
 * <p>FastAPI는 세션 JWT의 {@code sid}로 {@code EXISTS} {@value #KEY_PREFIX}{sid}만 확인하면 된다. 스크립트는 모두 키
 * 하나만 다루므로 클러스터 모드에서도 슬롯이 갈리지 않는다. 회원별 목록은 세션 키와 슬롯이 다를 수 있어 명령을 나눠
 * 보낸다. 목록과 세션이 잠시 어긋나도(로그아웃한 세션이 목록에 남음) 다음 로그인 때 정리되므로 문제가 없다.
 */
@Component
public class ValkeyDeviceSessionStore implements DeviceSessionStore {

	/** 기기 세션 키 접두어. FastAPI와 공유하는 형식이다. */
	public static final String KEY_PREFIX = "auth:session:";

	/** 회원별 세션 목록 키 접두어. */
	static final String MEMBER_KEY_PREFIX = "auth:member-sessions:";

	private static final String MEMBER = "member";

	private static final String CURRENT = "current";

	private static final String ALTERNATE = "alternate";

	private static final String PREVIOUS = "previous";

	private static final RedisScript<Long> CREATE_SCRIPT = RedisScript.of("""
			redis.call('HSET', KEYS[1], 'member', ARGV[1], 'current', ARGV[2], 'createdAt', ARGV[3])
			redis.call('PEXPIRE', KEYS[1], ARGV[4])
			return 1
			""", Long.class);

	/**
	 * ARGV: 보낸 토큰 해시, 새 토큰 해시, 현재 시각(ms), 유예 종료 시각(ms), 세션 TTL(ms), 최대 수명(ms).
	 *
	 * <ul>
	 *   <li>최대 수명이 지난 세션: 세션 삭제 → {@code EXPIRED:회원ID:0}</li>
	 *   <li>현재·대체 토큰: 직전 = 보낸 토큰, 현재 = 새 토큰, 대체 삭제 → {@code ROTATED:회원ID:남은 TTL(ms)}</li>
	 *   <li>유예 시간 안의 직전 토큰: 대체 = 새 토큰. 현재 토큰도 그대로 둬, 어느 응답이 브라우저에 남든 쓸 수 있다 →
	 *       {@code GRACE:회원ID:남은 TTL(ms)}</li>
	 *   <li>유예 시간이 지난 직전 토큰: 세션 삭제 → {@code REUSED:회원ID:0}</li>
	 *   <li>그 밖: nil</li>
	 * </ul>
	 *
	 * <p>남은 TTL은 세션 TTL과 최대 수명까지 남은 시간 중 짧은 쪽이다.
	 */
	private static final RedisScript<String> ROTATE_SCRIPT = RedisScript.of("""
			local s = redis.call('HMGET', KEYS[1], 'member', 'current', 'alternate', 'previous', 'previousUntil',
			  'createdAt')
			local member = s[1]
			if not member then
			  return false
			end
			local presented = ARGV[1]
			if presented ~= s[2] and presented ~= s[3] and presented ~= s[4] then
			  return false
			end
			local now = tonumber(ARGV[3])
			local remaining = tonumber(s[6]) + tonumber(ARGV[6]) - now
			if remaining <= 0 then
			  redis.call('DEL', KEYS[1])
			  return 'EXPIRED:' .. member .. ':0'
			end
			local ttl = math.min(tonumber(ARGV[5]), remaining)
			if presented == s[2] or presented == s[3] then
			  redis.call('HSET', KEYS[1], 'current', ARGV[2], 'previous', presented, 'previousUntil', ARGV[4])
			  redis.call('HDEL', KEYS[1], 'alternate')
			  redis.call('PEXPIRE', KEYS[1], ttl)
			  return 'ROTATED:' .. member .. ':' .. ttl
			end
			if s[5] and now <= tonumber(s[5]) then
			  redis.call('HSET', KEYS[1], 'alternate', ARGV[2])
			  redis.call('PEXPIRE', KEYS[1], ttl)
			  return 'GRACE:' .. member .. ':' .. ttl
			end
			redis.call('DEL', KEYS[1])
			return 'REUSED:' .. member .. ':0'
			""", String.class);

	/** ARGV: 보낸 토큰 해시. 현재·대체·직전 토큰 중 하나와 같으면 세션을 지우고 회원 ID를 돌려준다. */
	private static final RedisScript<String> REVOKE_SCRIPT = RedisScript.of("""
			local s = redis.call('HMGET', KEYS[1], 'member', 'current', 'alternate', 'previous')
			if not s[1] then
			  return false
			end
			if ARGV[1] == s[2] or ARGV[1] == s[3] or ARGV[1] == s[4] then
			  redis.call('DEL', KEYS[1])
			  return s[1]
			end
			return false
			""", String.class);

	private final StringRedisTemplate redisTemplate;

	public ValkeyDeviceSessionStore(StringRedisTemplate redisTemplate) {
		this.redisTemplate = redisTemplate;
	}

	@Override
	public void create(String sessionId, long memberId, String tokenHash, Instant createdAt, Duration ttl) {
		this.redisTemplate.execute(CREATE_SCRIPT, List.of(key(sessionId)), Long.toString(memberId), tokenHash,
				Long.toString(createdAt.toEpochMilli()), Long.toString(ttl.toMillis()));
	}

	@Override
	public List<String> register(long memberId, String sessionId, Instant createdAt, int maxSessions,
			Duration listTtl) {
		String listKey = memberKey(memberId);
		this.redisTemplate.opsForZSet().add(listKey, sessionId, createdAt.toEpochMilli());
		this.redisTemplate.expire(listKey, listTtl);
		Set<String> sessionIds = this.redisTemplate.opsForZSet().range(listKey, 0, -1);
		if (sessionIds == null) {
			return List.of();
		}
		// 오래된 순으로 살아 있는 세션만 남기고, 만료·삭제된 세션은 목록에서 뺀다.
		List<String> alive = new ArrayList<>();
		List<String> gone = new ArrayList<>();
		for (String id : sessionIds) {
			(isActive(id) ? alive : gone).add(id);
		}
		List<String> evicted = new ArrayList<>(alive.subList(0, Math.max(0, alive.size() - maxSessions)));
		evicted.forEach(this::delete);
		gone.addAll(evicted);
		if (!gone.isEmpty()) {
			this.redisTemplate.opsForZSet().remove(listKey, gone.toArray());
		}
		return evicted;
	}

	@Override
	public int deleteAll(long memberId) {
		String listKey = memberKey(memberId);
		Set<String> sessionIds = this.redisTemplate.opsForZSet().range(listKey, 0, -1);
		int deleted = 0;
		if (sessionIds != null) {
			for (String id : sessionIds) {
				if (Boolean.TRUE.equals(this.redisTemplate.delete(key(id)))) {
					deleted++;
				}
			}
		}
		this.redisTemplate.delete(listKey);
		return deleted;
	}

	@Override
	public Optional<Long> findOwner(String sessionId, String tokenHash) {
		List<Object> values = this.redisTemplate.opsForHash()
			.multiGet(key(sessionId), List.of(MEMBER, CURRENT, ALTERNATE, PREVIOUS));
		Object member = values.get(0);
		if (member == null || !values.subList(1, 4).contains(tokenHash)) {
			return Optional.empty();
		}
		return Optional.of(Long.parseLong(member.toString()));
	}

	@Override
	public Rotation rotate(String sessionId, String presentedHash, String newHash, Instant now, Duration reuseGrace,
			Duration ttl, Duration maxLifetime) {
		String result = this.redisTemplate.execute(ROTATE_SCRIPT, List.of(key(sessionId)), presentedHash, newHash,
				Long.toString(now.toEpochMilli()), Long.toString(now.plus(reuseGrace).toEpochMilli()),
				Long.toString(ttl.toMillis()), Long.toString(maxLifetime.toMillis()));
		if (result == null) {
			return Rotation.INVALID;
		}
		String[] parts = result.split(":");
		return new Rotation(Outcome.valueOf(parts[0]), Long.parseLong(parts[1]),
				Duration.ofMillis(Long.parseLong(parts[2])));
	}

	@Override
	public Optional<Long> revoke(String sessionId, String tokenHash) {
		String member = this.redisTemplate.execute(REVOKE_SCRIPT, List.of(key(sessionId)), tokenHash);
		return Optional.ofNullable(member).map(Long::parseLong);
	}

	@Override
	public void delete(String sessionId) {
		this.redisTemplate.delete(key(sessionId));
	}

	@Override
	public boolean isActive(String sessionId) {
		return Boolean.TRUE.equals(this.redisTemplate.hasKey(key(sessionId)));
	}

	private static String key(String sessionId) {
		return KEY_PREFIX + sessionId;
	}

	private static String memberKey(long memberId) {
		return MEMBER_KEY_PREFIX + memberId;
	}

}
