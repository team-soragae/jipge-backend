package com.soragae.jipge.domain.conversation.dto;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

import tools.jackson.databind.JsonNode;

/**
 * 대화 상세 응답({@code GET /api/v1/conversations/{id}}). 대화를 이어서 할 때 현재 조건과 조건 버전을 받는다.
 *
 * @param id 대화 ID
 * @param title 첫 질문으로 만든 제목. 아직 질문하지 않은 대화는 {@code null}이다.
 * @param state 현재 대화 상태. 소득·자산은 복호화한 값이다.
 * @param stateVersion 조건 버전. 카드 제출({@code action})의 {@code expectedStateVersion}으로 보낸다.
 * @param lastMessageAt 마지막 메시지 시각
 */
public record ConversationDetailResponse(String id, @Nullable String title, JsonNode state, int stateVersion,
		Instant lastMessageAt) {

}
