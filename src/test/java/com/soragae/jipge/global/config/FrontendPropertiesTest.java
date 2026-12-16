package com.soragae.jipge.global.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * {@link FrontendProperties}가 리다이렉트 주소를 만들고, 잘못된 설정값을 서버 시작 시점에 거부하는지 검증한다.
 */
class FrontendPropertiesTest {

	@Test
	void 주소가_비어_있으면_상대_경로로_이동한다() {
		FrontendProperties properties = new FrontendProperties("");

		assertThat(properties.urlOf("/consent")).isEqualTo("/consent");
	}

	@Test
	void 설정하지_않으면_빈_값으로_본다() {
		FrontendProperties properties = new FrontendProperties(null);

		assertThat(properties.urlOf("/login?error=OAUTH_FAILED")).isEqualTo("/login?error=OAUTH_FAILED");
	}

	@Test
	void 주소가_있으면_경로_앞에_붙인다() {
		FrontendProperties properties = new FrontendProperties("http://localhost:5173");

		assertThat(properties.urlOf("/consent")).isEqualTo("http://localhost:5173/consent");
	}

	@ParameterizedTest
	@ValueSource(strings = { "http://localhost:5173/", "http://localhost:5173/app", "localhost:5173",
			"ftp://localhost", "https://jipge.example?x=1" })
	void 출처_형식이_아닌_주소는_거부한다(String baseUrl) {
		assertThatThrownBy(() -> new FrontendProperties(baseUrl)).isInstanceOf(IllegalArgumentException.class);
	}

}
