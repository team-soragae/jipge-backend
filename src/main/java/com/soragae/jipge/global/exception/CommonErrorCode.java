package com.soragae.jipge.global.exception;

import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

/**
 * 특정 도메인에 속하지 않는 공통 오류 코드.
 *
 * <p>코드 이름, 상태, 기본 메시지는 jipge-ai({@code app/core/exceptions.py})와 같다. 프론트엔드가 두 서버의 오류를
 * 같은 방식으로 처리하므로, 변경 시 AI 담당과 협의하고 jipge-docs의 명세를 함께 수정한다.
 */
public enum CommonErrorCode implements ErrorCode {

	/** 요청 형식 오류: 잘못된 JSON, 필수 파라미터 누락, 타입 불일치. */
	BAD_REQUEST(HttpStatus.BAD_REQUEST, "잘못된 요청입니다."),
	UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "인증이 필요합니다."),
	FORBIDDEN(HttpStatus.FORBIDDEN, "접근 권한이 없습니다."),
	NOT_FOUND(HttpStatus.NOT_FOUND, "요청한 리소스를 찾을 수 없습니다."),
	METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "지원하지 않는 HTTP 메서드입니다."),
	/** Bean Validation 실패. 실패한 필드는 {@code detail}에 담긴다. */
	VALIDATION_ERROR(HttpStatus.UNPROCESSABLE_CONTENT, "요청 값이 올바르지 않습니다."),
	/** 형식은 맞지만 비즈니스 규칙상 처리할 수 없음. */
	DOMAIN_ERROR(HttpStatus.UNPROCESSABLE_CONTENT, "요청을 처리할 수 없습니다."),
	INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버 내부 오류가 발생했습니다."),
	/** 외부 서비스(AI 서버, 소셜 로그인 제공자, 공공데이터 등) 호출 실패. */
	EXTERNAL_API_ERROR(HttpStatus.BAD_GATEWAY, "외부 서비스 호출에 실패했습니다.");

	/** 위 코드에 대응하지 않는 상태(415 등)로 응답할 때의 코드. (jipge-ai와 동일) */
	public static final String HTTP_ERROR_CODE = "HTTP_ERROR";

	public static final String HTTP_ERROR_MESSAGE = "요청을 처리할 수 없습니다.";

	private final HttpStatus status;

	private final String message;

	CommonErrorCode(HttpStatus status, String message) {
		this.status = status;
		this.message = message;
	}

	@Override
	public HttpStatus status() {
		return status;
	}

	@Override
	public String code() {
		return name();
	}

	@Override
	public String message() {
		return message;
	}

	/**
	 * 프레임워크가 정한 HTTP 상태에 대응하는 공통 오류 코드를 찾는다.
	 * 422는 {@link #VALIDATION_ERROR}와 {@link #DOMAIN_ERROR}가 함께 써서 상태만으로 정할 수 없으므로 제외한다.
	 *
	 * @return 대응하는 코드. 없으면 빈 값이며, 호출하는 쪽은 {@link #HTTP_ERROR_CODE}를 사용한다.
	 */
	public static Optional<CommonErrorCode> fromStatus(HttpStatusCode status) {
		return switch (status.value()) {
			case 400 -> Optional.of(BAD_REQUEST);
			case 401 -> Optional.of(UNAUTHORIZED);
			case 403 -> Optional.of(FORBIDDEN);
			case 404 -> Optional.of(NOT_FOUND);
			case 405 -> Optional.of(METHOD_NOT_ALLOWED);
			case 500 -> Optional.of(INTERNAL_ERROR);
			case 502 -> Optional.of(EXTERNAL_API_ERROR);
			default -> Optional.empty();
		};
	}

}
