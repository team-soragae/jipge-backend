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

/** 실행 토큰이 접수한 사용자에게만, 유효 기간 안에서만 통과하는지 검증한다. */
class RunTokenServiceTest {

	private static final Instant NOW = Instant.parse("2026-12-24T00:00:00Z");

	private static final Duration TURN_TTL = Duration.ofMinutes(10);

	private static final Duration RUN_TTL = Duration.ofHours(1);

	private final SessionSigningKey key = SessionSigningKey.generate();

	@Test
	void 접수한_사용자에게만_통과한다() {
		RunTokenService service = service(this.key, NOW, true);
		String token = service.issue("MEMBER", "1");

		assertThatCode(() -> service.requireValid("MEMBER", "1", token)).doesNotThrowAnyException();
		assertRejected(service, "MEMBER", "2", token);
		assertRejected(service, "GUEST", "1", token);
		assertRejected(service, "MEMBER", "1", null);
		assertRejected(service, "MEMBER", "1", "not-a-jwt");
	}

	@Test
	void 유효_기간이_지나면_거부한다() {
		String token = service(this.key, NOW, true).issue("MEMBER", "1");

		assertThatCode(() -> service(this.key, NOW.plus(RUN_TTL).minusSeconds(1), true).requireValid("MEMBER", "1",
				token))
			.doesNotThrowAnyException();
		assertRejected(service(this.key, NOW.plus(RUN_TTL).plusSeconds(1), true), "MEMBER", "1", token);
	}

	@Test
	void 다른_키로_서명한_토큰과_턴_토큰은_거부한다() {
		String forged = service(SessionSigningKey.generate(), NOW, true).issue("MEMBER", "1");
		String turnToken = new TurnTokenService(this.key, auth(), internalApi(true), Clock.fixed(NOW, ZoneOffset.UTC))
			.issue("MEMBER:1");

		assertRejected(service(this.key, NOW, true), "MEMBER", "1", forged);
		assertRejected(service(this.key, NOW, true), "MEMBER", "1", turnToken);
	}

	@Test
	void 검사를_끄면_토큰이_없어도_통과한다() {
		assertThatCode(() -> service(this.key, NOW, false).requireValid("MEMBER", "1", null))
			.doesNotThrowAnyException();
	}

	private static void assertRejected(RunTokenService service, String type, String id, @Nullable String token) {
		assertThatThrownBy(() -> service.requireValid(type, id, token)).isInstanceOf(BusinessException.class);
	}

	private static RunTokenService service(SessionSigningKey key, Instant now, boolean enforced) {
		return new RunTokenService(key, auth(), internalApi(enforced), Clock.fixed(now, ZoneOffset.UTC));
	}

	private static InternalApiProperties internalApi(boolean enforced) {
		return new InternalApiProperties(enforced, "a".repeat(32), "b".repeat(32), TURN_TTL, RUN_TTL);
	}

	private static AuthProperties auth() {
		return new AuthProperties(new AuthProperties.Jwt(null, true, "jipge-backend", "jipge", Duration.ofMinutes(30)),
				new AuthProperties.Refresh(Duration.ofDays(14), Duration.ofSeconds(30), Duration.ofDays(30), 5),
				new AuthProperties.Cookie(true));
	}

}
