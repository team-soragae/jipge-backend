package com.soragae.jipge.domain.auth.oauth2;

import org.jspecify.annotations.Nullable;

/**
 * 로그인 후 돌아갈 화면 경로({@code returnTo})를 검증한다.
 *
 * <p>요청 파라미터로 받은 값을 그대로 리다이렉트에 쓰면 다른 사이트로 사용자를 보내는 공격(open redirect)에 쓰일 수
 * 있다. 그래서 같은 사이트 안의 상대 경로만 허용하고, 그 밖의 값은 메인 화면({@value #DEFAULT_PATH})으로 바꾼다.
 */
public final class ReturnPaths {

	/** 돌아갈 화면이 없거나 허용하지 않는 값일 때 이동할 메인 화면. */
	public static final String DEFAULT_PATH = "/";

	/** 브라우저 주소 길이 제한보다 충분히 작은 값으로, 비정상적으로 긴 값을 세션에 보관하지 않게 한다. */
	static final int MAX_LENGTH = 2048;

	private ReturnPaths() {
	}

	/**
	 * 허용하는 경로면 그대로, 아니면 {@value #DEFAULT_PATH}를 돌려준다.
	 *
	 * <p>허용 조건은 다음과 같다.
	 * <ul>
	 *   <li>{@code /}로 시작하는 상대 경로다. {@code https://...} 같은 절대 주소는 다른 사이트일 수 있다.</li>
	 *   <li>{@code //}로 시작하지 않는다. 브라우저는 이를 프로토콜만 생략한 다른 사이트 주소로 해석한다.</li>
	 *   <li>역슬래시가 없다. 브라우저가 {@code /\evil.example}을 {@code //evil.example}처럼 해석할 수 있다.</li>
	 *   <li>제어 문자가 없다. 줄바꿈이 섞이면 응답 헤더를 조작하는 데 쓰일 수 있다.</li>
	 * </ul>
	 *
	 * @param returnTo 요청으로 받은 경로. 없으면 {@code null}이다.
	 * @return 리다이렉트에 써도 되는 상대 경로
	 */
	public static String sanitize(@Nullable String returnTo) {
		if (returnTo == null || returnTo.isEmpty() || returnTo.length() > MAX_LENGTH) {
			return DEFAULT_PATH;
		}
		if (!returnTo.startsWith("/") || returnTo.startsWith("//")) {
			return DEFAULT_PATH;
		}
		for (int i = 0; i < returnTo.length(); i++) {
			char c = returnTo.charAt(i);
			if (c == '\\' || Character.isISOControl(c)) {
				return DEFAULT_PATH;
			}
		}
		return returnTo;
	}

}
