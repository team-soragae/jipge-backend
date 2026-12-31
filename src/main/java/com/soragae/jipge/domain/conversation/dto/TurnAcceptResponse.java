package com.soragae.jipge.domain.conversation.dto;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.soragae.jipge.domain.conversation.entity.MessageRole;
import com.soragae.jipge.domain.conversation.entity.MessageStatus;
import com.soragae.jipge.domain.conversation.entity.UiComponentStatus;
import com.soragae.jipge.domain.member.dto.HousingProfileSnapshot;

import tools.jackson.databind.JsonNode;

/**
 * 턴 접수 응답. FastAPI는 이 값으로 추론하고 완료 보고로 새 대화 상태를 돌려준다(상태 설계서 7절).
 *
 * @param turnId 턴 ID({@code t_} + ULID)
 * @param userMessageId 저장한 사용자 메시지 ID
 * @param turnToken 이 턴의 완료·실패 보고 때 {@code X-Turn-Token} 헤더로 돌려받아 검사하는 턴 토큰
 * @param subject 요청한 사용자
 * @param profile 판정용 주거 프로필(소득·자산 원값 포함, 규칙 엔진 전용). 저장한 적이 없으면 {@code null}이다.
 * @param stateVersion 현재 조건 버전. 완료 보고의 {@code baseStateVersion}으로 돌려준다.
 * @param state 현재 대화 상태
 * @param recentMessages 최근 5턴의 메시지(오래된 순). 방금 접수한 입력은 들어 있지 않다.
 * @param replayed 같은 {@code clientMessageId}로 이미 접수한 턴인지. 새로 접수했으면 {@code false}다.
 */
public record TurnAcceptResponse(String turnId, String userMessageId, String turnToken, Subject subject,
		@Nullable HousingProfileSnapshot profile, int stateVersion, JsonNode state, List<RecentMessage> recentMessages,
		boolean replayed) {

	/**
	 * 요청한 사용자.
	 *
	 * <p>[확인] API 명세에 형식이 없어 정한 값이다. 비회원 ID가 문자열이므로 {@code id}는 회원도 문자열로 준다.
	 *
	 * @param type {@code MEMBER} 또는 {@code GUEST}
	 * @param id 회원 ID 또는 비회원 ID({@code g_} + ULID)
	 */
	public record Subject(String type, String id) {

		public static final String MEMBER = "MEMBER";

		public static final String GUEST = "GUEST";

		public static Subject member(long memberId) {
			return new Subject(MEMBER, Long.toString(memberId));
		}

		public static Subject guest(String guestId) {
			return new Subject(GUEST, guestId);
		}

	}

	/** 최근 메시지. 카드는 요약 필드만 담는다(상태 설계서 7절). */
	public record RecentMessage(MessageRole role, String content, MessageStatus status,
			List<RecentComponent> components) {

	}

	public record RecentComponent(String componentId, String type, UiComponentStatus status,
			@Nullable String resultId, String fallbackText) {

	}

}
