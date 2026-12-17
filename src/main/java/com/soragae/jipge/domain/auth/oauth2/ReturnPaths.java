package com.soragae.jipge.domain.auth.oauth2;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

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

	/**
	 * 돌아갈 화면으로 허용하지 않는 로그인 흐름 화면(로그인 S06, 약관 동의 S04). 로그인을 마친 뒤 이 화면으로 돌아가면
	 * 다시 로그인·동의 화면으로 들어가 되돌이 이동이 생긴다.
	 */
	static final List<String> LOGIN_FLOW_PATHS = List.of("/login", "/consent");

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
	 *   <li>로그인 흐름 화면({@code /login}, {@code /consent})과 그 하위 경로가 아니다.</li>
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
		if (isLoginFlowPath(returnTo)) {
			return DEFAULT_PATH;
		}
		return returnTo;
	}

	/**
	 * 화면 경로 뒤에 돌아갈 경로를 {@code returnTo} 쿼리로 붙인다. 돌아갈 경로가 메인 화면이면 붙이지 않는다.
	 *
	 * @param path 쿼리가 없는 화면 경로이거나 이미 쿼리가 있는 경로
	 * @param returnTo {@link #sanitize}로 검증한 경로
	 */
	public static String withReturnTo(String path, String returnTo) {
		if (DEFAULT_PATH.equals(returnTo)) {
			return path;
		}
		return path + (path.contains("?") ? "&" : "?") + ReturnToAuthorizationRequestResolver.RETURN_TO_PARAMETER + "="
				+ URLEncoder.encode(returnTo, StandardCharsets.UTF_8);
	}

	/** 경로 부분(쿼리·조각 앞)이 로그인 흐름 화면이거나 그 하위 경로인지. 대소문자는 구분하지 않는다. */
	private static boolean isLoginFlowPath(String returnTo) {
		int end = returnTo.length();
		for (char delimiter : new char[] { '?', '#' }) {
			int index = returnTo.indexOf(delimiter);
			if (index >= 0 && index < end) {
				end = index;
			}
		}
		String path = returnTo.substring(0, end).toLowerCase(Locale.ROOT);
		while (path.length() > 1 && path.endsWith("/")) {
			path = path.substring(0, path.length() - 1);
		}
		for (String loginFlowPath : LOGIN_FLOW_PATHS) {
			if (path.equals(loginFlowPath) || path.startsWith(loginFlowPath + "/")) {
				return true;
			}
		}
		return false;
	}

}
