package com.soragae.jipge.domain.auth.token;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.soragae.jipge.domain.auth.token.RefreshTokenStore.RefreshTokenUse;

/**
 * 리프레시 토큰을 발급·회전·폐기한다(API 명세 {@code POST /api/v1/auth/refresh}).
 *
 * <ul>
 *   <li>토큰은 의미 없는 256비트 난수다. JWT가 아니므로 저장소에 있어야만 유효하고, 폐기하면 즉시 쓸 수 없다.</li>
 *   <li>한 번 쓰면 새 토큰으로 바뀐다(회전). 유효 기간(14일)은 회전할 때마다 새로 시작한다.</li>
 *   <li>저장소에는 원문 대신 SHA-256 해시를 저장한다.</li>
 * </ul>
 */
@Service
public class RefreshTokenService {

	private static final int TOKEN_BYTES = 32;

	private static final Base64.Encoder BASE64_URL = Base64.getUrlEncoder().withoutPadding();

	private final SecureRandom secureRandom = new SecureRandom();

	private final RefreshTokenStore store;

	private final Clock clock;

	private final Duration ttl;

	private final Duration reuseGrace;

	public RefreshTokenService(RefreshTokenStore store, AuthProperties properties, Clock clock) {
		this.store = store;
		this.clock = clock;
		this.ttl = properties.refresh().ttl();
		this.reuseGrace = properties.refresh().reuseGrace();
	}

	/** 회원의 리프레시 토큰을 새로 발급한다. */
	public RefreshToken issue(long memberId) {
		byte[] bytes = new byte[TOKEN_BYTES];
		this.secureRandom.nextBytes(bytes);
		String value = BASE64_URL.encodeToString(bytes);
		this.store.save(hash(value), memberId, this.ttl);
		Instant issuedAt = Instant.now(this.clock);
		return new RefreshToken(value, issuedAt, issuedAt.plus(this.ttl));
	}

	/**
	 * 리프레시 토큰을 사용한다. 유효한 토큰은 즉시 폐기되므로, 호출하는 쪽은 새 토큰을 발급해 돌려줘야 한다
	 * ({@link RefreshTokenUse#graceReuse()}인 경우는 제외).
	 *
	 * @return 유효하면 토큰 주인과 사용 방식, 없거나 만료되었거나 이미 쓴 토큰이면 빈 값
	 */
	public Optional<RefreshTokenUse> consume(String value) {
		return this.store.consume(hash(value), this.reuseGrace);
	}

	/** 리프레시 토큰을 폐기한다. 없는 토큰이어도 오류 없이 끝난다. */
	public void revoke(String value) {
		this.store.delete(hash(value));
	}

	static String hash(String value) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			return BASE64_URL.encodeToString(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 is not available", ex);
		}
	}

	/**
	 * 발급한 리프레시 토큰.
	 *
	 * @param value 토큰 원문. 리프레시 쿠키 값이며 로그에 남기지 않는다.
	 * @param issuedAt 발급 시각
	 * @param expiresAt 만료 시각
	 */
	public record RefreshToken(String value, Instant issuedAt, Instant expiresAt) {

		@Override
		public String toString() {
			return "RefreshToken[expiresAt=" + this.expiresAt + "]";
		}

	}

}
