package com.soragae.jipge.domain.auth.token;

import java.time.Clock;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.soragae.jipge.domain.auth.internal.InternalApiProperties;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

/**
 * 실행 토큰을 발급하고 검사한다(API 명세 "Spring 내부 API"의 {@code runs/complete} 인증).
 *
 * <p>탭 실행·위험분석을 접수할 때 발급하고, FastAPI 작업자가 결과를 저장할 때 돌려받는다. 토큰에 접수한 사용자가 들어 있어
 * 다른 사용자의 결과로는 저장할 수 없다. 실행 도중 세션 JWT가 만료되어도 결과를 저장할 수 있다. FastAPI는 내용을 해석하지
 * 않고 그대로 돌려주면 된다.
 *
 * <p>{@code runs/complete} 요청에는 실행 ID가 없어 어느 실행의 토큰인지는 구분하지 않는다. 같은 사용자의 다른 실행에서
 * 받은 토큰도 유효 기간 안이면 통과한다.
 */
@Service
public class RunTokenService {

	/** 실행 토큰 헤더. */
	public static final String HEADER = "X-Run-Token";

	static final String TOKEN_TYPE = "run+jwt";

	private static final Logger log = LoggerFactory.getLogger(RunTokenService.class);

	private final ReportTokenSigner signer;

	private final boolean enforced;

	public RunTokenService(SessionSigningKey signingKey, AuthProperties authProperties,
			InternalApiProperties internalApiProperties, Clock clock) {
		this.signer = new ReportTokenSigner(signingKey, TOKEN_TYPE, authProperties.jwt().issuer(),
				internalApiProperties.runTokenTtl(), clock);
		this.enforced = internalApiProperties.enforced();
	}

	/**
	 * @param subjectType 접수한 사용자의 종류({@code MEMBER})
	 * @param subjectId 접수한 사용자의 ID
	 */
	public String issue(String subjectType, String subjectId) {
		return this.signer.issue(subject(subjectType, subjectId));
	}

	/**
	 * 이 사용자에게 발급한 토큰인지 확인한다. 내부 API 토큰 검사를 끈 환경(local)에서는 확인하지 않는다.
	 *
	 * @throws BusinessException {@link CommonErrorCode#FORBIDDEN_RESOURCE}: 토큰이 없거나, 만료·위조되었거나, 다른 사용자의 토큰
	 */
	public void requireValid(String subjectType, String subjectId, @Nullable String token) {
		if (this.enforced && (token == null || !this.signer.isValid(subject(subjectType, subjectId), token))) {
			log.warn("Run token rejected: headerPresent={}", token != null);
			throw new BusinessException(CommonErrorCode.FORBIDDEN_RESOURCE);
		}
	}

	private static String subject(String type, String id) {
		return type + ":" + id;
	}

}
