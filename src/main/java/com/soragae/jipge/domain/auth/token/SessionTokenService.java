package com.soragae.jipge.domain.auth.token;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;

import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.soragae.jipge.domain.member.entity.MemberRole;
import com.soragae.jipge.domain.member.entity.MemberStatus;

/**
 * 세션 JWT를 발급하고 검증한다(API 명세 "회원 인증", D-08).
 *
 * <pre>
 * 헤더:   { "alg": "RS256", "typ": "JWT", "kid": 공개키 지문 }
 * 클레임: { "iss", "aud", "sub": 회원 ID, "iat", "exp": 발급 + 30분, "jti": UUID, "role": USER|ADMIN, "status": PENDING|ACTIVE }
 * </pre>
 *
 * <p>FastAPI는 JWK Set({@code GET /internal/v1/jwks})으로 서명을 확인하고 같은 규칙({@code iss}, {@code aud},
 * {@code exp}, 차단 목록)으로 검증한다. 클레임 이름이나 값을 바꿀 때는 AI 담당과 함께 바꾼다.
 */
@Service
public class SessionTokenService {

	/** 권한 클레임 이름. */
	public static final String ROLE_CLAIM = "role";

	/** 가입 단계 클레임 이름. */
	public static final String STATUS_CLAIM = "status";

	private final SessionSigningKey signingKey;

	private final TokenBlocklist tokenBlocklist;

	private final Clock clock;

	private final String issuer;

	private final String audience;

	private final Duration sessionTtl;

	private final JwtEncoder encoder;

	private final JwtDecoder decoder;

	public SessionTokenService(SessionSigningKey signingKey, TokenBlocklist tokenBlocklist, AuthProperties properties,
			Clock clock) {
		this.signingKey = signingKey;
		this.tokenBlocklist = tokenBlocklist;
		this.clock = clock;
		this.issuer = properties.jwt().issuer();
		this.audience = properties.jwt().audience();
		this.sessionTtl = properties.jwt().sessionTtl();
		this.encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(signingKey.privateJwkSet()));
		this.decoder = createDecoder(signingKey, this.issuer, this.audience, clock);
	}

	private static JwtDecoder createDecoder(SessionSigningKey signingKey, String issuer, String audience, Clock clock) {
		NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(signingKey.publicKey())
			.signatureAlgorithm(SignatureAlgorithm.RS256)
			.build();
		// 같은 서버가 발급·검증하므로 시계 오차를 두지 않는다. 그래야 차단 목록의 보관 기간(남은 유효 시간)과 맞는다.
		JwtTimestampValidator timestampValidator = new JwtTimestampValidator(Duration.ZERO);
		timestampValidator.setClock(clock);
		decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(timestampValidator,
				new JwtIssuerValidator(issuer),
				new JwtClaimValidator<List<String>>(JwtClaimNames.AUD, (aud) -> aud != null && aud.contains(audience))));
		return decoder;
	}

	/** 회원의 현재 권한과 가입 단계로 세션 JWT를 발급한다. */
	public SessionToken issue(long memberId, MemberRole role, MemberStatus status) {
		Instant issuedAt = Instant.now(this.clock);
		Instant expiresAt = issuedAt.plus(this.sessionTtl);
		String tokenId = UUID.randomUUID().toString();
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.issuer(this.issuer)
			.audience(List.of(this.audience))
			.subject(Long.toString(memberId))
			.issuedAt(issuedAt)
			.expiresAt(expiresAt)
			.id(tokenId)
			.claim(ROLE_CLAIM, role.name())
			.claim(STATUS_CLAIM, status.name())
			.build();
		JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).type("JWT").keyId(this.signingKey.keyId()).build();
		Jwt jwt = this.encoder.encode(JwtEncoderParameters.from(header, claims));
		return new SessionToken(jwt.getTokenValue(), tokenId, issuedAt, expiresAt);
	}

	/**
	 * 세션 JWT를 검증한다. 서명, 만료, 발급자, 대상, 차단 목록을 모두 확인한다.
	 *
	 * @return 유효하면 토큰 내용, 아니면 빈 값. 실패 사유는 구분하지 않는다(클라이언트는 어느 경우든 재발급을 시도한다).
	 */
	public Optional<SessionClaims> verify(String token) {
		return decode(token).filter((claims) -> !this.tokenBlocklist.isBlocked(claims.tokenId()));
	}

	/** 차단 목록을 제외한 검증(서명, 만료, 발급자, 대상, 필수 클레임)을 하고 토큰 내용을 꺼낸다. */
	private Optional<SessionClaims> decode(String token) {
		Jwt jwt;
		try {
			jwt = this.decoder.decode(token);
		}
		catch (JwtException ex) {
			// 형식 오류, 서명 불일치, 만료, 발급자·대상 불일치는 모두 유효하지 않은 토큰으로 본다.
			return Optional.empty();
		}
		String subject = jwt.getSubject();
		String role = jwt.getClaimAsString(ROLE_CLAIM);
		String status = jwt.getClaimAsString(STATUS_CLAIM);
		String tokenId = jwt.getId();
		Instant expiresAt = jwt.getExpiresAt();
		if (subject == null || role == null || status == null || tokenId == null || expiresAt == null) {
			return Optional.empty();
		}
		try {
			return Optional.of(new SessionClaims(Long.parseLong(subject), MemberRole.valueOf(role),
					MemberStatus.valueOf(status), tokenId, expiresAt));
		}
		catch (IllegalArgumentException ex) {
			// 숫자가 아닌 회원 ID, 알 수 없는 권한·상태 값
			return Optional.empty();
		}
	}

	/** 토큰을 만료 시각까지 차단 목록에 올린다. */
	public void revoke(SessionClaims claims) {
		this.tokenBlocklist.block(claims.tokenId(), claims.expiresAt());
	}

}
