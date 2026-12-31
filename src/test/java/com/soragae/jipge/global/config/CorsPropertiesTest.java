package com.soragae.jipge.global.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

/**
 * {@link CorsProperties}가 환경 변수 문자열을 올바르게 읽고, 잘못된 값이면 서버 시작 단계에서 실패하는지 검증한다.
 */
class CorsPropertiesTest {

	@Test
	void 쉼표로_구분한_문자열을_출처_목록으로_읽는다() {
		// when
		CorsProperties properties = bind("http://localhost:5173,https://jipge.example.com");

		// then
		assertThat(properties.allowedOrigins()).containsExactly("http://localhost:5173", "https://jipge.example.com");
	}

	@Test
	void 출처_목록은_만든_뒤에_바꿀_수_없다() {
		// given
		CorsProperties properties = new CorsProperties(new ArrayList<>(List.of("http://localhost:5173")));

		// when & then: 설정이 실행 중에 바뀌지 않도록 복사본을 불변 목록으로 보관한다
		assertThatThrownBy(() -> properties.allowedOrigins().add("http://evil.test"))
			.isInstanceOf(UnsupportedOperationException.class);
	}

	@Test
	void 출처가_비어_있으면_실패한다() {
		assertThatThrownBy(() -> new CorsProperties(List.of())).isInstanceOf(IllegalArgumentException.class)
			.hasMessageContaining("must not be empty");
	}

	@Test
	void 출처에_별표가_있으면_실패한다() {
		// when & then: 인증 정보를 허용하는 CORS에서는 모든 출처 허용이 금지된다
		assertThatThrownBy(() -> bind("*")).isInstanceOf(BindException.class)
			.rootCause()
			.hasMessageContaining("must not contain '*'");
	}

	@ParameterizedTest
	@ValueSource(strings = { "http://localhost:3000/", "https://jipge.example.com/app", "localhost:3000",
			"http://localhost:3000,https://jipge.example.com/" })
	void 출처가_아닌_주소가_있으면_실패한다(String allowedOrigins) {
		// when & then: 브라우저의 Origin과 일치하지 않아 요청이 모두 막히므로 시작할 때 알린다
		assertThatThrownBy(() -> bind(allowedOrigins)).isInstanceOf(BindException.class)
			.rootCause()
			.hasMessageContaining("without a path or trailing slash");
	}

	private CorsProperties bind(String allowedOrigins) {
		Binder binder = new Binder(new MapConfigurationPropertySource(Map.of("jipge.cors.allowed-origins", allowedOrigins)));
		return binder.bindOrCreate("jipge.cors", CorsProperties.class);
	}

}
