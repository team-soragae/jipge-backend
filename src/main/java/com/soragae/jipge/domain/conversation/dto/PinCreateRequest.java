package com.soragae.jipge.domain.conversation.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 카드 핀 요청({@code POST /api/v1/me/pins}).
 *
 * @param componentId 고정할 카드 ID
 */
public record PinCreateRequest(@NotBlank String componentId) {

}
