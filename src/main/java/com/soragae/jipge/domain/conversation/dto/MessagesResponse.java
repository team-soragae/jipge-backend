package com.soragae.jipge.domain.conversation.dto;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.soragae.jipge.domain.conversation.entity.MessageRole;
import com.soragae.jipge.domain.conversation.entity.MessageStatus;
import com.soragae.jipge.domain.conversation.entity.UiComponentStatus;

import tools.jackson.databind.JsonNode;

/**
 * 대화 기록 응답({@code GET /api/v1/conversations/{id}/messages}).
 *
 * @param messages 메시지 목록. 한 번에 가져온 범위 안에서는 오래된 것부터 담는다.
 * @param hasMore 더 오래된 메시지가 남았는지. 남았으면 첫 메시지의 {@code seq}를 {@code before}로 보내 이어서 읽는다.
 */
public record MessagesResponse(List<MessageItem> messages, boolean hasMore) {

	/**
	 * @param seq 대화 안에서의 순서. 명세의 필드에 더해, 이전 기록을 이어서 읽을 때 {@code before}로 쓰도록 내려 준다.
	 */
	public record MessageItem(String id, int seq, MessageRole role, String content, MessageStatus status,
			List<ComponentItem> components) {

	}

	/**
	 * 저장된 카드. SSE {@code card} 이벤트의 필드에 카드 상태를 더한 형식이다.
	 *
	 * @param status {@code SUPERSEDED}면 화면에 "이전 조건 기준"으로 표시한다.
	 */
	public record ComponentItem(String componentId, String type, @Nullable String resultId, int schemaVersion,
			JsonNode props, String fallbackText, UiComponentStatus status) {

	}

}
