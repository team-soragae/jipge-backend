package com.soragae.jipge.domain.member.quota;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;

import com.soragae.jipge.domain.member.exception.MemberErrorCode;
import com.soragae.jipge.global.exception.BusinessException;

/** 하루 질문 수를 세고 막는 규칙을 실제 Valkey로 검증한다(jipge-infra DB·Valkey 필요). */
@SpringBootTest
class MemberQuotaServiceTest {

	private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

	/** 만료 시각이 지난 키는 바로 지워지므로 실제 시각보다 뒤의 날짜를 쓴다. */
	private static final LocalDate DAY = LocalDate.now(SEOUL).plusDays(1);

	/** 실제 회원과 겹치지 않는 음수 ID. */
	private final long memberId = -ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);

	@Autowired
	private StringRedisTemplate redisTemplate;

	@AfterEach
	void cleanUp() {
		this.redisTemplate.delete(List.of(key(DAY), key(DAY.plusDays(1)), minuteKey()));
	}

	@Test
	void 외부_테스트의_기본_상한은_하루_30회_1분_10회이고_0_이하는_거부한다() throws IOException {
		StandardEnvironment environment = new StandardEnvironment();
		new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yaml"))
			.forEach(environment.getPropertySources()::addLast);

		assertThat(Binder.get(environment).bind("jipge.quota", QuotaProperties.class).get())
			.isEqualTo(new QuotaProperties(30, 10));
		assertThatThrownBy(() -> new QuotaProperties(0, 10)).hasMessageContaining("member-daily");
		assertThatThrownBy(() -> new QuotaProperties(30, 0)).hasMessageContaining("member-per-minute");
	}

	@Test
	void 상한까지_세고_그_뒤는_세지_않고_막는다() {
		MemberQuotaService quota = quotaAt(DAY, LocalTime.NOON, 2);
		assertThat(quota.usedToday(this.memberId)).isZero();

		quota.consume(this.memberId, at(DAY, LocalTime.NOON), List.of());
		quota.consume(this.memberId, at(DAY, LocalTime.NOON), List.of());

		BusinessException exceeded = exceeded(quota, at(DAY, LocalTime.NOON));
		assertThat(exceeded.getErrorCode()).isEqualTo(MemberErrorCode.QUOTA_EXCEEDED);
		assertThat(exceeded.getRetryAfter()).isEqualTo(Duration.ofHours(12));
		assertThat(quota.usedToday(this.memberId)).isEqualTo(2);
	}

	@Test
	void 한국_시간_자정에_새로_센다() {
		MemberQuotaService beforeMidnight = quotaAt(DAY, LocalTime.of(23, 59, 59), 1);
		beforeMidnight.consume(this.memberId, at(DAY, LocalTime.of(23, 59, 59)), List.of());
		assertThat(exceeded(beforeMidnight, at(DAY, LocalTime.of(23, 59, 59))).getRetryAfter()).isEqualTo(Duration.ofSeconds(1));

		MemberQuotaService midnight = quotaAt(DAY.plusDays(1), LocalTime.MIDNIGHT, 1);
		assertThat(midnight.usedToday(this.memberId)).isZero();
		midnight.consume(this.memberId, at(DAY.plusDays(1), LocalTime.MIDNIGHT), List.of());
		assertThat(midnight.usedToday(this.memberId)).isEqualTo(1);
	}

	@Test
	void UTC_날짜가_바뀌는_오전_9시에는_새로_세지_않는다() {
		MemberQuotaService quota = quotaAt(DAY, LocalTime.NOON, 1);
		quota.consume(this.memberId, at(DAY, LocalTime.of(8, 59)), List.of());

		assertThat(exceeded(quota, at(DAY, LocalTime.of(9, 1))).getErrorCode())
			.isEqualTo(MemberErrorCode.QUOTA_EXCEEDED);
	}

	@Test
	void 카운터는_다음_자정에_만료된다() {
		quotaAt(DAY, LocalTime.NOON, 5).consume(this.memberId, at(DAY, LocalTime.NOON), List.of());

		long untilMidnight = Duration
			.between(Instant.now(), DAY.plusDays(1).atStartOfDay(SEOUL).toInstant())
			.toSeconds();
		assertThat(this.redisTemplate.getExpire(key(DAY))).isBetween(untilMidnight - 5, untilMidnight + 5);
	}

	@Test
	void 동시에_요청해도_상한을_넘지_않는다() throws Exception {
		MemberQuotaService quota = quotaAt(DAY, LocalTime.NOON, 5);
		Callable<Boolean> request = () -> {
			try {
				quota.consume(this.memberId, at(DAY, LocalTime.NOON), List.of());
				return true;
			}
			catch (BusinessException ex) {
				return false;
			}
		};

		int accepted = 0;
		try (ExecutorService executor = Executors.newFixedThreadPool(10)) {
			for (Future<Boolean> result : executor.invokeAll(Stream.generate(() -> request).limit(30).toList())) {
				accepted += result.get() ? 1 : 0;
			}
		}

		assertThat(accepted).isEqualTo(5);
		assertThat(quota.usedToday(this.memberId)).isEqualTo(5);
	}

	@Test
	void 돌려주면_다시_쓸_수_있고_0_아래로는_내려가지_않는다() {
		MemberQuotaService quota = quotaAt(DAY, LocalTime.NOON, 1);
		Instant noon = at(DAY, LocalTime.NOON);
		quota.refund(this.memberId, noon);
		assertThat(this.redisTemplate.hasKey(key(DAY))).isFalse();

		quota.consume(this.memberId, noon, List.of());
		quota.refund(this.memberId, noon);
		quota.refund(this.memberId, noon);
		assertThat(quota.usedToday(this.memberId)).isZero();
		assertThat(this.redisTemplate.getExpire(key(DAY))).isPositive();

		quota.consume(this.memberId, noon, List.of());
		assertThat(exceeded(quota, noon).getErrorCode()).isEqualTo(MemberErrorCode.QUOTA_EXCEEDED);
	}

	@Test
	void 자정이_지나_실패해도_접수한_날의_횟수만_돌려준다() {
		Instant beforeMidnight = at(DAY, LocalTime.of(23, 59));
		MemberQuotaService nextDay = quotaAt(DAY.plusDays(1), LocalTime.of(0, 1), 5);
		nextDay.consume(this.memberId, beforeMidnight, List.of());
		nextDay.consume(this.memberId, at(DAY.plusDays(1), LocalTime.of(0, 1)), List.of());

		nextDay.refund(this.memberId, beforeMidnight);

		assertThat(nextDay.usedToday(this.memberId)).isEqualTo(1);
		assertThat(this.redisTemplate.opsForValue().get(key(DAY))).isEqualTo("0");
	}

	@Test
	void 중단된_질문은_같은_날_것만_돌려준_뒤_센다() {
		MemberQuotaService quota = quotaAt(DAY, LocalTime.NOON, 1);
		Instant noon = at(DAY, LocalTime.NOON);
		quota.consume(this.memberId, noon, List.of());

		assertThatThrownBy(() -> quota.consume(this.memberId, noon, List.of(at(DAY.minusDays(1), LocalTime.NOON))))
			.isInstanceOf(BusinessException.class);
		quota.consume(this.memberId, noon, List.of(at(DAY, LocalTime.of(11, 0))));

		assertThat(quota.usedToday(this.memberId)).isEqualTo(1);
	}

	@Test
	void 분당_상한을_넘으면_남은_시간을_알리고_시간이_지나면_다시_센다() {
		MemberQuotaService quota = quotaAt(DAY, LocalTime.NOON, 30);
		for (int i = 0; i < 3; i++) {
			quota.consumeMinute(this.memberId);
		}

		BusinessException limited = Objects.requireNonNull(
				catchThrowableOfType(BusinessException.class, () -> quota.consumeMinute(this.memberId)));
		assertThat(limited.getErrorCode()).isEqualTo(MemberErrorCode.RATE_LIMITED);
		assertThat(limited.getRetryAfter()).isBetween(Duration.ofSeconds(50), Duration.ofSeconds(60));
		assertThat(this.redisTemplate.opsForValue().get(minuteKey())).isEqualTo("3");
		assertThat(quota.usedToday(this.memberId)).isZero();

		// 60초가 지나 키가 만료된 상황
		this.redisTemplate.delete(minuteKey());
		quota.consumeMinute(this.memberId);
		assertThat(this.redisTemplate.opsForValue().get(minuteKey())).isEqualTo("1");
	}

	private String minuteKey() {
		return MemberQuotaService.MINUTE_KEY_PREFIX + this.memberId;
	}

	private BusinessException exceeded(MemberQuotaService quota, Instant acceptedAt) {
		return Objects
			.requireNonNull(catchThrowableOfType(BusinessException.class,
					() -> quota.consume(this.memberId, acceptedAt, List.of())));
	}

	private MemberQuotaService quotaAt(LocalDate date, LocalTime time, int limit) {
		return new MemberQuotaService(this.redisTemplate, new QuotaProperties(limit, 3),
				Clock.fixed(at(date, time), ZoneOffset.UTC));
	}

	private static Instant at(LocalDate date, LocalTime time) {
		return date.atTime(time).atZone(SEOUL).toInstant();
	}

	private String key(LocalDate date) {
		return MemberQuotaService.KEY_PREFIX + this.memberId + ":" + date;
	}

}
