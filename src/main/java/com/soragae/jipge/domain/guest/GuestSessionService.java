package com.soragae.jipge.domain.guest;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import com.soragae.jipge.domain.conversation.support.Ulids;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

/**
 * 비회원 세션을 Valkey에 만들고 확인한다(REQ-016, D-16).
 *
 * <pre>
 * {@value #KEY_PREFIX}{비회원 ID} (해시, 만든 뒤 24시간)
 *   questions          이 세션에서 사용한 질문 수
 *   lastConversation   마지막으로 질문한 대화 ID. 로그인할 때 옮길 대화를 고르는 데 쓴다.
 *   ip:{턴 ID}         그 질문을 센 IP 카운터 키({@link GuestQuota})
 * </pre>
 *
 * <p>비회원의 대화와 결과도 {@value #KEY_PREFIX}{비회원 ID}로 시작하는 키에 두고, 이 세션과 같은 시각에 만료시킨다.
 */
@Service
public class GuestSessionService {

	/** 비회원 데이터의 키 접두어(테이블 정의서 "테이블로 만들지 않는 것"). */
	public static final String KEY_PREFIX = "guest:";

	private static final String ID_PREFIX = "g_";

	/** 쿠키 값을 Valkey 키에 넣기 전에 확인하는 형식. */
	private static final Pattern ID_FORMAT = Pattern.compile("g_[0-9A-HJKMNP-TV-Z]{26}");

	/** ARGV: 만료 시각(epoch ms). */
	private static final RedisScript<Long> CREATE_SCRIPT = RedisScript.of("""
			redis.call('HSET', KEYS[1], 'questions', 0)
			return redis.call('PEXPIREAT', KEYS[1], ARGV[1])
			""", Long.class);

	/** {@code 질문 수:만료 시각(epoch ms)}을 돌려준다. 세션이 없으면 nil이다. */
	private static final RedisScript<String> FIND_SCRIPT = RedisScript.of("""
			local questions = redis.call('HGET', KEYS[1], 'questions')
			if not questions then
			  return false
			end
			return questions .. ':' .. string.format('%.0f', redis.call('PEXPIRETIME', KEYS[1]))
			""", String.class);

	private final StringRedisTemplate redisTemplate;

	private final GuestProperties properties;

	private final Clock clock;

	public GuestSessionService(StringRedisTemplate redisTemplate, GuestProperties properties, Clock clock) {
		this.redisTemplate = redisTemplate;
		this.properties = properties;
		this.clock = clock;
	}

	/**
	 * 새 비회원 세션을 만든다.
	 *
	 * @throws BusinessException {@link CommonErrorCode#LOGIN_REQUIRED}: 비회원 이용을 받지 않음(외부 테스트)
	 */
	public GuestSession create() {
		requireEnabled();
		Instant now = Instant.now(this.clock);
		String guestId = Ulids.next(ID_PREFIX, now.toEpochMilli());
		Instant expiresAt = Instant.ofEpochMilli(now.plus(this.properties.sessionTtl()).toEpochMilli());
		this.redisTemplate.execute(CREATE_SCRIPT, List.of(key(guestId)), Long.toString(expiresAt.toEpochMilli()));
		return new GuestSession(guestId, 0, expiresAt);
	}

	/** 비회원 세션을 찾는다. 형식이 맞지 않거나 만료된 ID면 빈 값이다. */
	public Optional<GuestSession> find(@Nullable String guestId) {
		if (guestId == null || !ID_FORMAT.matcher(guestId).matches()) {
			return Optional.empty();
		}
		String found = this.redisTemplate.execute(FIND_SCRIPT, List.of(key(guestId)));
		if (found == null) {
			return Optional.empty();
		}
		String[] parts = found.split(":");
		return Optional.of(new GuestSession(guestId, Integer.parseInt(parts[0]),
				Instant.ofEpochMilli(Long.parseLong(parts[1]))));
	}

	/**
	 * 유효한 비회원 세션인지 확인한다.
	 *
	 * @throws BusinessException {@link GuestErrorCode#GUEST_EXPIRED}: 만료되었거나 서버가 만들지 않은 ID.
	 *         {@link CommonErrorCode#LOGIN_REQUIRED}: 비회원 이용을 받지 않음(외부 테스트)
	 */
	public GuestSession require(@Nullable String guestId) {
		requireEnabled();
		return find(guestId).orElseThrow(() -> new BusinessException(GuestErrorCode.GUEST_EXPIRED));
	}

	private void requireEnabled() {
		if (!this.properties.enabled()) {
			throw new BusinessException(CommonErrorCode.LOGIN_REQUIRED);
		}
	}

	public int questionLimit() {
		return this.properties.questionLimit();
	}

	/** 비회원 세션의 Valkey 키. */
	public static String key(String guestId) {
		return KEY_PREFIX + guestId;
	}

}
