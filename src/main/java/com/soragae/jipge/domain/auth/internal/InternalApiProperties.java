package com.soragae.jipge.domain.auth.internal;

import java.time.Duration;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.Assert;
import org.springframework.util.StringUtils;

/**
 * FastAPI가 호출하는 내부 API({@code /internal/v1})의 토큰 설정. 값은 {@code jipge.internal-api.*}에 둔다.
 *
 * <p>검사를 켰는데 서비스 토큰이 없거나 짧거나 서로 같으면 서버가 시작되지 않는다. 검사가 빠진 채 운영되는 일을 막는다.
 *
 * @param enforced 서비스 토큰·턴 토큰·실행 토큰을 검사할지. 기본은 켜짐이며 local 프로필에서만 끌 수 있다.
 * @param aiApiToken FastAPI API 서버의 서비스 토큰
 * @param aiWorkerToken FastAPI 작업자의 서비스 토큰
 * @param turnTokenTtl 턴 토큰 유효 기간. 완료 보고 재시도와 outbox 재처리까지 끝날 만큼 길어야 한다.
 * @param runTokenTtl 실행 토큰 유효 기간. 탭 실행·위험분석이 끝나고 완료 보고를 재시도할 때까지 유효해야 한다.
 */
@ConfigurationProperties("jipge.internal-api")
public record InternalApiProperties(boolean enforced, @Nullable String aiApiToken, @Nullable String aiWorkerToken,
		Duration turnTokenTtl, Duration runTokenTtl) {

	/** 서비스 토큰의 최소 길이. 추측할 수 없는 임의 값을 쓰게 한다. */
	static final int MIN_TOKEN_LENGTH = 32;

	public InternalApiProperties {
		Assert.isTrue(turnTokenTtl != null && turnTokenTtl.isPositive(),
				"jipge.internal-api.turn-token-ttl must be positive");
		Assert.isTrue(runTokenTtl != null && runTokenTtl.isPositive(),
				"jipge.internal-api.run-token-ttl must be positive");
		if (enforced) {
			requireStrong(aiApiToken, "INTERNAL_AI_API_TOKEN");
			requireStrong(aiWorkerToken, "INTERNAL_AI_WORKER_TOKEN");
			Assert.isTrue(!aiApiToken.equals(aiWorkerToken),
					"INTERNAL_AI_API_TOKEN and INTERNAL_AI_WORKER_TOKEN must be different");
		}
	}

	private static void requireStrong(@Nullable String token, String name) {
		Assert.isTrue(StringUtils.hasText(token) && token.length() >= MIN_TOKEN_LENGTH,
				() -> name + " must be at least " + MIN_TOKEN_LENGTH + " characters (see .env.example)");
	}

	/** 토큰 값이 로그에 남지 않게 뺀다. */
	@Override
	public String toString() {
		return "InternalApiProperties[enforced=" + this.enforced + ", turnTokenTtl=" + this.turnTokenTtl
				+ ", runTokenTtl=" + this.runTokenTtl + "]";
	}

}
