package com.soragae.jipge.domain.conversation.exception;

import org.springframework.http.HttpStatus;

import com.soragae.jipge.global.exception.ErrorCode;

/**
 * 대화·턴의 오류 코드. 코드 이름, 상태, 문구는 API 명세서 "오류 코드"를 따른다.
 */
public enum ConversationErrorCode implements ErrorCode {

	/** 같은 대화에서 턴이 실행 중이다. */
	TURN_IN_PROGRESS(HttpStatus.CONFLICT, "이전 답변이 끝난 뒤 다시 보내주세요."),
	/** 조건이 동시에 바뀌었다({@code expectedStateVersion}·{@code baseStateVersion} 불일치). */
	STATE_VERSION_CONFLICT(HttpStatus.CONFLICT, "조건이 방금 바뀌었어요. 최신 조건으로 다시 보여드릴게요."),
	/**
	 * 이미 실패·중단 처리된 턴에 완료 보고가 늦게 도착했다. 결과를 저장하지 않는다(상태 설계서 8절).
	 *
	 * <p>[확인] API 명세에 없는 코드다. 내부 API에서만 쓰며 사용자에게 보이지 않는다. 명세에 추가할지 소민과 정한다.
	 */
	TURN_NOT_RUNNING(HttpStatus.CONFLICT, "이미 끝난 요청입니다.");

	private final HttpStatus status;

	private final String message;

	ConversationErrorCode(HttpStatus status, String message) {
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
