package com.soragae.jipge.domain.auth.service;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

import com.soragae.jipge.domain.auth.token.SessionClaims;
import com.soragae.jipge.domain.auth.token.SessionTokenService;
import com.soragae.jipge.domain.auth.web.CurrentMember;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

/**
 * FastAPI가 내부 API로 넘겨준 사용자 세션 JWT를 다시 검증한다.
 *
 * <p>브라우저는 FastAPI에 세션 쿠키를 보내고, FastAPI는 그 JWT를 {@code Authorization: Bearer} 헤더로 Spring에 넘긴다.
 * FastAPI가 이미 검증했더라도 Spring은 넘겨받은 회원 ID를 믿지 않고 JWT에서 직접 꺼낸다(NFR-003).
 *
 * <p>[확인] 사용자 JWT를 싣는 헤더는 M1 연결용으로 {@code Authorization: Bearer}를 쓴다. 서비스 토큰을 붙일 때(12/24
 * 배포 전) 두 토큰의 헤더를 소민과 다시 정하고 API 명세에 적는다.
 */
@Service
public class SessionAuthenticator {

	private static final String BEARER_PREFIX = "Bearer ";

	private final SessionTokenService sessionTokenService;

	public SessionAuthenticator(SessionTokenService sessionTokenService) {
		this.sessionTokenService = sessionTokenService;
	}

	/**
	 * {@code Authorization} 헤더의 세션 JWT로 회원을 확인한다.
	 *
	 * @throws BusinessException {@link CommonErrorCode#LOGIN_REQUIRED}: 헤더가 없거나 Bearer 형식이 아님.
	 *         {@link CommonErrorCode#SESSION_EXPIRED}: JWT가 만료·무효이거나 로그아웃한 세션.
	 */
	public CurrentMember authenticateBearer(@Nullable String authorization) {
		if (authorization == null
				|| !authorization.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
			throw new BusinessException(CommonErrorCode.LOGIN_REQUIRED);
		}
		String token = authorization.substring(BEARER_PREFIX.length()).strip();
		SessionClaims claims = this.sessionTokenService.verify(token)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.SESSION_EXPIRED));
		return new CurrentMember(claims.memberId(), claims.role(), claims.status(), claims.sessionId());
	}

}
