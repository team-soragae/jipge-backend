package com.soragae.jipge.domain.auth.token;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.nimbusds.jwt.SignedJWT;
import com.soragae.jipge.domain.member.entity.MemberRole;
import com.soragae.jipge.domain.member.entity.MemberStatus;

/**
 * {@link SessionTokenService}가 명세의 형식으로 세션 JWT를 발급하고, 위조·만료·차단된 토큰을 거부하는지 검증한다.
 */
class SessionTokenServiceTest {

	private static final Instant NOW = Instant.parse("2026-12-16T03:00:00Z");

	private static final SessionSigningKey KEY = SessionSigningKey.generate();

	private final InMemoryBlocklist blocklist = new InMemoryBlocklist();

	private final SessionTokenService service = service(KEY, "jipge-backend", "jipge", NOW);

	@Test
	void 회원_정보와_만료_시각을_담아_발급한다() throws Exception {
		// when
		SessionToken token = service.issue(7L, MemberRole.USER, MemberStatus.PENDING);

		// then
		SignedJWT jwt = SignedJWT.parse(token.value());
		assertThat(jwt.getHeader().getAlgorithm().getName()).isEqualTo("RS256");
		assertThat(jwt.getHeader().getKeyID()).isEqualTo(KEY.keyId());
		assertThat(jwt.getJWTClaimsSet().getSubject()).isEqualTo("7");
		assertThat(jwt.getJWTClaimsSet().getIssuer()).isEqualTo("jipge-backend");
		assertThat(jwt.getJWTClaimsSet().getAudience()).containsExactly("jipge");
		assertThat(jwt.getJWTClaimsSet().getStringClaim("role")).isEqualTo("USER");
		assertThat(jwt.getJWTClaimsSet().getStringClaim("status")).isEqualTo("PENDING");
		assertThat(jwt.getJWTClaimsSet().getJWTID()).isEqualTo(token.id());
		assertThat(token.expiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(30)));
	}

	@Test
	void 발급한_토큰을_검증하면_회원_정보를_돌려준다() {
		// given
		SessionToken token = service.issue(7L, MemberRole.ADMIN, MemberStatus.ACTIVE);

		// when
		SessionClaims claims = service.verify(token.value()).orElseThrow();

		// then
		assertThat(claims).isEqualTo(new SessionClaims(7L, MemberRole.ADMIN, MemberStatus.ACTIVE, token.id(),
				token.expiresAt()));
	}

	@Test
	void 만료된_토큰은_거부한다() {
		// given
		SessionToken token = service.issue(7L, MemberRole.USER, MemberStatus.ACTIVE);
		SessionTokenService later = service(KEY, "jipge-backend", "jipge", token.expiresAt().plusSeconds(1));

		// when, then
		assertThat(later.verify(token.value())).isEmpty();
	}

	@Test
	void 다른_키로_서명한_토큰은_거부한다() {
		// given
		SessionToken forged = service(SessionSigningKey.generate(), "jipge-backend", "jipge", NOW)
			.issue(7L, MemberRole.ADMIN, MemberStatus.ACTIVE);

		// when, then
		assertThat(service.verify(forged.value())).isEmpty();
	}

	@Test
	void 발급자나_대상이_다른_토큰은_거부한다() {
		// given
		SessionToken otherIssuer = service(KEY, "other", "jipge", NOW).issue(7L, MemberRole.USER, MemberStatus.ACTIVE);
		SessionToken otherAudience = service(KEY, "jipge-backend", "other", NOW)
			.issue(7L, MemberRole.USER, MemberStatus.ACTIVE);

		// when, then
		assertThat(service.verify(otherIssuer.value())).isEmpty();
		assertThat(service.verify(otherAudience.value())).isEmpty();
	}

	@Test
	void 내용을_바꾼_토큰은_거부한다() {
		// given: 서명은 그대로 두고 권한만 ADMIN으로 바꾼다
		String[] parts = service.issue(7L, MemberRole.USER, MemberStatus.ACTIVE).value().split("\\.");
		String payload = new String(Base64.getUrlDecoder().decode(parts[1])).replace("\"USER\"", "\"ADMIN\"");
		String tampered = parts[0] + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes())
				+ "." + parts[2];

		// when, then
		assertThat(service.verify(tampered)).isEmpty();
		assertThat(service.verify("not-a-jwt")).isEmpty();
	}

	@Test
	void 차단한_토큰은_거부한다() {
		// given
		SessionToken token = service.issue(7L, MemberRole.USER, MemberStatus.ACTIVE);
		SessionClaims claims = service.verify(token.value()).orElseThrow();

		// when
		service.revoke(claims);

		// then
		assertThat(blocklist.entries).containsEntry(token.id(), token.expiresAt());
		assertThat(service.verify(token.value())).isEmpty();
	}

	private SessionTokenService service(SessionSigningKey key, String issuer, String audience, Instant now) {
		AuthProperties properties = new AuthProperties(
				new AuthProperties.Jwt(null, true, issuer, audience, Duration.ofMinutes(30)),
				new AuthProperties.Refresh(Duration.ofDays(14), Duration.ofSeconds(10)),
				new AuthProperties.Cookie(true));
		return new SessionTokenService(key, blocklist, properties, Clock.fixed(now, ZoneOffset.UTC));
	}

	private static final class InMemoryBlocklist implements TokenBlocklist {

		private final Map<String, Instant> entries = new HashMap<>();

		@Override
		public void block(String tokenId, Instant expiresAt) {
			entries.put(tokenId, expiresAt);
		}

		@Override
		public boolean isBlocked(String tokenId) {
			return entries.containsKey(tokenId);
		}

	}

}
