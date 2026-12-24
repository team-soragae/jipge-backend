package com.soragae.jipge.domain.auth.token;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import com.soragae.jipge.domain.auth.internal.InternalApiProperties;
import com.soragae.jipge.global.exception.BusinessException;

/** 턴 토큰이 발급한 턴에서만, 유효 기간 안에서만 통과하는지 검증한다. */
class TurnTokenServiceTest {

	private static final Instant NOW = Instant.parse("2026-12-23T00:00:00Z");

	private static final Duration TTL = Duration.ofHours(1);

	private final SessionSigningKey key = SessionSigningKey.generate();

	@Test
	void 발급한_턴에서만_통과한다() {
		TurnTokenService service = service(this.key, NOW, true);
		String token = service.issue("t_1");

		assertThatCode(() -> service.requireValid("t_1", token)).doesNotThrowAnyException();
		assertRejected(service, "t_2", token);
		assertRejected(service, "t_1", null);
		assertRejected(service, "t_1", "not-a-jwt");
	}

	@Test
	void 유효_기간이_지나면_거부한다() {
		String token = service(this.key, NOW, true).issue("t_1");

		assertThatCode(() -> service(this.key, NOW.plus(TTL).minusSeconds(1), true).requireValid("t_1", token))
			.doesNotThrowAnyException();
		assertRejected(service(this.key, NOW.plus(TTL).plusSeconds(1), true), "t_1", token);
	}

	@Test
	void 다른_키로_서명한_토큰은_거부한다() {
		String forged = service(SessionSigningKey.generate(), NOW, true).issue("t_1");

		assertRejected(service(this.key, NOW, true), "t_1", forged);
	}

	@Test
	void 검사를_끄면_토큰이_없어도_통과한다() {
		assertThatCode(() -> service(this.key, NOW, false).requireValid("t_1", null)).doesNotThrowAnyException();
	}

	private static void assertRejected(TurnTokenService service, String turnId, @Nullable String token) {
		assertThatThrownBy(() -> service.requireValid(turnId, token)).isInstanceOf(BusinessException.class);
	}

	private static TurnTokenService service(SessionSigningKey key, Instant now, boolean enforced) {
		AuthProperties auth = new AuthProperties(
				new AuthProperties.Jwt(null, true, "jipge-backend", "jipge", Duration.ofMinutes(30)),
				new AuthProperties.Refresh(Duration.ofDays(14), Duration.ofSeconds(30), Duration.ofDays(30), 5),
				new AuthProperties.Cookie(true));
		return new TurnTokenService(key, auth,
				new InternalApiProperties(enforced, "a".repeat(32), "b".repeat(32), TTL, TTL),
				Clock.fixed(now, ZoneOffset.UTC));
	}

}
