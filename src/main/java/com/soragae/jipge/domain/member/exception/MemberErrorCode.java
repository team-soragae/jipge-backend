package com.soragae.jipge.domain.member.exception;

import org.springframework.http.HttpStatus;

import com.soragae.jipge.global.exception.ErrorCode;

/**
 * 회원 가입·동의, 주거 프로필, 사용량 제한의 오류 코드. 코드 이름, 상태, 문구는 API 명세서 "오류 코드"를 따른다.
 */
public enum MemberErrorCode implements ErrorCode {

	/** 만 14세 이상 확인에 동의하지 않았다. 가입을 취소하고 회원을 삭제한다(D-18). */
	UNDER_14(HttpStatus.FORBIDDEN, "만 14세 이상만 가입할 수 있어요."),

	/** 민감정보 동의 없이 소득·자산을 저장하려 했다(D-18). */
	SENSITIVE_CONSENT_REQUIRED(HttpStatus.FORBIDDEN, "동의해야 소득·자산 정보를 저장할 수 있어요."),

	/** 프로필을 조회한 뒤에 다른 요청이 먼저 저장했다. */
	PROFILE_VERSION_CONFLICT(HttpStatus.CONFLICT, "프로필이 방금 바뀌었어요. 다시 불러올게요."),

	/** 회원이 하루 질문 상한을 모두 썼다(NFR-036). */
	QUOTA_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "오늘 질문 가능 횟수를 모두 사용했어요. 내일 다시 이용해주세요."),

	/** 회원이 1분 질문 상한을 넘었다(외부 테스트 전용). [확인] 명세에 없는 코드와 문구다. */
	RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "질문을 너무 빠르게 보내고 있어요. 잠시 후 다시 시도해주세요.");

	private final HttpStatus status;

	private final String message;

	MemberErrorCode(HttpStatus status, String message) {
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

}
