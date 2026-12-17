package com.soragae.jipge.domain.auth.token;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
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
import org.springframework.security.oauth2.jwt.JwtTypeValidator;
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
 * 헤더:   { "alg": "RS256", "typ": "session+jwt", "kid": 공개키 지문 }
 * 클레임: { "iss", "aud", "sub": 회원 ID, "iat", "exp": 발급 + 30분, "jti": UUID, "sid": 기기 세션 ID,
 *          "role": USER|ADMIN, "status": PENDING|ACTIVE }
 * </pre>
 *
 * <p>FastAPI는 JWK Set({@code GET /internal/v1/jwks})으로 서명을 확인하고 같은 규칙({@code iss}, {@code aud},
 * {@code exp}, 기기 세션 존재 여부)으로 검증한다. 클레임 이름이나 값을 바꿀 때는 AI 담당과 함께 바꾼다.
 *
 * <p>{@code typ}은 세션 JWT 전용 값이다(RFC 8725 명시적 타입 지정). 같은 키로 서명하는 다른 토큰(턴·실행 토큰 등)은
 * 다른 {@code typ}을 써야 하며, 그래야 다른 용도의 토큰이 세션 JWT로 통과하지 않는다.
 *
 * <p>JWT는 서명만으로는 만료 전까지 유효하므로, 검증할 때마다 {@code sid}의 기기 세션이 남아 있는지 확인한다.
 * 로그아웃하거나 재사용이 감지되어 세션을 지우면 그 세션의 JWT는 즉시 거부된다.
 */
@Service
public class SessionTokenService {

	/** 권한 클레임 이름. */
	public static final String ROLE_CLAIM = "role";

	/** 가입 단계 클레임 이름. */
	public static final String STATUS_CLAIM = "status";

	/** 세션 JWT의 {@code typ} 헤더 값. FastAPI도 같은 값으로 검증한다. */
	public static final String TOKEN_TYPE = "session+jwt";

	/** 기기 세션 ID 클레임 이름. */
	public static final String SESSION_ID_CLAIM = "sid";

	private final SessionSigningKey signingKey;

	private final ActiveSessions activeSessions;

	private final Clock clock;

	private final String issuer;

	private final String audience;

	private final Duration sessionTtl;

	private final JwtEncoder encoder;

	private final JwtDecoder decoder;

	/** 만료를 검사하지 않는 디코더. 로그아웃할 때 만료된 세션 JWT의 {@code sid}를 읽는 데만 쓴다. */
	private final JwtDecoder expiryIgnoringDecoder;

	public SessionTokenService(SessionSigningKey signingKey, ActiveSessions activeSessions, AuthProperties properties,
			Clock clock) {
		this.signingKey = signingKey;
		this.activeSessions = activeSessions;
		this.clock = clock;
		this.issuer = properties.jwt().issuer();
		this.audience = properties.jwt().audience();
		this.sessionTtl = properties.jwt().sessionTtl();
		this.encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(signingKey.privateJwkSet()));
		this.decoder = createDecoder(signingKey, this.issuer, this.audience, clock, true);
		this.expiryIgnoringDecoder = createDecoder(signingKey, this.issuer, this.audience, clock, false);
	}

	private static JwtDecoder createDecoder(SessionSigningKey signingKey, String issuer, String audience, Clock clock,
			boolean checkExpiry) {
		NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(signingKey.publicKey())
			.signatureAlgorithm(SignatureAlgorithm.RS256)
			// Nimbus 기본 검사는 typ이 없거나 JWT일 때만 받으므로 끄고, 아래 JwtTypeValidator로 세션 JWT만 받는다.
			.validateType(false)
			.build();
		JwtTypeValidator typeValidator = new JwtTypeValidator(TOKEN_TYPE);
		typeValidator.setAllowEmpty(false);
		List<OAuth2TokenValidator<Jwt>> validators = new ArrayList<>();
		validators.add(typeValidator);
		if (checkExpiry) {
			// 같은 서버가 발급·검증하므로 시계 오차를 두지 않는다.
			JwtTimestampValidator timestampValidator = new JwtTimestampValidator(Duration.ZERO);
			timestampValidator.setClock(clock);
			validators.add(timestampValidator);
		}
		validators.add(new JwtIssuerValidator(issuer));
		validators.add(
				new JwtClaimValidator<List<String>>(JwtClaimNames.AUD, (aud) -> aud != null && aud.contains(audience)));
		decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(validators));
		return decoder;
	}

	/**
	 * 회원의 현재 권한과 가입 단계로 세션 JWT를 발급한다.
	 *
	 * @param sessionId 이 JWT가 속한 기기 세션 ID. 세션을 지우면 JWT도 거부된다.
	 */
	public SessionToken issue(long memberId, MemberRole role, MemberStatus status, String sessionId) {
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
			.claim(SESSION_ID_CLAIM, sessionId)
			.claim(ROLE_CLAIM, role.name())
			.claim(STATUS_CLAIM, status.name())
			.build();
		JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256)
			.type(TOKEN_TYPE)
			.keyId(this.signingKey.keyId())
			.build();
		Jwt jwt = this.encoder.encode(JwtEncoderParameters.from(header, claims));
		return new SessionToken(jwt.getTokenValue(), tokenId, issuedAt, expiresAt);
	}

	/**
	 * 세션 JWT를 검증한다. 서명, 만료, 발급자, 대상, 기기 세션 존재 여부를 모두 확인한다.
	 *
	 * @return 유효하면 토큰 내용, 아니면 빈 값. 실패 사유는 구분하지 않는다(클라이언트는 어느 경우든 재발급을 시도한다).
	 */
	public Optional<SessionClaims> verify(String token) {
		return decode(this.decoder, token).filter((claims) -> this.activeSessions.isActive(claims.sessionId()));
	}

	/**
	 * 서명·발급자·대상만 확인하고 기기 세션 ID를 꺼낸다. 만료와 세션 존재 여부는 보지 않는다.
	 *
	 * <p>로그아웃 전용이다. 세션 JWT가 만료되었어도 그 기기 세션은 지워야 하기 때문이다. 서명을 확인하므로 남의 세션을
	 * 지울 수는 없다.
	 */
	public Optional<String> readSessionId(String token) {
		return decode(this.expiryIgnoringDecoder, token).map(SessionClaims::sessionId);
	}

	/** 기기 세션 존재 여부를 제외한 검증을 하고 토큰 내용을 꺼낸다. */
	private static Optional<SessionClaims> decode(JwtDecoder decoder, String token) {
		Jwt jwt;
		try {
			jwt = decoder.decode(token);
		}
		catch (JwtException ex) {
			// 형식 오류, 서명 불일치, 만료, 발급자·대상 불일치는 모두 유효하지 않은 토큰으로 본다.
			return Optional.empty();
		}
		String subject = jwt.getSubject();
		String role = jwt.getClaimAsString(ROLE_CLAIM);
		String status = jwt.getClaimAsString(STATUS_CLAIM);
		String tokenId = jwt.getId();
		String sessionId = jwt.getClaimAsString(SESSION_ID_CLAIM);
		Instant expiresAt = jwt.getExpiresAt();
		if (subject == null || role == null || status == null || tokenId == null || sessionId == null
				|| expiresAt == null) {
			return Optional.empty();
		}
		try {
			return Optional.of(new SessionClaims(Long.parseLong(subject), MemberRole.valueOf(role),
					MemberStatus.valueOf(status), tokenId, sessionId, expiresAt));
		}
		catch (IllegalArgumentException ex) {
			// 숫자가 아닌 회원 ID, 알 수 없는 권한·상태 값
			return Optional.empty();
		}
	}

}
