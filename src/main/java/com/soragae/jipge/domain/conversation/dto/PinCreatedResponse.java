package com.soragae.jipge.domain.conversation.dto;

/**
 * 카드 핀 응답({@code POST /api/v1/me/pins}).
 *
 * @param pinId 핀 ID. 핀을 해제할 때 쓴다.
 */
public record PinCreatedResponse(long pinId) {

}
