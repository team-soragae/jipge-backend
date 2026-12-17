package com.soragae.jipge.domain.auth.oauth2;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * {@link ReturnPaths}가 같은 사이트 안의 상대 경로만 허용하는지 검증한다. 허용하지 않는 값은 모두 메인 화면으로 바뀌어야
 * 다른 사이트로 보내는 공격(open redirect)에 쓰이지 않는다.
 */
class ReturnPathsTest {

	@ParameterizedTest
	@ValueSource(strings = { "/", "/chat", "/chat/c_01HZX?tab=result#card-1", "/지역/마포구" })
	void 같은_사이트의_상대_경로는_그대로_허용한다(String returnTo) {
		assertThat(ReturnPaths.sanitize(returnTo)).isEqualTo(returnTo);
	}

	@ParameterizedTest
	@NullAndEmptySource
	void 값이_없으면_메인_화면으로_보낸다(String returnTo) {
		assertThat(ReturnPaths.sanitize(returnTo)).isEqualTo(ReturnPaths.DEFAULT_PATH);
	}

	@ParameterizedTest
	@ValueSource(strings = { "https://evil.example/phishing", "//evil.example", "/\\evil.example", "/a\\b",
			"evil.example", "javascript:alert(1)", "/chat\r\nSet-Cookie: x=1", "/chat\t" })
	void 다른_사이트로_해석될_수_있는_값은_메인_화면으로_바꾼다(String returnTo) {
		assertThat(ReturnPaths.sanitize(returnTo)).isEqualTo(ReturnPaths.DEFAULT_PATH);
	}

	@ParameterizedTest
	@ValueSource(strings = { "/login", "/login?error=OAUTH_FAILED", "/LOGIN/", "/consent", "/consent?returnTo=%2F",
			"/consent/terms", "/consent#top" })
	void 로그인_흐름_화면은_되돌이_이동을_막기_위해_메인_화면으로_바꾼다(String returnTo) {
		assertThat(ReturnPaths.sanitize(returnTo)).isEqualTo(ReturnPaths.DEFAULT_PATH);
	}

	@ParameterizedTest
	@ValueSource(strings = { "/loginhelp", "/consents", "/chat?from=/login" })
	void 이름만_비슷한_경로는_허용한다(String returnTo) {
		assertThat(ReturnPaths.sanitize(returnTo)).isEqualTo(returnTo);
	}

	@Test
	void 돌아갈_경로를_쿼리로_붙인다() {
		assertThat(ReturnPaths.withReturnTo("/consent", "/chat/c_01?tab=2"))
			.isEqualTo("/consent?returnTo=%2Fchat%2Fc_01%3Ftab%3D2");
		assertThat(ReturnPaths.withReturnTo("/login?error=OAUTH_FAILED", "/chat"))
			.isEqualTo("/login?error=OAUTH_FAILED&returnTo=%2Fchat");
		assertThat(ReturnPaths.withReturnTo("/consent", ReturnPaths.DEFAULT_PATH)).isEqualTo("/consent");
	}

	@ParameterizedTest
	@ValueSource(ints = { ReturnPaths.MAX_LENGTH + 1 })
	void 너무_긴_경로는_메인_화면으로_바꾼다(int length) {
		String returnTo = "/" + "a".repeat(length - 1);

		assertThat(ReturnPaths.sanitize(returnTo)).isEqualTo(ReturnPaths.DEFAULT_PATH);
	}

}
