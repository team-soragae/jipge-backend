package com.soragae.jipge.global.response;

import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.soragae.jipge.global.exception.CommonErrorCode;
import com.soragae.jipge.global.exception.ErrorCode;

/**
 * 모든 오류 응답의 본문 형식. RFC 9457 Problem Details에 서비스 공통 필드를 더한 것이다.
 *
 * <pre>{@code
 * { "type": "about:blank", "title": "Unprocessable Content", "status": 422, "code": "VALIDATION_FAILED",
 *   "detail": "입력 값을 확인해주세요.", "retryable": false, "requestId": "3f9a1c0e...",
 *   "errors": [{ "field": "name", "message": "공백일 수 없습니다" }] }
 * }</pre>
 *
 * <p>형식은 jipge-docs API 명세서 v2.0 "공통 > 오류"를 따르며 jipge-ai도 같은 형식을 쓴다. 변경 시 AI 담당과 협의하고
 * 명세를 먼저 수정한다. 응답의 Content-Type은 {@link #MEDIA_TYPE}이다.
 *
 * @param type 오류 유형 URI. 오류별 문서 페이지가 없으므로 RFC 기본값 {@code about:blank}를 쓴다.
 * @param title HTTP 상태 문구. 사용자에게 보여 줄 문장은 {@code detail}이다.
 * @param detail 사용자에게 그대로 보여 줄 문장.
 * @param retryable 같은 요청을 다시 보내면 성공할 수 있는지.
 * @param errors 검증 실패한 필드 목록. 검증 실패가 아니면 응답에서 생략된다. (명세 확장 필드)
 */
public record ErrorResponse(
		String type,
		String title,
		int status,
		String code,
		String detail,
		boolean retryable,
		String requestId,
		@JsonInclude(JsonInclude.Include.NON_NULL) @Nullable List<FieldErrorDetail> errors) {

	public static final MediaType MEDIA_TYPE = MediaType.APPLICATION_PROBLEM_JSON;

	private static final String DEFAULT_TYPE = "about:blank";

	public static ErrorResponse of(ErrorCode errorCode, String requestId) {
		return of(errorCode, errorCode.message(), requestId);
	}

	public static ErrorResponse of(ErrorCode errorCode, String detail, String requestId) {
		return create(errorCode.status(), errorCode.code(), detail, errorCode.retryable(), requestId, null);
	}

	public static ErrorResponse validationFailed(List<FieldErrorDetail> errors, String requestId) {
		ErrorCode errorCode = CommonErrorCode.VALIDATION_FAILED;
		return create(errorCode.status(), errorCode.code(), errorCode.message(), errorCode.retryable(), requestId,
				List.copyOf(errors));
	}

	/**
	 * HTTP 상태만 알 수 있는 오류(프레임워크·컨테이너가 만든 오류)의 응답을 만든다.
	 * 프레임워크 예외 메시지는 내부 구현을 드러낼 수 있어 쓰지 않고, 정해 둔 문구만 사용한다.
	 */
	public static ErrorResponse fromStatus(HttpStatusCode status, String requestId) {
		return CommonErrorCode.fromStatus(status)
			.map(errorCode -> of(errorCode, requestId))
			.orElseGet(() -> create(status, CommonErrorCode.HTTP_ERROR_CODE, CommonErrorCode.HTTP_ERROR_MESSAGE,
					ErrorCode.isRetryable(status.value()), requestId, null));
	}

	private static ErrorResponse create(HttpStatusCode status, String code, String detail, boolean retryable,
			String requestId, @Nullable List<FieldErrorDetail> errors) {
		HttpStatus resolved = HttpStatus.resolve(status.value());
		String title = resolved != null ? resolved.getReasonPhrase() : "HTTP " + status.value();
		return new ErrorResponse(DEFAULT_TYPE, title, status.value(), code, detail, retryable, requestId, errors);
	}

	/**
	 * 검증 실패 항목. 사용자가 입력한 값(rejected value)은 비밀번호·개인정보일 수 있어 넣지 않는다.
	 *
	 * @param field 실패한 필드나 파라미터 이름. 객체 전체에 대한 검증이 실패하면 {@code null}
	 */
	public record FieldErrorDetail(@Nullable String field, @Nullable String message) {
	}

}
