package com.soragae.jipge.domain.conversation.dto;

import java.time.Instant;
import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * 대화 목록 응답({@code GET /api/v1/conversations}).
 *
 * @param items 마지막 메시지가 최근인 순서의 대화
 * @param nextCursor 다음 쪽을 읽을 때 {@code cursor}로 보낼 값. 더 없으면 {@code null}이다.
 */
public record ConversationListResponse(List<Item> items, @Nullable String nextCursor) {

	/**
	 * @param id 대화 ID
	 * @param title 첫 질문으로 만든 제목. 아직 질문하지 않은 대화는 {@code null}이다.
	 * @param lastMessageAt 마지막 메시지 시각. 메시지가 없으면 대화를 만든 시각이다.
	 */
	public record Item(String id, @Nullable String title, Instant lastMessageAt) {

	}

}
