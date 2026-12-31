package com.soragae.jipge.domain.guest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import com.soragae.jipge.global.crypto.IpHasher;
import com.soragae.jipge.global.exception.BusinessException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 비회원 질문을 어느 날짜로 세고 언제 다시 물을 수 있다고 알리는지 검증한다. 실제 증감은 GuestTurnFlowTest가 다룬다. */
class GuestQuotaTest {

	private static final String IP = "203.0.113.77";

	/** 한국 시간 2027-01-01 23:59:30 */
	private static final Instant BEFORE_MIDNIGHT = Instant.parse("2027-01-01T14:59:30Z");

	private final JsonMapper jsonMapper = JsonMapper.builder().build();

	private final GuestQuota quota = new GuestQuota(new GuestProperties(true, Duration.ofHours(24), 7, 30),
			new IpHasher(new byte[32]), this.jsonMapper, Clock.fixed(BEFORE_MIDNIGHT, ZoneOffset.UTC));

	@Test
	void 기본값은_24시간_세션_10회_IP_하루_30회이고_0_이하는_거부한다() throws IOException {
		StandardEnvironment environment = new StandardEnvironment();
		new YamlPropertySourceLoader().load("application", new ClassPathResource("application.yaml"))
			.forEach(environment.getPropertySources()::addLast);

		assertThat(Binder.get(environment).bind("jipge.guest", GuestProperties.class).get())
			.isEqualTo(new GuestProperties(false, Duration.ofHours(24), 10, 30));
		assertThatThrownBy(() -> new GuestProperties(true, Duration.ZERO, 10, 30)).hasMessageContaining("session-ttl");
		assertThatThrownBy(() -> new GuestProperties(true, Duration.ofHours(24), 0, 30)).hasMessageContaining("question-limit");
		assertThatThrownBy(() -> new GuestProperties(true, Duration.ofHours(24), 10, 0)).hasMessageContaining("ip-daily-limit");
	}

	@Test
	void IP는_한국_시간_날짜로_세고_자정에_초기화하며_원문을_넘기지_않는다() {
		JsonNode before = change(BEFORE_MIDNIGHT);
		JsonNode after = change(BEFORE_MIDNIGHT.plusSeconds(30));

		assertThat(before.get("ipCounter").asString()).endsWith(":2027-01-01").doesNotContain(IP);
		assertThat(before.get("ipResetAt").asLong()).isEqualTo(Instant.parse("2027-01-01T15:00:00Z").toEpochMilli());
		assertThat(after.get("ipCounter").asString()).endsWith(":2027-01-02");
		assertThat(after.get("ipResetAt").asLong()).isEqualTo(Instant.parse("2027-01-02T15:00:00Z").toEpochMilli());
	}

	@Test
	void 초과_오류는_설정한_횟수와_다시_물을_수_있을_때까지_남은_시간을_알린다() {
		BusinessException exceeded = this.quota.none().exceeded(BEFORE_MIDNIGHT.plusSeconds(30).toEpochMilli());

		assertThat(exceeded.getErrorCode()).isEqualTo(GuestErrorCode.QUOTA_EXCEEDED);
		assertThat(exceeded).hasMessage("비회원은 질문을 7회까지 할 수 있어요. 로그인 후 계속 이용해주세요.");
		assertThat(exceeded.getRetryAfter()).isEqualTo(Duration.ofSeconds(30));
	}

	private JsonNode change(Instant acceptedAt) {
		return this.jsonMapper.readTree(this.quota.consume("t_1", IP, acceptedAt, List.of()).toJson());
	}

}
