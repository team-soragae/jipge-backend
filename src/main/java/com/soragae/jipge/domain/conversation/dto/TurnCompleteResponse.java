package com.soragae.jipge.domain.conversation.dto;

/**
 * 턴 완료 보고 응답. FastAPI는 이 값을 SSE {@code done} 이벤트로 그대로 보낸다.
 *
 * @param assistantMessageId 저장한 AI 메시지 ID
 * @param stateVersion 저장 후 조건 버전. 조건이 바뀌지 않았으면 보고 전과 같다.
 */
public record TurnCompleteResponse(String assistantMessageId, int stateVersion) {

}
