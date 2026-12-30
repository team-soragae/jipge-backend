package com.soragae.jipge.domain.member.quota;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import com.soragae.jipge.domain.member.exception.MemberErrorCode;
import com.soragae.jipge.global.exception.BusinessException;

/**
 * 회원의 하루 AI 질문 수를 세고 제한한다(NFR-036, D-39).
 *
 * <pre>
 * {@value #KEY_PREFIX}{회원 ID}:{날짜} (문자열, 다음 자정에 만료) → 그날 접수한 질문 수
 * </pre>
 *
 * <p>초과 문구가 "내일 다시 이용해주세요"이므로 하루는 한국 시간 자정에 바뀐다. UTC로 나누면 한국 시간 오전 9시까지
 * 계속 막혀 문구와 맞지 않는다.
 */
@Service
public class MemberQuotaService {

	static final String KEY_PREFIX = "quota:member:";

	private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

	/**
	 * ARGV: 하루 상한, 만료 시각(epoch 초). 상한에 이르렀으면 세지 않고 0, 세었으면 1을 돌려준다. 확인과 증가를 나누면
	 * 여러 대화에서 동시에 보낸 질문이 상한을 넘을 수 있어 한 번에 처리한다.
	 */
	private static final RedisScript<Long> CONSUME_SCRIPT = RedisScript.of("""
			local used = tonumber(redis.call('GET', KEYS[1]) or '0')
			if used >= tonumber(ARGV[1]) then
			  return 0
			end
			redis.call('INCR', KEYS[1])
			redis.call('EXPIREAT', KEYS[1], ARGV[2])
			return 1
			""", Long.class);

	private final StringRedisTemplate redisTemplate;

	private final QuotaProperties properties;

	private final Clock clock;

	public MemberQuotaService(StringRedisTemplate redisTemplate, QuotaProperties properties, Clock clock) {
		this.redisTemplate = redisTemplate;
		this.properties = properties;
		this.clock = clock;
	}

	/**
	 * 오늘 질문 수를 1 늘린다. 되돌리는 방법이 없으므로 접수가 확실해진 뒤에 부른다.
	 *
	 * @throws BusinessException {@link MemberErrorCode#QUOTA_EXCEEDED}: 오늘 상한을 모두 썼다. 다음 자정까지 남은 시간을
	 *         {@code Retry-After}로 알린다.
	 */
	public void consume(long memberId) {
		Instant now = Instant.now(this.clock);
		LocalDate today = LocalDate.ofInstant(now, ZONE);
		Instant midnight = today.plusDays(1).atStartOfDay(ZONE).toInstant();
		Long counted = this.redisTemplate.execute(CONSUME_SCRIPT, List.of(key(memberId, today)),
				Integer.toString(this.properties.memberDaily()), Long.toString(midnight.getEpochSecond()));
		if (counted == null || counted == 0) {
			throw new BusinessException(MemberErrorCode.QUOTA_EXCEEDED, Duration.between(now, midnight));
		}
	}

	/** 오늘 접수한 질문 수. */
	public int usedToday(long memberId) {
		String used = this.redisTemplate.opsForValue()
			.get(key(memberId, LocalDate.ofInstant(Instant.now(this.clock), ZONE)));
		return (used == null) ? 0 : Integer.parseInt(used);
	}

	public int dailyLimit() {
		return this.properties.memberDaily();
	}

	private static String key(long memberId, LocalDate date) {
		return KEY_PREFIX + memberId + ":" + date;
	}

}
