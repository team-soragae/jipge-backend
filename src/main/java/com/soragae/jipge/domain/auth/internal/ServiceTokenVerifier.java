package com.soragae.jipge.domain.auth.internal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import org.jspecify.annotations.Nullable;

/** 내부 API 요청의 서비스 토큰이 허용된 서비스의 값과 같은지 확인한다. */
public class ServiceTokenVerifier {

	private final InternalApiProperties properties;

	public ServiceTokenVerifier(InternalApiProperties properties) {
		this.properties = properties;
	}

	public boolean enforced() {
		return this.properties.enforced();
	}

	/** 걸린 시간으로 값을 추측할 수 없도록 일정한 시간에 비교한다. */
	public boolean matches(ServiceCaller caller, @Nullable String token) {
		String expected = switch (caller) {
			case AI_API -> this.properties.aiApiToken();
			case AI_WORKER -> this.properties.aiWorkerToken();
		};
		if (token == null || expected == null || expected.isBlank()) {
			return false;
		}
		return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
				token.getBytes(StandardCharsets.UTF_8));
	}

}
