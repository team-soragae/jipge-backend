package com.soragae.jipge.global.exception;

import java.time.Duration;

import org.jspecify.annotations.Nullable;

/**
 * 서비스 로직에서 예상할 수 있는 오류를 알리는 예외. {@link GlobalExceptionHandler}가 공통 오류 응답으로 바꾼다.
 *
 * <pre>{@code
 * throw new BusinessException(CommonErrorCode.NOT_FOUND);
 * throw new BusinessException(GuestErrorCode.QUOTA_EXCEEDED, "비회원은 질문을 10회까지 할 수 있어요. ...", retryAfter);
 * throw new BusinessException(CommonErrorCode.UPSTREAM_UNAVAILABLE, cause); // 원인은 로그에만 남는다
 * }</pre>
 *
 * <p>{@code message}는 응답의 {@code detail}로 그대로 나가므로 토큰·개인정보·내부 구현 정보를 넣지 않는다.
 * 입력 형식 검증은 이 예외 대신 Bean Validation({@code @Valid})을 사용한다.
 */
public class BusinessException extends RuntimeException {

	private final ErrorCode errorCode;

	private final @Nullable Duration retryAfter;

	public BusinessException(ErrorCode errorCode) {
		this(errorCode, errorCode.message(), null, null);
	}

	/**
	 * @param message 오류 코드의 기본 문구 대신 보여 줄 문장. 같은 코드라도 상황별 문구가 다를 때 쓴다.
	 */
	public BusinessException(ErrorCode errorCode, String message) {
		this(errorCode, message, null, null);
	}

	/**
	 * @param cause 원인 예외. 로그에만 남고 응답에는 포함되지 않는다.
	 */
	public BusinessException(ErrorCode errorCode, Throwable cause) {
		this(errorCode, errorCode.message(), cause, null);
	}

	/**
	 * @param retryAfter 다시 요청할 수 있을 때까지 남은 시간. 응답의 {@code Retry-After} 헤더로 나간다.
	 */
	public BusinessException(ErrorCode errorCode, Duration retryAfter) {
		this(errorCode, errorCode.message(), null, retryAfter);
	}

	/** 상황별 문구와 다시 요청할 수 있을 때까지 남은 시간을 함께 알릴 때 쓴다. */
	public BusinessException(ErrorCode errorCode, String message, Duration retryAfter) {
		this(errorCode, message, null, retryAfter);
	}

	private BusinessException(ErrorCode errorCode, String message, @Nullable Throwable cause,
			@Nullable Duration retryAfter) {
		super(message, cause);
		this.errorCode = errorCode;
		this.retryAfter = retryAfter;
	}

	public ErrorCode getErrorCode() {
		return errorCode;
	}

	public @Nullable Duration getRetryAfter() {
		return retryAfter;
	}

}
