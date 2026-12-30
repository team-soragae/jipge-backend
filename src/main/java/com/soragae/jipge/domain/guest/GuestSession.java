package com.soragae.jipge.domain.guest;

import java.time.Instant;

/**
 * 유효한 비회원 세션.
 *
 * @param guestId 비회원 ID({@code g_} + ULID). 이 값을 아는 사람이 비회원 본인으로 처리되므로 로그에 남기지 않는다.
 * @param questionsUsed 이 세션에서 사용한 질문 수
 * @param expiresAt 세션과 대화가 지워지는 시각
 */
public record GuestSession(String guestId, int questionsUsed, Instant expiresAt) {

	@Override
	public String toString() {
		return "GuestSession[questionsUsed=" + this.questionsUsed + ", expiresAt=" + this.expiresAt + "]";
	}

}
