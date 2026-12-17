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
 * {@value #KEY_PREFIX}{세션 ID} (해시, TTL = 리프레시 유효 기간 14일, 회전할 때마다 연장하되 최대 수명까지)
 *   member        회원 ID
 *   current       현재 리프레시 토큰 해시
 *   alternates    대체 리프레시 토큰 해시(쉼표로 구분, 최근 {@value #MAX_ALTERNATES}개, 없을 수 있음)
 *   previous      직전 회전 때 쓸 수 있던 토큰 해시(쉼표로 구분, 그때의 현재·대체 토큰, 없을 수 있음)
 *   previousUntil 직전 토큰 유예 종료 시각(epoch ms)
 *   createdAt     로그인 시각(epoch ms)
 *
 * {@value #MEMBER_KEY_PREFIX}{회원 ID} (정렬 집합, TTL = 세션 최대 수명, 로그인·재발급할 때마다 연장)
 *   세션 ID → 마지막 사용 시각(epoch ms)
 * </pre>
 *
 * <p>스크립트는 현재 시각을 Valkey의 {@code TIME}으로 얻는다. 서버가 여러 대여도 유예 시간과 최대 수명을 같은 시계로
 * 판단한다.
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

	/** 유예 시간 안에 발급한 대체 토큰을 몇 개까지 기억할지. 동시 재발급 요청 수보다 넉넉하게 둔다. */
	static final int MAX_ALTERNATES = 3;

	private static final String OWNED = "OWNED";

	/** Valkey 시계로 현재 시각(epoch ms)을 구하는 스크립트 조각. */
	private static final String NOW = """
			local time = redis.call('TIME')
			local now = tonumber(time[1]) * 1000 + math.floor(tonumber(time[2]) / 1000)
			""";

	/** 토큰 해시가 쉼표로 구분한 목록에 있는지 확인하는 스크립트 조각. */
	private static final String CONTAINS = """
			local function contains(list, hash)
			  return list and list ~= '' and string.find(',' .. list .. ',', ',' .. hash .. ',', 1, true) ~= nil
			end
			""";

	/** ARGV: 회원 ID, 토큰 해시, 세션 TTL(ms). 로그인 시각(epoch ms)을 돌려준다. */
	private static final RedisScript<Long> CREATE_SCRIPT = RedisScript.of(NOW + """
			redis.call('HSET', KEYS[1], 'member', ARGV[1], 'current', ARGV[2], 'createdAt', string.format('%.0f', now))
			redis.call('PEXPIRE', KEYS[1], ARGV[3])
			return now
			""", Long.class);

	/**
	 * ARGV: 보낸 토큰 해시. 세션이 없으면 nil, 현재·대체·직전 토큰이면 {@code OWNED:회원ID}, 그 밖의 토큰(예전에 회전된
	 * 토큰)이면 세션을 지우고 {@code REUSED:회원ID}.
	 */
	private static final RedisScript<String> FIND_OWNER_SCRIPT = RedisScript.of(CONTAINS + """
			local s = redis.call('HMGET', KEYS[1], 'member', 'current', 'alternates', 'previous')
			if not s[1] then
			  return false
			end
			if ARGV[1] == s[2] or contains(s[3], ARGV[1]) or contains(s[4], ARGV[1]) then
			  return 'OWNED:' .. s[1]
			end
			redis.call('DEL', KEYS[1])
			return 'REUSED:' .. s[1]
			""", String.class);

	/**
	 * ARGV: 보낸 토큰 해시, 새 토큰 해시, 유예 시간(ms), 세션 TTL(ms), 최대 수명(ms), 대체 토큰 최대 개수.
	 *
	 * <ul>
	 *   <li>세션이 없음: nil</li>
	 *   <li>현재·대체·직전 토큰이 아님(예전에 회전된 토큰): 세션 삭제 → {@code REUSED:회원ID:0}</li>
	 *   <li>최대 수명이 지났거나 로그인 시각이 없는(손상된) 세션: 세션 삭제 → {@code EXPIRED:회원ID:0}</li>
	 *   <li>현재·대체 토큰: 직전 = 지금까지의 현재·대체 토큰, 현재 = 새 토큰, 대체 삭제 →
	 *       {@code ROTATED:회원ID:남은 TTL(ms)}. 다른 탭이 같은 순간 대체 토큰으로 재발급해도 유예 시간 안이면 받아 준다.</li>
	 *   <li>유예 시간 안의 직전 토큰: 대체 목록에 새 토큰 추가(최근 N개). 현재 토큰도 그대로 둬, 어느 응답이 브라우저에
	 *       남든 쓸 수 있다 → {@code GRACE:회원ID:남은 TTL(ms)}</li>
	 *   <li>유예 시간이 지난 직전 토큰: 세션 삭제 → {@code REUSED:회원ID:0}</li>
	 * </ul>
	 *
	 * <p>남은 TTL은 세션 TTL과 최대 수명까지 남은 시간 중 짧은 쪽이다.
	 */
	private static final RedisScript<String> ROTATE_SCRIPT = RedisScript.of(NOW + CONTAINS + """
			local s = redis.call('HMGET', KEYS[1], 'member', 'current', 'alternates', 'previous', 'previousUntil',
			  'createdAt')
			local member = s[1]
			if not member then
			  return false
			end
			local presented = ARGV[1]
			local isActive = presented == s[2] or contains(s[3], presented)
			if not isActive and not contains(s[4], presented) then
			  redis.call('DEL', KEYS[1])
			  return 'REUSED:' .. member .. ':0'
			end
			local createdAt = tonumber(s[6])
			local remaining = createdAt and (createdAt + tonumber(ARGV[5]) - now) or 0
			if remaining <= 0 then
			  redis.call('DEL', KEYS[1])
			  return 'EXPIRED:' .. member .. ':0'
			end
			local ttl = math.min(tonumber(ARGV[4]), remaining)
			if isActive then
			  local previous = s[2]
			  if s[3] and s[3] ~= '' then
			    previous = previous .. ',' .. s[3]
			  end
			  redis.call('HSET', KEYS[1], 'current', ARGV[2], 'previous', previous,
			    'previousUntil', string.format('%.0f', now + tonumber(ARGV[3])))
			  redis.call('HDEL', KEYS[1], 'alternates')
			  redis.call('PEXPIRE', KEYS[1], string.format('%.0f', ttl))
			  return 'ROTATED:' .. member .. ':' .. string.format('%.0f', ttl)
			end
			local previousUntil = tonumber(s[5])
			if previousUntil and now <= previousUntil then
			  local list = {}
			  if s[3] then
			    for hash in string.gmatch(s[3], '[^,]+') do
			      table.insert(list, hash)
			    end
			  end
			  table.insert(list, ARGV[2])
			  while #list > tonumber(ARGV[6]) do
			    table.remove(list, 1)
			  end
			  redis.call('HSET', KEYS[1], 'alternates', table.concat(list, ','))
			  redis.call('PEXPIRE', KEYS[1], string.format('%.0f', ttl))
			  return 'GRACE:' .. member .. ':' .. string.format('%.0f', ttl)
			end
			redis.call('DEL', KEYS[1])
			return 'REUSED:' .. member .. ':0'
			""", String.class);

	/** ARGV: 보낸 토큰 해시. 현재·대체·직전 토큰 중 하나와 같으면 세션을 지우고 회원 ID를 돌려준다. */
	private static final RedisScript<String> REVOKE_SCRIPT = RedisScript.of(CONTAINS + """
			local s = redis.call('HMGET', KEYS[1], 'member', 'current', 'alternates', 'previous')
			if not s[1] then
			  return false
			end
			if ARGV[1] == s[2] or contains(s[3], ARGV[1]) or contains(s[4], ARGV[1]) then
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
	public Instant create(String sessionId, long memberId, String tokenHash, Duration ttl) {
		Long createdAt = this.redisTemplate.execute(CREATE_SCRIPT, List.of(key(sessionId)), Long.toString(memberId),
				tokenHash, Long.toString(ttl.toMillis()));
		return Instant.ofEpochMilli((createdAt != null) ? createdAt : 0L);
	}

	@Override
	public void track(long memberId, String sessionId, Instant lastUsedAt, Duration listTtl) {
		String listKey = memberKey(memberId);
		this.redisTemplate.opsForZSet().add(listKey, sessionId, lastUsedAt.toEpochMilli());
		this.redisTemplate.expire(listKey, listTtl);
	}

	@Override
	public List<String> enforceLimit(long memberId, int maxSessions) {
		String listKey = memberKey(memberId);
		Set<String> sessionIds = this.redisTemplate.opsForZSet().range(listKey, 0, -1);
		if (sessionIds == null) {
			return List.of();
		}
		// 오래 쓰지 않은 순으로 살아 있는 세션만 남기고, 만료·삭제된 세션은 목록에서 뺀다.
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
	public Ownership findOwner(String sessionId, String tokenHash) {
		String result = this.redisTemplate.execute(FIND_OWNER_SCRIPT, List.of(key(sessionId)), tokenHash);
		if (result == null) {
			return Ownership.NONE;
		}
		String[] parts = result.split(":");
		OwnershipStatus status = OWNED.equals(parts[0]) ? OwnershipStatus.OWNED : OwnershipStatus.REUSED;
		return new Ownership(status, Long.parseLong(parts[1]));
	}

	@Override
	public Rotation rotate(String sessionId, String presentedHash, String newHash, Duration reuseGrace, Duration ttl,
			Duration maxLifetime) {
		String result = this.redisTemplate.execute(ROTATE_SCRIPT, List.of(key(sessionId)), presentedHash, newHash,
				Long.toString(reuseGrace.toMillis()), Long.toString(ttl.toMillis()),
				Long.toString(maxLifetime.toMillis()), Integer.toString(MAX_ALTERNATES));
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
