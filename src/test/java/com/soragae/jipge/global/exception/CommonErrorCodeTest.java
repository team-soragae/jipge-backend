package com.soragae.jipge.global.exception;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatusCode;

/**
 * {@link CommonErrorCode}의 코드 목록, HTTP 상태 대응, 재시도 가능 규칙을 검증한다.
 */
class CommonErrorCodeTest {

	@Test
	void 공통_오류_코드_목록은_API_명세와_같다() {
		// 목록이 바뀌면 이 테스트가 실패한다. jipge-docs 명세를 먼저 고치고 jipge-ai와 협의한 뒤 함께 수정한다.
		assertThat(Arrays.stream(CommonErrorCode.values()).map(CommonErrorCode::code)).containsExactlyInAnyOrder(
				"BAD_REQUEST", "LOGIN_REQUIRED", "SESSION_EXPIRED", "CSRF_INVALID", "TERMS_REQUIRED",
				"FORBIDDEN_RESOURCE", "NOT_FOUND", "METHOD_NOT_ALLOWED", "VALIDATION_FAILED", "INTERNAL_ERROR",
				"UPSTREAM_UNAVAILABLE");
	}

	@ParameterizedTest(name = "{0} → {1}")
	@CsvSource({
		"400, BAD_REQUEST",
		"401, LOGIN_REQUIRED",
		"403, FORBIDDEN_RESOURCE",
		"404, NOT_FOUND",
		"405, METHOD_NOT_ALLOWED",
		"422, VALIDATION_FAILED",
		"500, INTERNAL_ERROR",
		"503, UPSTREAM_UNAVAILABLE"
	})
	void HTTP_상태에_대응하는_공통_오류_코드를_찾는다(int status, CommonErrorCode expected) {
		assertThat(CommonErrorCode.fromStatus(HttpStatusCode.valueOf(status))).contains(expected);
	}

	@ParameterizedTest(name = "{0}")
	@ValueSource(ints = { 406, 413, 415, 429, 502 })
	void 대응하는_코드가_없는_상태는_빈_값을_반환한다(int status) {
		assertThat(CommonErrorCode.fromStatus(HttpStatusCode.valueOf(status))).isEmpty();
	}

	@ParameterizedTest(name = "{0} → {1}")
	@CsvSource({ "400, false", "404, false", "422, false", "429, true", "500, true", "503, true" })
	void 서버_일시_장애와_사용량_초과만_재시도할_수_있다(int status, boolean expected) {
		assertThat(ErrorCode.isRetryable(status)).isEqualTo(expected);
	}

}
