package com.soragae.jipge.domain.auth.token;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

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

import com.nimbusds.jose.jwk.source.ImmutableJWKSet;

/**
 * FastAPI 작업자가 완료 보고 때 돌려주는 토큰(턴 토큰, 실행 토큰)을 서명하고 확인한다.
 *
 * <p>Spring이 발급하고 Spring만 검사하므로 발급자와 수신자가 같다. 서명으로 확인하므로 저장하지 않는다. 세션 JWT와 같은
 * 키로 서명하지만 {@code typ}과 {@code aud}가 달라 세션 JWT나 다른 종류의 토큰과 서로 바꿔 쓸 수 없다.
 */
class ReportTokenSigner {

	private final SessionSigningKey signingKey;

	private final String tokenType;

	private final String issuer;

	private final Duration ttl;

	private final Clock clock;

	private final JwtEncoder encoder;

	private final NimbusJwtDecoder decoder;

	ReportTokenSigner(SessionSigningKey signingKey, String tokenType, String issuer, Duration ttl, Clock clock) {
		this.signingKey = signingKey;
		this.tokenType = tokenType;
		this.issuer = issuer;
		this.ttl = ttl;
		this.clock = clock;
		this.encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(signingKey.privateJwkSet()));
		this.decoder = createDecoder(signingKey, tokenType, issuer, clock);
	}

	private static NimbusJwtDecoder createDecoder(SessionSigningKey signingKey, String tokenType, String issuer,
			Clock clock) {
		NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(signingKey.publicKey())
			.signatureAlgorithm(SignatureAlgorithm.RS256)
			.validateType(false)
			.build();
		JwtTypeValidator typeValidator = new JwtTypeValidator(tokenType);
		typeValidator.setAllowEmpty(false);
		JwtTimestampValidator timestampValidator = new JwtTimestampValidator(Duration.ZERO);
		timestampValidator.setClock(clock);
		decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(List.of(typeValidator, timestampValidator,
				new JwtIssuerValidator(issuer), new JwtClaimValidator<List<String>>(JwtClaimNames.AUD,
						(aud) -> aud != null && aud.contains(issuer)))));
		return decoder;
	}

	String issue(String subject) {
		Instant issuedAt = Instant.now(this.clock);
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.issuer(this.issuer)
			.audience(List.of(this.issuer))
			.subject(subject)
			.issuedAt(issuedAt)
			.expiresAt(issuedAt.plus(this.ttl))
			.build();
		JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256)
			.type(this.tokenType)
			.keyId(this.signingKey.keyId())
			.build();
		return this.encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
	}

	/** 이 대상에게 발급했고 아직 유효한 토큰인지 확인한다. */
	boolean isValid(String subject, String token) {
		try {
			Jwt jwt = this.decoder.decode(token);
			return jwt.getExpiresAt() != null && subject.equals(jwt.getSubject());
		}
		catch (JwtException ex) {
			return false;
		}
	}

}
