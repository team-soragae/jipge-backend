package com.soragae.jipge.domain.auth.internal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 내부 API 요청의 {@value #HEADER} 헤더를 검사한다. JWK Set은 검사하지 않는다(API 명세 "Spring 내부 API").
 *
 * <p>실패하면 401이 아니라 403 {@code FORBIDDEN_RESOURCE}로 응답한다. FastAPI는 Spring의 오류 코드를 화면에 그대로
 * 넘기는데, 401이면 사용자의 로그인 문제가 아닌데도 프론트엔드가 세션 재발급을 시도하기 때문이다.
 */
public class ServiceTokenInterceptor implements HandlerInterceptor {

	/** 서비스 토큰 헤더. */
	public static final String HEADER = "X-Service-Token";

	private static final Logger log = LoggerFactory.getLogger(ServiceTokenInterceptor.class);

	private final ServiceTokenVerifier verifier;

	public ServiceTokenInterceptor(ServiceTokenVerifier verifier) {
		this.verifier = verifier;
	}

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
		if (!this.verifier.enforced() || !(handler instanceof HandlerMethod method)) {
			return true;
		}
		AllowedCaller allowed = method.getMethodAnnotation(AllowedCaller.class);
		if (allowed == null) {
			log.error("Internal API without @AllowedCaller is blocked: {}", method.getShortLogMessage());
			throw new BusinessException(CommonErrorCode.FORBIDDEN_RESOURCE);
		}
		if (!this.verifier.matches(allowed.value(), request.getHeader(HEADER))) {
			log.warn("Service token rejected: expectedCaller={}, headerPresent={}", allowed.value(),
					request.getHeader(HEADER) != null);
			throw new BusinessException(CommonErrorCode.FORBIDDEN_RESOURCE);
		}
		return true;
	}

}
