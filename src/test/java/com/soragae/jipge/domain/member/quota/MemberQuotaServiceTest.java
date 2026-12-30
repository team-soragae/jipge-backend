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
		this.redisTemplate.delete(List.of(key(DAY), key(DAY.plusDays(1))));
	}

	@Test
	void 기본_상한은_하루_50회이고_0_이하는_거부한다() throws IOException {
		StandardEnvironment environment = new StandardEnvironment();
		new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yaml"))
			.forEach(environment.getPropertySources()::addLast);

		assertThat(Binder.get(environment).bind("jipge.quota", QuotaProperties.class).get())
			.isEqualTo(new QuotaProperties(50));
		assertThatThrownBy(() -> new QuotaProperties(0)).hasMessageContaining("member-daily");
	}

	@Test
	void 상한까지_세고_그_뒤는_세지_않고_막는다() {
		MemberQuotaService quota = quotaAt(DAY, LocalTime.NOON, 2);
		assertThat(quota.usedToday(this.memberId)).isZero();

		quota.consume(this.memberId);
		quota.consume(this.memberId);

		BusinessException exceeded = exceeded(quota);
		assertThat(exceeded.getErrorCode()).isEqualTo(MemberErrorCode.QUOTA_EXCEEDED);
		assertThat(exceeded.getRetryAfter()).isEqualTo(Duration.ofHours(12));
		assertThat(quota.usedToday(this.memberId)).isEqualTo(2);
	}

	@Test
	void 한국_시간_자정에_새로_센다() {
		MemberQuotaService beforeMidnight = quotaAt(DAY, LocalTime.of(23, 59, 59), 1);
		beforeMidnight.consume(this.memberId);
		assertThat(exceeded(beforeMidnight).getRetryAfter()).isEqualTo(Duration.ofSeconds(1));

		MemberQuotaService midnight = quotaAt(DAY.plusDays(1), LocalTime.MIDNIGHT, 1);
		assertThat(midnight.usedToday(this.memberId)).isZero();
		midnight.consume(this.memberId);
		assertThat(midnight.usedToday(this.memberId)).isEqualTo(1);
	}

	@Test
	void UTC_날짜가_바뀌는_오전_9시에는_새로_세지_않는다() {
		quotaAt(DAY, LocalTime.of(8, 59), 1).consume(this.memberId);

		assertThat(exceeded(quotaAt(DAY, LocalTime.of(9, 1), 1)).getErrorCode())
			.isEqualTo(MemberErrorCode.QUOTA_EXCEEDED);
	}

	@Test
	void 카운터는_다음_자정에_만료된다() {
		quotaAt(DAY, LocalTime.NOON, 5).consume(this.memberId);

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
				quota.consume(this.memberId);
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

	private BusinessException exceeded(MemberQuotaService quota) {
		return Objects
			.requireNonNull(catchThrowableOfType(BusinessException.class, () -> quota.consume(this.memberId)));
	}

	private MemberQuotaService quotaAt(LocalDate date, LocalTime time, int limit) {
		return new MemberQuotaService(this.redisTemplate, new QuotaProperties(limit),
				Clock.fixed(date.atTime(time).atZone(SEOUL).toInstant(), ZoneOffset.UTC));
	}

	private String key(LocalDate date) {
		return MemberQuotaService.KEY_PREFIX + this.memberId + ":" + date;
	}

}
