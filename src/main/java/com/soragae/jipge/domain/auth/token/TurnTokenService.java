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
 * 턴 토큰을 발급하고 검사한다(API 명세 "턴 접수"의 {@code turnToken}).
 *
 * <p>턴을 접수할 때 발급하고, FastAPI 작업자가 그 턴의 완료·실패를 보고할 때 돌려받는다. 토큰에 턴 ID가 들어 있어 다른
 * 턴에는 쓸 수 없다. FastAPI는 내용을 해석하지 않고 그대로 돌려주면 된다.
 */
@Service
public class TurnTokenService {

	/** 턴 토큰 헤더. */
	public static final String HEADER = "X-Turn-Token";

	static final String TOKEN_TYPE = "turn+jwt";

	private static final Logger log = LoggerFactory.getLogger(TurnTokenService.class);

	private final ReportTokenSigner signer;

	private final boolean enforced;

	public TurnTokenService(SessionSigningKey signingKey, AuthProperties authProperties,
			InternalApiProperties internalApiProperties, Clock clock) {
		this.signer = new ReportTokenSigner(signingKey, TOKEN_TYPE, authProperties.jwt().issuer(),
				internalApiProperties.turnTokenTtl(), clock);
		this.enforced = internalApiProperties.enforced();
	}

	public String issue(String turnId) {
		return this.signer.issue(turnId);
	}

	/**
	 * 이 턴에 발급한 토큰인지 확인한다. 내부 API 토큰 검사를 끈 환경(local)에서는 확인하지 않는다.
	 *
	 * @throws BusinessException {@link CommonErrorCode#FORBIDDEN_RESOURCE}: 토큰이 없거나, 만료·위조되었거나, 다른 턴의 토큰
	 */
	public void requireValid(String turnId, @Nullable String token) {
		if (this.enforced && (token == null || !this.signer.isValid(turnId, token))) {
			log.warn("Turn token rejected: turnId={}, headerPresent={}", turnId, token != null);
			throw new BusinessException(CommonErrorCode.FORBIDDEN_RESOURCE);
		}
	}

}
