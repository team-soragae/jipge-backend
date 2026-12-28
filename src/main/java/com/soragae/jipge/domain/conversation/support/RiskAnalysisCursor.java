package com.soragae.jipge.domain.conversation.support;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;

import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

/**
 * 위험분석 이력 목록의 다음 쪽 위치({@code GET /api/v1/me/risk-analyses?cursor=}). 마지막으로 받은 이력의 정렬 값이다.
 *
 * <p>목록은 분석 시각이 늦은 순이고, 시각이 같으면 ID가 큰 순이다. 클라이언트는 값을 해석하지 않고 그대로 돌려준다.
 *
 * @param createdAt 마지막으로 받은 이력의 분석 시각
 * @param id 마지막으로 받은 이력의 ID
 */
public record RiskAnalysisCursor(Instant createdAt, long id) {

	private static final String SEPARATOR = "|";

	/** 응답의 {@code nextCursor}로 줄 문자열을 만든다. */
	public String encode() {
		String raw = this.createdAt + SEPARATOR + this.id;
		return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
	}

	/**
	 * @throws BusinessException {@link CommonErrorCode#VALIDATION_FAILED}: 서버가 준 값이 아닐 때
	 */
	public static RiskAnalysisCursor decode(String cursor) {
		try {
			String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
			int separator = raw.indexOf(SEPARATOR);
			if (separator <= 0) {
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
			}
			return new RiskAnalysisCursor(Instant.parse(raw.substring(0, separator)),
					Long.parseLong(raw.substring(separator + 1)));
		}
		catch (IllegalArgumentException | DateTimeParseException ex) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
	}

}
