package com.soragae.jipge.domain.auth.token;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.JwtTypeValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;

import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.soragae.jipge.domain.auth.internal.InternalApiProperties;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

/**
 * 턴 토큰을 발급하고 검사한다(API 명세 "턴 접수"의 {@code turnToken}).
 *
 * <p>턴을 접수할 때 발급하고, FastAPI 작업자가 그 턴의 완료·실패를 보고할 때 돌려받는다. 토큰에 턴 ID가 들어 있어 다른
 * 턴에는 쓸 수 없다. 서명으로 확인하므로 저장하지 않는다. FastAPI는 내용을 해석하지 않고 그대로 돌려주면 된다.
 *
 * <p>세션 JWT와 같은 키로 서명하지만 {@code typ}과 {@code aud}가 달라 서로 바꿔 쓸 수 없다.
 */
@Service
public class TurnTokenService {

	/** 턴 토큰 헤더. */
	public static final String HEADER = "X-Turn-Token";

	static final String TOKEN_TYPE = "turn+jwt";

	private static final Logger log = LoggerFactory.getLogger(TurnTokenService.class);

	private final SessionSigningKey signingKey;

	private final Clock clock;

	/** 발급자이자 유일한 수신자. Spring이 발급하고 Spring만 검사한다. */
	private final String issuer;

	private final Duration ttl;

	private final boolean enforced;

	private final JwtEncoder encoder;

	private final NimbusJwtDecoder decoder;

	public TurnTokenService(SessionSigningKey signingKey, AuthProperties authProperties,
			InternalApiProperties internalApiProperties, Clock clock) {
		this.signingKey = signingKey;
		this.clock = clock;
		this.issuer = authProperties.jwt().issuer();
		this.ttl = internalApiProperties.turnTokenTtl();
		this.enforced = internalApiProperties.enforced();
		this.encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(signingKey.privateJwkSet()));
		this.decoder = createDecoder(signingKey, this.issuer, clock);
	}

	private static NimbusJwtDecoder createDecoder(SessionSigningKey signingKey, String issuer, Clock clock) {
		NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(signingKey.publicKey())
			.signatureAlgorithm(SignatureAlgorithm.RS256)
			.validateType(false)
			.build();
		JwtTypeValidator typeValidator = new JwtTypeValidator(TOKEN_TYPE);
		typeValidator.setAllowEmpty(false);
		JwtTimestampValidator timestampValidator = new JwtTimestampValidator(Duration.ZERO);
		timestampValidator.setClock(clock);
		decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(List.of(typeValidator, timestampValidator,
				new JwtIssuerValidator(issuer), new JwtClaimValidator<List<String>>(JwtClaimNames.AUD,
						(aud) -> aud != null && aud.contains(issuer)))));
		return decoder;
	}

	public String issue(String turnId) {
		Instant issuedAt = Instant.now(this.clock);
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.issuer(this.issuer)
			.audience(List.of(this.issuer))
			.subject(turnId)
			.issuedAt(issuedAt)
			.expiresAt(issuedAt.plus(this.ttl))
			.build();
		JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256)
			.type(TOKEN_TYPE)
			.keyId(this.signingKey.keyId())
			.build();
		return this.encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
	}

	/**
	 * 이 턴에 발급한 토큰인지 확인한다. 내부 API 토큰 검사를 끈 환경(local)에서는 확인하지 않는다.
	 *
	 * @throws BusinessException {@link CommonErrorCode#FORBIDDEN_RESOURCE}: 토큰이 없거나, 만료·위조되었거나, 다른 턴의 토큰
	 */
	public void requireValid(String turnId, @Nullable String token) {
		if (this.enforced && !isValid(turnId, token)) {
			log.warn("Turn token rejected: turnId={}, headerPresent={}", turnId, token != null);
			throw new BusinessException(CommonErrorCode.FORBIDDEN_RESOURCE);
		}
	}

	private boolean isValid(String turnId, @Nullable String token) {
		if (token == null) {
			return false;
		}
		try {
			Jwt jwt = this.decoder.decode(token);
			return jwt.getExpiresAt() != null && turnId.equals(jwt.getSubject());
		}
		catch (JwtException ex) {
			return false;
		}
	}

}
