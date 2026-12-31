package com.soragae.jipge.domain.member.quota;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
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
 * {@value #KEY_PREFIX}{회원 ID}:{날짜} (문자열, 다음 자정에 만료) → 그날 사용한 질문 수
 * </pre>
 *
 * <p>초과 문구가 "내일 다시 이용해주세요"이므로 하루는 한국 시간 자정에 바뀐다. UTC로 나누면 한국 시간 오전 9시까지
 * 계속 막혀 문구와 맞지 않는다.
 */
@Service
public class MemberQuotaService {

	static final String KEY_PREFIX = "quota:member:";

	static final String MINUTE_KEY_PREFIX = "quota:member-minute:";

	private static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

	/**
	 * ARGV: 하루 상한, 만료 시각(epoch 초), 먼저 돌려줄 횟수. 상한에 이르렀으면 아무것도 바꾸지 않고 0, 세었으면 1을
	 * 돌려준다. 확인과 증가를 나누면 여러 대화에서 동시에 보낸 질문이 상한을 넘을 수 있어 한 번에 처리한다.
	 */
	private static final RedisScript<Long> CONSUME_SCRIPT = RedisScript.of("""
			local used = math.max(0, tonumber(redis.call('GET', KEYS[1]) or '0') - tonumber(ARGV[3]))
			if used >= tonumber(ARGV[1]) then
			  return 0
			end
			redis.call('SET', KEYS[1], used + 1, 'EXAT', ARGV[2])
			return 1
			""", Long.class);

	/** 1회 줄인다. 키가 없거나(이미 지난 날짜) 0이면 그대로 둔다. 만료 시각은 바뀌지 않는다. */
	private static final RedisScript<Long> REFUND_SCRIPT = RedisScript.of("""
			if tonumber(redis.call('GET', KEYS[1]) or '0') <= 0 then
			  return 0
			end
			redis.call('DECR', KEYS[1])
			return 1
			""", Long.class);

	/**
	 * ARGV: 1분 상한. 첫 질문부터 60초 동안 센다. 세었으면 0, 상한에 이르렀으면 다시 셀 때까지 남은 시간(ms)을 돌려준다.
	 */
	private static final RedisScript<Long> CONSUME_MINUTE_SCRIPT = RedisScript.of("""
			local used = tonumber(redis.call('GET', KEYS[1]) or '0')
			if used >= tonumber(ARGV[1]) then
			  return math.max(1, redis.call('PTTL', KEYS[1]))
			end
			if used == 0 then
			  redis.call('SET', KEYS[1], 1, 'EX', 60)
			else
			  redis.call('INCR', KEYS[1])
			end
			return 0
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
	 * 1분 동안의 질문 수를 세고 제한한다(외부 테스트 전용). 서버 부하를 막는 제한이라 답변에 실패해도 돌려주지 않는다.
	 *
	 * @throws BusinessException {@link MemberErrorCode#RATE_LIMITED}: 1분 상한을 모두 썼다. 다시 질문할 수 있을 때까지
	 *         남은 시간을 {@code Retry-After}로 알린다.
	 */
	public void consumeMinute(long memberId) {
		Long waitMillis = this.redisTemplate.execute(CONSUME_MINUTE_SCRIPT, List.of(MINUTE_KEY_PREFIX + memberId),
				Integer.toString(this.properties.memberPerMinute()));
		if (waitMillis != null && waitMillis > 0) {
			throw new BusinessException(MemberErrorCode.RATE_LIMITED, Duration.ofMillis(waitMillis));
		}
	}

	/**
	 * 접수한 질문을 1회로 센다. DB 트랜잭션과 함께 되돌아가지 않으므로 접수가 확실해진 뒤에 부른다.
	 *
	 * @param acceptedAt 접수 시각. 이 시각의 날짜로 센다.
	 * @param interrupted 이번 접수 때 중단 처리한 질문들의 접수 시각. 같은 날 접수한 것은 돌려준 뒤 센다. 돌려주기와
	 *        세기를 나누면 상한을 다 쓴 회원의 접수가 거부되면서 중단 처리도 취소되어 계속 막힌다.
	 * @throws BusinessException {@link MemberErrorCode#QUOTA_EXCEEDED}: 오늘 상한을 모두 썼다. 다음 자정까지 남은 시간을
	 *         {@code Retry-After}로 알린다.
	 */
	public void consume(long memberId, Instant acceptedAt, Collection<Instant> interrupted) {
		LocalDate today = dateOf(acceptedAt);
		long refunds = interrupted.stream().filter((instant) -> dateOf(instant).equals(today)).count();
		Instant midnight = today.plusDays(1).atStartOfDay(ZONE).toInstant();
		Long counted = this.redisTemplate.execute(CONSUME_SCRIPT, List.of(key(memberId, today)),
				Integer.toString(this.properties.memberDaily()), Long.toString(midnight.getEpochSecond()),
				Long.toString(refunds));
		if (counted == null || counted == 0) {
			throw new BusinessException(MemberErrorCode.QUOTA_EXCEEDED, Duration.between(acceptedAt, midnight));
		}
	}

	/**
	 * 답변에 실패한 질문의 1회를 돌려준다. 접수한 날의 횟수만 줄이므로, 자정이 지난 뒤에 실패해도 다음 날 횟수에는
	 * 영향이 없다. 같은 질문에 두 번 부르지 않는 것은 호출하는 쪽이 보장한다.
	 */
	public void refund(long memberId, Instant acceptedAt) {
		this.redisTemplate.execute(REFUND_SCRIPT, List.of(key(memberId, dateOf(acceptedAt))));
	}

	/** 오늘 사용한 질문 수. */
	public int usedToday(long memberId) {
		String used = this.redisTemplate.opsForValue()
			.get(key(memberId, dateOf(Instant.now(this.clock))));
		return (used == null) ? 0 : Integer.parseInt(used);
	}

	public int dailyLimit() {
		return this.properties.memberDaily();
	}

	private static LocalDate dateOf(Instant instant) {
		return LocalDate.ofInstant(instant, ZONE);
	}

	private static String key(long memberId, LocalDate date) {
		return KEY_PREFIX + memberId + ":" + date;
	}

}
