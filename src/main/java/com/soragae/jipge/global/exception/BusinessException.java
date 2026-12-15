package com.soragae.jipge.global.exception;

import org.jspecify.annotations.Nullable;

/**
 * 서비스 로직에서 예상할 수 있는 오류를 알리는 예외. {@link GlobalExceptionHandler}가 공통 오류 응답으로 바꾼다.
 *
 * <pre>{@code
 * throw new BusinessException(CommonErrorCode.NOT_FOUND);
 * throw new BusinessException(CommonErrorCode.DOMAIN_ERROR, "이미 처리된 계약입니다.", Map.of("contract_id", id));
 * throw new BusinessException(CommonErrorCode.EXTERNAL_API_ERROR, cause); // 원인은 로그에만 남는다
 * }</pre>
 *
 * <p>{@code message}와 {@code detail}은 응답 본문으로 그대로 나가므로 토큰·개인정보·내부 구현 정보를 넣지 않는다.
 * 입력 형식 검증은 이 예외 대신 Bean Validation({@code @Valid})을 사용한다.
 */
public class BusinessException extends RuntimeException {

	private final ErrorCode errorCode;

	private final @Nullable Object detail;

	public BusinessException(ErrorCode errorCode) {
		this(errorCode, errorCode.message(), null, null);
	}

	public BusinessException(ErrorCode errorCode, String message) {
		this(errorCode, message, null, null);
	}

	/**
	 * @param detail 오류 응답의 {@code detail}에 들어갈 추가 정보. JSON으로 변환할 수 있어야 한다.
	 */
	public BusinessException(ErrorCode errorCode, String message, @Nullable Object detail) {
		this(errorCode, message, detail, null);
	}

	/**
	 * @param cause 원인 예외. 로그에만 남고 응답에는 포함되지 않는다.
	 */
	public BusinessException(ErrorCode errorCode, Throwable cause) {
		this(errorCode, errorCode.message(), null, cause);
	}

	private BusinessException(ErrorCode errorCode, String message, @Nullable Object detail, @Nullable Throwable cause) {
		super(message, cause);
		this.errorCode = errorCode;
		this.detail = detail;
	}

	public ErrorCode getErrorCode() {
		return errorCode;
	}

	public @Nullable Object getDetail() {
		return detail;
	}

}
