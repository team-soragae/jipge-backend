package com.soragae.jipge.domain.auth.web;

import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

import com.soragae.jipge.domain.auth.token.SessionClaims;
import com.soragae.jipge.domain.auth.token.SessionTokenService;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Controller 메서드의 {@link CurrentMember}·{@link CurrentUser} 파라미터를 쿠키로 채운다(API 명세 "회원 인증", "비회원").
 *
 * <ul>
 *   <li>세션 쿠키가 없으면 비회원이다. {@link CurrentUser} 파라미터는 비회원 쿠키로 {@link CurrentGuest}를 만들고, 그
 *       쿠키도 없거나 {@link CurrentMember} 파라미터면 401 {@code LOGIN_REQUIRED}로 응답한다.</li>
 *   <li>쿠키는 있는데 JWT가 만료되었거나, 서명이 맞지 않거나, 로그아웃한 세션이면 401 {@code SESSION_EXPIRED}로
 *       응답한다. 비회원으로 처리하지 않으며, 프론트엔드는 이 코드를 받으면 재발급을 시도한다.</li>
 * </ul>
 *
 * <p>인증을 필터가 아니라 파라미터에서 하는 이유는, 만료된 세션 쿠키가 재발급·로그아웃 요청에도 함께 실려 오기 때문이다.
 * 필터에서 일괄 거부하면 재발급을 할 수 없다. 관리자 API는 {@link CurrentMember#requireAdmin()}으로 막는다.
 *
 * <p>빈으로 등록하지 않고 {@link AuthWebConfig}가 만든다. {@code HandlerMethodArgumentResolver} 빈은 웹 계층 슬라이스
 * 테스트({@code @WebMvcTest})에도 포함되는데, 그 테스트에는 인증 빈이 없기 때문이다.
 */
public class CurrentMemberArgumentResolver implements HandlerMethodArgumentResolver {

	private final AuthCookies authCookies;

	private final SessionTokenService sessionTokenService;

	public CurrentMemberArgumentResolver(AuthCookies authCookies, SessionTokenService sessionTokenService) {
		this.authCookies = authCookies;
		this.sessionTokenService = sessionTokenService;
	}

	@Override
	public boolean supportsParameter(MethodParameter parameter) {
		return CurrentMember.class.equals(parameter.getParameterType())
				|| CurrentUser.class.equals(parameter.getParameterType());
	}

	@Override
	public CurrentUser resolveArgument(MethodParameter parameter, @Nullable ModelAndViewContainer mavContainer,
			NativeWebRequest webRequest, @Nullable WebDataBinderFactory binderFactory) {
		HttpServletRequest request = webRequest.getNativeRequest(HttpServletRequest.class);
		if (request == null) {
			throw new IllegalStateException("CurrentUser can only be resolved for servlet requests");
		}
		Optional<String> token = this.authCookies.readSession(request);
		if (token.isEmpty() && CurrentUser.class.equals(parameter.getParameterType())) {
			return this.authCookies.readGuest(request)
				.map(CurrentGuest::new)
				.orElseThrow(() -> new BusinessException(CommonErrorCode.LOGIN_REQUIRED));
		}
		SessionClaims claims = this.sessionTokenService
			.verify(token.orElseThrow(() -> new BusinessException(CommonErrorCode.LOGIN_REQUIRED)))
			.orElseThrow(() -> new BusinessException(CommonErrorCode.SESSION_EXPIRED));
		return new CurrentMember(claims.memberId(), claims.role(), claims.status(), claims.sessionId());
	}

}
