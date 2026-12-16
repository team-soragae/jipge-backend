package com.soragae.jipge.domain.auth.web;

import java.time.Duration;
import java.util.Map;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.soragae.jipge.domain.auth.token.SessionSigningKey;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 세션 JWT 서명 검증용 공개키(JWK Set)를 FastAPI에 제공한다(API 명세 Spring 내부 API, D-08).
 *
 * <p>공개키만 담으므로 노출되어도 토큰을 위조할 수 없다. 그래도 {@code /internal}은 Nginx가 외부에 열지 않는다. FastAPI는
 * 10분 동안 캐시하고, 처음 보는 {@code kid}를 받으면 다시 받아 온다.
 */
@Tag(name = "내부")
@RestController
public class JwksController {

	/** FastAPI의 캐시 시간(API 명세: 10분)과 맞춘다. */
	static final Duration CACHE_DURATION = Duration.ofMinutes(10);

	private final SessionSigningKey signingKey;

	public JwksController(SessionSigningKey signingKey) {
		this.signingKey = signingKey;
	}

	@Operation(summary = "세션 JWT 공개키", description = "RS256 서명 검증용 JWK Set. FastAPI 전용이다.")
	@GetMapping("/internal/v1/jwks")
	public ResponseEntity<Map<String, Object>> jwks() {
		return ResponseEntity.ok()
			.cacheControl(CacheControl.maxAge(CACHE_DURATION).cachePublic())
			.body(this.signingKey.publicJwkSetJson());
	}

}
