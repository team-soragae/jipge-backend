package com.soragae.jipge.global.response;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatusCode;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.soragae.jipge.global.exception.CommonErrorCode;
import com.soragae.jipge.global.exception.ErrorCode;

/**
 * 모든 오류 응답의 본문 형식.
 *
 * <pre>{@code
 * { "code": "VALIDATION_ERROR", "message": "요청 값이 올바르지 않습니다.",
 *   "detail": [{ "field": "name", "message": "공백일 수 없습니다" }], "request_id": "3f9a1c0e..." }
 * }</pre>
 *
 * <p>jipge-ai의 {@code ErrorResponse}와 필드 이름·의미가 같은 잠정안이다. 변경 시 AI 담당과 협의하고 jipge-docs의
 * 명세를 함께 수정한다. {@code detail}은 jipge-ai와 같이 값이 없어도 생략하지 않고 {@code null}로 보낸다.
 *
 * @param detail 추가 정보 (검증 실패 필드 목록 등). 민감정보를 넣지 않는다.
 * @param requestId JSON에서는 jipge-ai와 같이 snake_case({@code request_id})로 쓴다.
 */
public record ErrorResponse(
		String code,
		String message,
		@Nullable Object detail,
		@JsonProperty("request_id") String requestId) {

	public static ErrorResponse of(ErrorCode errorCode, String requestId) {
		return new ErrorResponse(errorCode.code(), errorCode.message(), null, requestId);
	}

	public static ErrorResponse of(ErrorCode errorCode, String message, @Nullable Object detail, String requestId) {
		return new ErrorResponse(errorCode.code(), message, detail, requestId);
	}

	/**
	 * HTTP 상태만 알 수 있는 오류(프레임워크·컨테이너가 만든 오류)의 응답을 만든다.
	 * 프레임워크 예외 메시지는 내부 구현을 드러낼 수 있어 쓰지 않고, 정해 둔 메시지만 사용한다.
	 */
	public static ErrorResponse fromStatus(HttpStatusCode status, String requestId) {
		return CommonErrorCode.fromStatus(status)
			.map(errorCode -> of(errorCode, requestId))
			.orElseGet(() -> new ErrorResponse(CommonErrorCode.HTTP_ERROR_CODE, CommonErrorCode.HTTP_ERROR_MESSAGE,
					null, requestId));
	}

	/**
	 * 검증 실패({@code VALIDATION_ERROR})의 {@code detail} 항목.
	 * 사용자가 입력한 값(rejected value)은 비밀번호·개인정보일 수 있어 넣지 않는다.
	 *
	 * @param field 실패한 필드나 파라미터 이름. 객체 전체에 대한 검증이 실패하면 {@code null}
	 */
	public record FieldErrorDetail(@Nullable String field, @Nullable String message) {
	}

}
