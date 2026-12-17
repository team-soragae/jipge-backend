package com.soragae.jipge.domain.auth.token;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jwt.SignedJWT;
import com.soragae.jipge.domain.member.entity.MemberRole;
import com.soragae.jipge.domain.member.entity.MemberStatus;

/**
 * {@link SessionTokenService}가 명세의 형식으로 세션 JWT를 발급하고, 위조·만료된 토큰과 세션이 지워진 토큰을 거부하는지 검증한다.
 */
class SessionTokenServiceTest {

	private static final Instant NOW = Instant.parse("2026-12-16T03:00:00Z");

	private static final SessionSigningKey KEY = SessionSigningKey.generate();

	private static final String SESSION_ID = "session-1";

	private final Set<String> activeSessions = new HashSet<>(Set.of(SESSION_ID));

	private final SessionTokenService service = service(KEY, "jipge-backend", "jipge", NOW);

	@Test
	void 회원_정보와_만료_시각을_담아_발급한다() throws Exception {
		// when
		SessionToken token = service.issue(7L, MemberRole.USER, MemberStatus.PENDING, SESSION_ID);

		// then
		SignedJWT jwt = SignedJWT.parse(token.value());
		assertThat(jwt.getHeader().getAlgorithm().getName()).isEqualTo("RS256");
		assertThat(jwt.getHeader().getKeyID()).isEqualTo(KEY.keyId());
		assertThat(jwt.getHeader().getType().getType()).isEqualTo("session+jwt");
		assertThat(jwt.getJWTClaimsSet().getSubject()).isEqualTo("7");
		assertThat(jwt.getJWTClaimsSet().getIssuer()).isEqualTo("jipge-backend");
		assertThat(jwt.getJWTClaimsSet().getAudience()).containsExactly("jipge");
		assertThat(jwt.getJWTClaimsSet().getStringClaim("role")).isEqualTo("USER");
		assertThat(jwt.getJWTClaimsSet().getStringClaim("status")).isEqualTo("PENDING");
		assertThat(jwt.getJWTClaimsSet().getJWTID()).isEqualTo(token.id());
		assertThat(jwt.getJWTClaimsSet().getStringClaim("sid")).isEqualTo(SESSION_ID);
		assertThat(token.expiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(30)));
	}

	@Test
	void 발급한_토큰을_검증하면_회원_정보를_돌려준다() {
		// given
		SessionToken token = service.issue(7L, MemberRole.ADMIN, MemberStatus.ACTIVE, SESSION_ID);

		// when
		SessionClaims claims = service.verify(token.value()).orElseThrow();

		// then
		assertThat(claims).isEqualTo(new SessionClaims(7L, MemberRole.ADMIN, MemberStatus.ACTIVE, token.id(),
				SESSION_ID, token.expiresAt()));
	}

	@Test
	void 만료된_토큰은_거부한다() {
		// given
		SessionToken token = service.issue(7L, MemberRole.USER, MemberStatus.ACTIVE, SESSION_ID);
		SessionTokenService later = service(KEY, "jipge-backend", "jipge", token.expiresAt().plusSeconds(1));

		// when, then
		assertThat(later.verify(token.value())).isEmpty();
	}

	@Test
	void 다른_키로_서명한_토큰은_거부한다() {
		// given
		SessionToken forged = service(SessionSigningKey.generate(), "jipge-backend", "jipge", NOW)
			.issue(7L, MemberRole.ADMIN, MemberStatus.ACTIVE, SESSION_ID);

		// when, then
		assertThat(service.verify(forged.value())).isEmpty();
	}

	@Test
	void 발급자나_대상이_다른_토큰은_거부한다() {
		// given
		SessionToken otherIssuer = service(KEY, "other", "jipge", NOW)
			.issue(7L, MemberRole.USER, MemberStatus.ACTIVE, SESSION_ID);
		SessionToken otherAudience = service(KEY, "jipge-backend", "other", NOW)
			.issue(7L, MemberRole.USER, MemberStatus.ACTIVE, SESSION_ID);

		// when, then
		assertThat(service.verify(otherIssuer.value())).isEmpty();
		assertThat(service.verify(otherAudience.value())).isEmpty();
	}

	@Test
	void 내용을_바꾼_토큰은_거부한다() {
		// given: 서명은 그대로 두고 권한만 ADMIN으로 바꾼다
		String[] parts = service.issue(7L, MemberRole.USER, MemberStatus.ACTIVE, SESSION_ID).value().split("\\.");
		String payload = new String(Base64.getUrlDecoder().decode(parts[1])).replace("\"USER\"", "\"ADMIN\"");
		String tampered = parts[0] + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes())
				+ "." + parts[2];

		// when, then
		assertThat(service.verify(tampered)).isEmpty();
		assertThat(service.verify("not-a-jwt")).isEmpty();
	}

	@Test
	void 같은_키로_서명했어도_세션_JWT_타입이_아니면_거부한다() {
		// given: 턴 토큰처럼 다른 용도의 토큰이 같은 키, 같은 클레임으로 서명되었다
		JwtClaimsSet claims = JwtClaimsSet.builder()
			.issuer("jipge-backend")
			.audience(List.of("jipge"))
			.subject("7")
			.issuedAt(NOW)
			.expiresAt(NOW.plusSeconds(600))
			.id("other-token")
			.claim("sid", SESSION_ID)
			.claim("role", "USER")
			.claim("status", "ACTIVE")
			.build();
		NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableJWKSet<>(KEY.privateJwkSet()));
		String plainJwt = encoder.encode(JwtEncoderParameters.from(
				JwsHeader.with(SignatureAlgorithm.RS256).type("JWT").keyId(KEY.keyId()).build(), claims))
			.getTokenValue();
		String turnToken = encoder.encode(JwtEncoderParameters.from(
				JwsHeader.with(SignatureAlgorithm.RS256).type("turn+jwt").keyId(KEY.keyId()).build(), claims))
			.getTokenValue();

		// when, then
		assertThat(service.verify(plainJwt)).isEmpty();
		assertThat(service.verify(turnToken)).isEmpty();
	}

	@Test
	void 기기_세션이_지워진_토큰은_거부한다() {
		// given
		SessionToken token = service.issue(7L, MemberRole.USER, MemberStatus.ACTIVE, SESSION_ID);

		// when: 로그아웃이나 재사용 감지로 기기 세션이 지워졌다
		activeSessions.remove(SESSION_ID);

		// then
		assertThat(service.verify(token.value())).isEmpty();
	}

	@Test
	void 만료된_토큰에서도_로그아웃용_세션_ID는_읽는다() {
		// given
		SessionToken token = service.issue(7L, MemberRole.USER, MemberStatus.ACTIVE, SESSION_ID);
		SessionTokenService later = service(KEY, "jipge-backend", "jipge", token.expiresAt().plusSeconds(1));
		SessionToken forged = service(SessionSigningKey.generate(), "jipge-backend", "jipge", NOW)
			.issue(7L, MemberRole.USER, MemberStatus.ACTIVE, "other-session");

		// when, then: 만료는 무시하지만 서명은 확인한다
		assertThat(later.readSessionId(token.value())).contains(SESSION_ID);
		assertThat(later.readSessionId(forged.value())).isEmpty();
	}

	private SessionTokenService service(SessionSigningKey key, String issuer, String audience, Instant now) {
		AuthProperties properties = new AuthProperties(
				new AuthProperties.Jwt(null, true, issuer, audience, Duration.ofMinutes(30)),
				new AuthProperties.Refresh(Duration.ofDays(14), Duration.ofSeconds(10), Duration.ofDays(30), 5),
				new AuthProperties.Cookie(true));
		return new SessionTokenService(key, activeSessions::contains, properties, Clock.fixed(now, ZoneOffset.UTC));
	}

}
