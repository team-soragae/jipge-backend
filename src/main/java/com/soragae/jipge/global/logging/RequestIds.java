package com.soragae.jipge.global.logging;

import java.util.UUID;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.slf4j.MDC;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 요청 추적 ID(X-Request-ID)의 상수와 조회 도구.
 *
 * <p>헤더 이름과 허용 형식은 jipge-ai({@code app/core/middleware.py})와 같아야 한다.
 * 한쪽만 바꾸면 서버 간 요청 추적이 끊긴다.
 */
public final class RequestIds {

	public static final String HEADER = "X-Request-ID";

	/** 로그 패턴 {@code %X{requestId}}가 참조하는 MDC 키. */
	public static final String MDC_KEY = "requestId";

	/** MDC가 비워진 뒤(ERROR dispatch 등)에도 요청 ID를 읽기 위한 요청 속성 이름. */
	public static final String ATTRIBUTE = RequestIds.class.getName() + ".REQUEST_ID";

	/** 로그 위조(줄바꿈·따옴표 삽입)를 막기 위해 이어받을 값의 문자와 길이를 제한한다. */
	public static final Pattern ALLOWED_PATTERN = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");

	/** 요청 ID를 찾을 수 없을 때의 값. jipge-ai의 기본값과 같다. */
	public static final String UNKNOWN = "-";

	private RequestIds() {
	}

	/** 새 요청 ID. jipge-ai와 같은 모양(하이픈 없는 UUID, 소문자 16진수 32자)이다. */
	public static String newId() {
		return UUID.randomUUID().toString().replace("-", "");
	}

	/**
	 * 현재 요청의 ID를 요청 속성 → MDC 순서로 찾는다.
	 * 오류 처리 위치에 따라 MDC가 이미 비워졌을 수 있어 요청 속성을 먼저 확인한다.
	 *
	 * @param request 현재 요청. 접근할 수 없으면 {@code null}
	 * @return 요청 ID. 찾을 수 없으면 {@link #UNKNOWN}
	 */
	public static String current(@Nullable HttpServletRequest request) {
		if (request != null && request.getAttribute(ATTRIBUTE) instanceof String requestId) {
			return requestId;
		}
		String requestId = MDC.get(MDC_KEY);
		return requestId != null ? requestId : UNKNOWN;
	}

}
