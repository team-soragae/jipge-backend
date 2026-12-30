package com.soragae.jipge.domain.auth.internal;

/**
 * FastAPI가 브라우저 요청에서 옮겨 보내는 헤더. 서비스 토큰({@link ServiceTokenInterceptor})을 확인한 내부 API에서만 믿는다.
 *
 * <p>[확인] API 명세에 이름이 없어 정한 값이다. 이름이 바뀌면 이 상수만 바꾼다.
 */
public final class ForwardedUserHeaders {

	/** 비회원 쿠키({@code __Host-guest})의 값. 회원이면 보내지 않는다. */
	public static final String GUEST_ID = "X-Guest-Id";

	/**
	 * 사용자 IP. Nginx가 직접 넣는 {@code X-Real-IP} 값이다. {@code X-Forwarded-For}는 사용자가 앞부분을 꾸며 보낼 수 있어
	 * 쓰지 않는다.
	 */
	public static final String CLIENT_IP = "X-Client-IP";

	private ForwardedUserHeaders() {
	}

}
