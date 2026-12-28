package com.soragae.jipge.domain.conversation.support;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

/** 위험분석 이력 목록 커서를 만들고 되읽는지 검증한다. */
class RiskAnalysisCursorTest {

	@Test
	void 만든_값을_되읽으면_같은_위치다() {
		RiskAnalysisCursor cursor = new RiskAnalysisCursor(Instant.parse("2026-12-27T04:05:06.123456Z"),
				42L);

		String encoded = cursor.encode();

		assertThat(encoded).matches("[A-Za-z0-9_-]+");
		assertThat(RiskAnalysisCursor.decode(encoded)).isEqualTo(cursor);
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "!!!", "abc", "2026-12-27T04:05:06Z", "|1", "2026-12-27T04:05:06Z|", "2026-12-27T04:05:06Z|c_1", "어제|1" })
	void 서버가_만들지_않은_값은_거부한다(String raw) {
		String forged = Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));

		for (String cursor : new String[] { raw, forged }) {
			assertThatThrownBy(() -> RiskAnalysisCursor.decode(cursor)).isInstanceOf(BusinessException.class)
				.extracting((ex) -> ((BusinessException) ex).getErrorCode())
				.isEqualTo(CommonErrorCode.VALIDATION_FAILED);
		}
	}

}
