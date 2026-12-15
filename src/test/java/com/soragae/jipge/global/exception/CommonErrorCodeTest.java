package com.soragae.jipge.global.exception;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatusCode;

/**
 * {@link CommonErrorCode}의 코드 목록과 HTTP 상태 대응 규칙을 검증한다.
 */
class CommonErrorCodeTest {

	@Test
	void 공통_오류_코드_목록은_jipge_ai와_같다() {
		// 목록이 바뀌면 이 테스트가 실패한다. jipge-ai와 협의하고 jipge-docs를 갱신한 뒤 함께 수정한다.
		assertThat(Arrays.stream(CommonErrorCode.values()).map(CommonErrorCode::code))
			.containsExactlyInAnyOrder("BAD_REQUEST", "UNAUTHORIZED", "FORBIDDEN", "NOT_FOUND", "METHOD_NOT_ALLOWED",
					"VALIDATION_ERROR", "DOMAIN_ERROR", "INTERNAL_ERROR", "EXTERNAL_API_ERROR");
	}

	@ParameterizedTest(name = "{0} → {1}")
	@CsvSource({
		"400, BAD_REQUEST",
		"401, UNAUTHORIZED",
		"403, FORBIDDEN",
		"404, NOT_FOUND",
		"405, METHOD_NOT_ALLOWED",
		"500, INTERNAL_ERROR",
		"502, EXTERNAL_API_ERROR"
	})
	void HTTP_상태에_대응하는_공통_오류_코드를_찾는다(int status, CommonErrorCode expected) {
		assertThat(CommonErrorCode.fromStatus(HttpStatusCode.valueOf(status))).contains(expected);
	}

	@ParameterizedTest(name = "{0}")
	@ValueSource(ints = { 406, 413, 415, 422, 503 })
	void 대응하는_코드가_없거나_하나로_정할_수_없는_상태는_빈_값을_반환한다(int status) {
		// 422는 VALIDATION_ERROR와 DOMAIN_ERROR가 함께 쓰므로 상태만으로 정하지 않는다
		assertThat(CommonErrorCode.fromStatus(HttpStatusCode.valueOf(status))).isEmpty();
	}

}
