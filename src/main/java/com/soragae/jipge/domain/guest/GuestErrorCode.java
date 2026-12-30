package com.soragae.jipge.domain.guest;

import org.springframework.http.HttpStatus;

import com.soragae.jipge.global.exception.ErrorCode;

/**
 * 비회원의 오류 코드. 코드 이름, 상태, 문구는 API 명세서 "오류 코드"를 따른다.
 */
public enum GuestErrorCode implements ErrorCode {

	/** 비회원 세션이 끝났다(24시간). */
	GUEST_EXPIRED(HttpStatus.GONE, "대화 기간이 끝났어요. 새 대화를 시작해주세요."),

	/** 비회원이 세션 또는 IP의 질문 상한을 모두 썼다(NFR-008). 문구의 횟수는 설정값에 맞춰 {@link GuestQuota}가 채운다. */
	QUOTA_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "비회원은 질문을 10회까지 할 수 있어요. 로그인 후 계속 이용해주세요.");

	private final HttpStatus status;

	private final String message;

	GuestErrorCode(HttpStatus status, String message) {
		this.status = status;
		this.message = message;
	}

	@Override
	public HttpStatus status() {
		return this.status;
	}

	@Override
	public String code() {
		return name();
	}

	@Override
	public String message() {
		return this.message;
	}

	/** 같은 요청을 다시 보내도 결과가 같으므로 재시도 대상이 아니다. */
	@Override
	public boolean retryable() {
		return false;
	}

}
