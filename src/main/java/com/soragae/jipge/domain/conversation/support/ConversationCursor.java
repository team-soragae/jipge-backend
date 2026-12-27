package com.soragae.jipge.domain.conversation.support;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;

import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

/**
 * 대화 목록의 다음 쪽 위치({@code GET /api/v1/conversations?cursor=}). 마지막으로 받은 대화의 정렬 값이다.
 *
 * <p>목록은 마지막 메시지 시각이 늦은 순이고, 시각이 같으면 ID가 큰 순이다. 쪽 번호가 아니라 정렬 값으로 이어 읽으므로
 * 읽는 사이에 대화가 추가·삭제되어도 항목이 겹치거나 빠지지 않는다. 클라이언트는 값을 해석하지 않고 그대로 돌려준다.
 *
 * @param lastMessageAt 마지막으로 받은 대화의 마지막 메시지 시각
 * @param id 마지막으로 받은 대화의 ID
 */
public record ConversationCursor(Instant lastMessageAt, String id) {

	private static final String SEPARATOR = "|";

	/** 응답의 {@code nextCursor}로 줄 문자열을 만든다. */
	public String encode() {
		String raw = this.lastMessageAt + SEPARATOR + this.id;
		return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
	}

	/**
	 * @throws BusinessException {@link CommonErrorCode#VALIDATION_FAILED}: 서버가 준 값이 아닐 때
	 */
	public static ConversationCursor decode(String cursor) {
		try {
			String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
			int separator = raw.indexOf(SEPARATOR);
			if (separator <= 0 || separator == raw.length() - 1) {
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
			}
			return new ConversationCursor(Instant.parse(raw.substring(0, separator)), raw.substring(separator + 1));
		}
		catch (IllegalArgumentException | DateTimeParseException ex) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
	}

}
