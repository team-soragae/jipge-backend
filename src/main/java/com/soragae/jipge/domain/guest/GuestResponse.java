package com.soragae.jipge.domain.guest;

import java.time.Instant;

/**
 * 비회원 세션 응답({@code POST·GET /api/v1/guest}).
 *
 * @param questionLimit 세션에서 할 수 있는 질문 수
 * @param questionsUsed 사용한 질문 수
 * @param expiresAt 세션이 끝나는 시각
 */
public record GuestResponse(int questionLimit, int questionsUsed, Instant expiresAt) {

}
