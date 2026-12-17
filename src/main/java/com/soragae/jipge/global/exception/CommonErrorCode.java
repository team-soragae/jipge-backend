package com.soragae.jipge.global.exception;

import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

/**
 * 특정 도메인에 속하지 않는 공통 오류 코드.
 *
 * <p>코드 이름, 상태, 문구는 jipge-docs의 API 명세서 v2.0 "오류 코드"와 정책정의서 13절을 따른다. jipge-ai도 같은 코드를
 * 쓰므로, 변경 시 AI 담당과 협의하고 명세를 먼저 수정한다. 명세에 없는 코드({@link #BAD_REQUEST},
 * {@link #METHOD_NOT_ALLOWED}, {@link #INTERNAL_ERROR})는 프레임워크·컨테이너가 만든 오류에만 쓴다.
 */
public enum CommonErrorCode implements ErrorCode {

	/** 컨테이너가 거부한 요청(잘못된 URL, 너무 큰 헤더). 입력값 오류는 {@link #VALIDATION_FAILED}를 쓴다. */
	BAD_REQUEST(HttpStatus.BAD_REQUEST, "요청을 처리할 수 없습니다."),
	/** 비회원이 회원 기능(핀, 목록, 프로필, 위험분석)을 호출. */
	LOGIN_REQUIRED(HttpStatus.UNAUTHORIZED, "로그인 후 이용할 수 있습니다."),
	/** 세션 JWT와 리프레시 토큰이 모두 만료. */
	SESSION_EXPIRED(HttpStatus.UNAUTHORIZED, "로그인 후 이용할 수 있습니다."),
	CSRF_INVALID(HttpStatus.FORBIDDEN, "요청을 처리할 수 없습니다. 새로고침 후 다시 시도해주세요."),
	/** 필수 동의 전(PENDING) 회원이 동의 외 기능을 호출. */
	TERMS_REQUIRED(HttpStatus.FORBIDDEN, "필수 항목에 동의해야 가입할 수 있어요."),
	/** 다른 사람의 리소스에 접근. */
	FORBIDDEN_RESOURCE(HttpStatus.FORBIDDEN, "접근 권한이 없습니다."),
	NOT_FOUND(HttpStatus.NOT_FOUND, "요청한 정보를 찾을 수 없습니다."),
	METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "지원하지 않는 요청입니다."),
	/** 입력 형식 오류(잘못된 JSON, 필수 값 누락, 타입 불일치)와 Bean Validation 실패. 실패한 필드는 {@code errors}에 담긴다. */
	VALIDATION_FAILED(HttpStatus.UNPROCESSABLE_CONTENT, "입력 값을 확인해주세요."),
	INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "일시적인 오류가 발생했습니다. 잠시 후 다시 시도해주세요."),
	/** 외부 서비스(AI 서버, LLM, 공공데이터 등)나 저장소(DB, Valkey)가 응답하지 않고 대체할 저장 데이터도 없음. */
	UPSTREAM_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "지금은 이 정보를 가져올 수 없어요. 잠시 후 다시 시도해주세요.");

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
	 * 프레임워크·컨테이너가 정한 HTTP 상태에 대응하는 공통 오류 코드를 찾는다.
	 * 같은 상태를 여러 코드가 쓰면(401, 403) 가장 일반적인 코드를 고른다.
	 *
	 * @return 대응하는 코드. 없으면 빈 값이며, 호출하는 쪽은 {@link #HTTP_ERROR_CODE}를 사용한다.
	 */
	public static Optional<CommonErrorCode> fromStatus(HttpStatusCode status) {
		return switch (status.value()) {
			case 400 -> Optional.of(BAD_REQUEST);
			case 401 -> Optional.of(LOGIN_REQUIRED);
			case 403 -> Optional.of(FORBIDDEN_RESOURCE);
			case 404 -> Optional.of(NOT_FOUND);
			case 405 -> Optional.of(METHOD_NOT_ALLOWED);
			case 422 -> Optional.of(VALIDATION_FAILED);
			case 500 -> Optional.of(INTERNAL_ERROR);
			case 503 -> Optional.of(UPSTREAM_UNAVAILABLE);
			default -> Optional.empty();
		};
	}

}
