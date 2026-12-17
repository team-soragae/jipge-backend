package com.soragae.jipge.domain.auth.token;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import com.soragae.jipge.domain.auth.token.DeviceSessionStore.Outcome;
import com.soragae.jipge.domain.auth.token.DeviceSessionStore.Ownership;
import com.soragae.jipge.domain.auth.token.DeviceSessionStore.OwnershipStatus;
import com.soragae.jipge.domain.auth.token.DeviceSessionStore.Rotation;

/**
 * 기기 세션과 그 리프레시 토큰을 만들고·회전하고·폐기한다(API 명세 {@code POST /api/v1/auth/refresh}).
 *
 * <ul>
 *   <li>로그인 한 번이 기기 세션 하나다. 세션 JWT의 {@code sid}와 리프레시 토큰이 같은 세션을 가리킨다.</li>
 *   <li>리프레시 토큰은 {@code 세션 ID.비밀값} 형식의 난수다(세션 ID 128비트, 비밀값 256비트). JWT가 아니므로 저장소에
 *       있어야만 유효하고, 세션을 지우면 즉시 쓸 수 없다.</li>
 *   <li>한 번 쓰면 새 토큰으로 바뀐다(회전). 유효 기간(14일)은 회전할 때마다 새로 시작하지만, 로그인한 시각부터 최대
 *       수명(30일)을 넘지 않는다.</li>
 *   <li>회전된 토큰이 유예 시간 뒤에 다시 오면 탈취로 보고 세션을 지운다. 바로 전 토큰뿐 아니라 그 이전에 회전된
 *       토큰도 마찬가지다.</li>
 *   <li>회원당 기기 세션은 정해진 수(5개)까지만 유지한다. 넘으면 가장 오래 쓰지 않은 세션을 지운다. 쿠키를 지워 버려진
 *       세션이 실제로 쓰는 기기의 세션보다 먼저 정리된다.</li>
 *   <li>저장소에는 비밀값 대신 SHA-256 해시를 저장한다.</li>
 * </ul>
 */
@Service
public class DeviceSessionService {

	private static final Logger log = LoggerFactory.getLogger(DeviceSessionService.class);

	private static final int SESSION_ID_BYTES = 16;

	private static final int SECRET_BYTES = 32;

	/** 세션 ID(22자)와 비밀값(43자)을 점으로 이은 Base64URL 문자열. */
	private static final Pattern TOKEN_FORMAT = Pattern.compile("([A-Za-z0-9_-]{22})\\.([A-Za-z0-9_-]{43})");

	private static final Base64.Encoder BASE64_URL = Base64.getUrlEncoder().withoutPadding();

	private final SecureRandom secureRandom = new SecureRandom();

	private final DeviceSessionStore store;

	private final Clock clock;

	private final Duration ttl;

	private final Duration reuseGrace;

	private final Duration maxLifetime;

	private final int maxSessions;

	public DeviceSessionService(DeviceSessionStore store, AuthProperties properties, Clock clock) {
		this.store = store;
		this.clock = clock;
		this.ttl = properties.refresh().ttl();
		this.reuseGrace = properties.refresh().reuseGrace();
		this.maxLifetime = properties.refresh().maxLifetime();
		this.maxSessions = properties.refresh().maxSessions();
	}

	/**
	 * 회원의 기기 세션을 새로 만들고 첫 리프레시 토큰을 발급한다. 회원의 세션이 상한을 넘으면 가장 오래된 세션을 지운다.
	 *
	 * <p>세션은 회원별 목록에 먼저 넣고 만든다. 목록에 넣지 못하면 세션을 만들지 않고 예외를 던진다(로그인 실패). 목록에
	 * 없는 세션은 탈퇴할 때 지울 수 없기 때문이다. 상한 정리는 실패해도 로그인을 계속하며, 다음 로그인 때 다시 정리된다.
	 */
	public RefreshToken start(long memberId) {
		String sessionId = randomBase64(SESSION_ID_BYTES);
		String secret = randomBase64(SECRET_BYTES);
		Instant issuedAt = Instant.now(this.clock);
		this.store.track(memberId, sessionId, issuedAt, this.maxLifetime);
		this.store.create(sessionId, memberId, hash(secret), this.ttl);
		try {
			List<String> evicted = this.store.enforceLimit(memberId, this.maxSessions);
			if (!evicted.isEmpty()) {
				log.info("Oldest sessions ended by session limit: memberId={}, sessionIds={}", memberId, evicted);
			}
		}
		catch (DataAccessException ex) {
			log.warn("Could not apply the session limit: memberId={}", memberId, ex);
		}
		return new RefreshToken(sessionId + "." + secret, sessionId, issuedAt, issuedAt.plus(this.ttl));
	}

	/**
	 * 리프레시 토큰의 세션 주인을 확인한다. 회전하기 전에 회원이 아직 있는지 확인하는 데 쓴다.
	 *
	 * <p>세션은 있는데 이 세션에서 예전에 회전된 토큰이면 탈취로 보고 세션을 지운다. 공격자가 훔친 토큰을 여러 번
	 * 회전한 뒤 원래 사용자가 옛 토큰을 보내는 경우다.
	 *
	 * @return 유효한 형식이고 세션의 토큰과 일치하면 세션 ID와 회원 ID, 아니면 빈 값
	 */
	public Optional<SessionOwner> findOwner(String refreshToken) {
		Optional<ParsedToken> parsed = parse(refreshToken);
		if (parsed.isEmpty()) {
			return Optional.empty();
		}
		String sessionId = parsed.get().sessionId();
		Ownership ownership = this.store.findOwner(sessionId, parsed.get().secretHash());
		if (ownership.status() == OwnershipStatus.REUSED) {
			log.warn("Stale refresh token reuse detected, session revoked: memberId={}, sessionId={}",
					ownership.memberId(), sessionId);
		}
		return (ownership.status() == OwnershipStatus.OWNED)
				? Optional.of(new SessionOwner(sessionId, ownership.memberId())) : Optional.empty();
	}

	/**
	 * 리프레시 토큰을 회전해 새 토큰을 발급한다.
	 *
	 * <p>응답을 받지 못해 같은 토큰으로 다시 요청하거나, 여러 요청이 동시에 재발급하면, 늦은 요청은 이미 회전된 토큰을
	 * 보낸다. 유예 시간 안이면 이 요청에도 새 토큰을 발급하고, 앞서 발급한 토큰도 계속 쓸 수 있게 둔다. 유예 시간이 지난
	 * 뒤에 회전된 토큰이 들어오면 탈취로 보고 세션을 지운다.
	 *
	 * @return 새 리프레시 토큰. 유효 기간은 최대 수명까지 남은 시간을 넘지 않는다. 형식이 틀렸거나, 세션이 없거나,
	 *         최대 수명이 지났거나, 재사용이 감지되면 빈 값
	 */
	public Optional<RefreshToken> rotate(String refreshToken) {
		Optional<ParsedToken> parsed = parse(refreshToken);
		if (parsed.isEmpty()) {
			return Optional.empty();
		}
		String sessionId = parsed.get().sessionId();
		String secret = randomBase64(SECRET_BYTES);
		Instant issuedAt = Instant.now(this.clock);
		Rotation rotation = this.store.rotate(sessionId, parsed.get().secretHash(), hash(secret), this.reuseGrace,
				this.ttl, this.maxLifetime);
		if (rotation.outcome() == Outcome.REUSED) {
			log.warn("Refresh token reuse detected, session revoked: memberId={}, sessionId={}", rotation.memberId(),
					sessionId);
		}
		else if (rotation.outcome() == Outcome.EXPIRED) {
			log.info("Session reached its maximum lifetime: memberId={}, sessionId={}", rotation.memberId(),
					sessionId);
		}
		else if (rotation.outcome() == Outcome.GRACE) {
			log.info("Session refreshed with recently rotated token: memberId={}, sessionId={}", rotation.memberId(),
					sessionId);
		}
		if (!rotation.succeeded()) {
			return Optional.empty();
		}
		touch(rotation.memberId(), sessionId, issuedAt);
		return Optional.of(new RefreshToken(sessionId + "." + secret, sessionId, issuedAt,
				issuedAt.plus(rotation.remaining())));
	}

	/**
	 * 리프레시 토큰의 기기 세션을 지운다. 형식이 틀렸거나, 없거나, 이 세션의 토큰이 아니면 아무것도 하지 않는다.
	 *
	 * @return 지운 세션의 주인
	 */
	public Optional<SessionOwner> revoke(String refreshToken) {
		return parse(refreshToken).flatMap((parsed) -> this.store.revoke(parsed.sessionId(), parsed.secretHash())
			.map((memberId) -> new SessionOwner(parsed.sessionId(), memberId)));
	}

	/** 기기 세션을 지운다. 서명을 확인한 세션 JWT의 {@code sid}로만 호출한다. */
	public void revokeSession(String sessionId) {
		this.store.delete(sessionId);
	}

	/**
	 * 회원의 모든 기기 세션을 지운다. 탈퇴처럼 회원의 로그인 상태를 모두 끝내야 할 때 쓴다. 지운 세션의 세션 JWT도
	 * 즉시 거부된다.
	 *
	 * @return 지운 세션 수
	 */
	public int revokeAllSessions(long memberId) {
		return this.store.deleteAll(memberId);
	}

	/** 회원별 세션 목록의 마지막 사용 시각을 갱신한다. 상한 정리 순서에만 쓰이므로 실패해도 재발급은 계속한다. */
	private void touch(long memberId, String sessionId, Instant usedAt) {
		try {
			this.store.track(memberId, sessionId, usedAt, this.maxLifetime);
		}
		catch (DataAccessException ex) {
			log.warn("Could not record session use: memberId={}, sessionId={}", memberId, sessionId, ex);
		}
	}

	private String randomBase64(int byteCount) {
		byte[] bytes = new byte[byteCount];
		this.secureRandom.nextBytes(bytes);
		return BASE64_URL.encodeToString(bytes);
	}

	private static Optional<ParsedToken> parse(String refreshToken) {
		var matcher = TOKEN_FORMAT.matcher(refreshToken);
		if (!matcher.matches()) {
			return Optional.empty();
		}
		return Optional.of(new ParsedToken(matcher.group(1), hash(matcher.group(2))));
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

	private record ParsedToken(String sessionId, String secretHash) {

	}

	/**
	 * 기기 세션의 주인.
	 *
	 * @param sessionId 세션 ID
	 * @param memberId 회원 ID
	 */
	public record SessionOwner(String sessionId, long memberId) {

	}

	/**
	 * 발급한 리프레시 토큰.
	 *
	 * @param value 토큰 원문({@code 세션 ID.비밀값}). 리프레시 쿠키 값이며 로그에 남기지 않는다.
	 * @param sessionId 기기 세션 ID. 세션 JWT의 {@code sid}가 된다.
	 * @param issuedAt 발급 시각
	 * @param expiresAt 만료 시각
	 */
	public record RefreshToken(String value, String sessionId, Instant issuedAt, Instant expiresAt) {

		@Override
		public String toString() {
			return "RefreshToken[sessionId=" + this.sessionId + ", expiresAt=" + this.expiresAt + "]";
		}

	}

}
