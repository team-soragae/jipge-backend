package com.soragae.jipge.domain.auth.token;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 기기 세션 저장소(API 명세 "리프레시", 테이블 정의서 "테이블로 만들지 않는 것").
 *
 * <p>로그인 한 번이 기기 세션 하나다. 세션은 회원 ID와 리프레시 토큰 해시를 기억한다.
 *
 * <ul>
 *   <li>현재 토큰({@code current}): 지금 쓸 수 있는 토큰</li>
 *   <li>대체 토큰({@code alternates}): 유예 시간 안에 직전 토큰으로 재발급해 준 토큰(최근 몇 개). 현재 토큰과 똑같이 쓸
 *       수 있다. 응답 유실이나 동시 재발급으로 어느 응답이 브라우저에 남든 다음 재발급을 할 수 있게 한다.</li>
 *   <li>직전 토큰({@code previous}): 바로 전 회전 때 쓸 수 있던 토큰들(그때의 현재·대체 토큰). 유예 시간 안이면 한
 *       번 더 받아 주고, 지나서 들어오면 탈취로 보고 세션을 지운다. 회전과 동시에 다른 탭이 대체 토큰으로 재발급해도
 *       유예 시간 안이면 받아 준다.</li>
 * </ul>
 *
 * <p>세션은 있는데 위 어디에도 없는 토큰은 이 세션에서 예전에 회전된 토큰이다. 세션 ID는 추측할 수 없으므로(128비트),
 * 탈취한 토큰을 공격자가 여러 번 회전한 뒤 원래 사용자가 옛 토큰을 보낸 경우가 여기에 해당한다. 이때도 탈취로 보고
 * 세션을 지운다. 그렇지 않으면 원래 사용자만 로그아웃되고 공격자는 최대 수명까지 세션을 계속 쓴다.
 *
 * <p>유예 시간과 최대 수명은 저장소의 시계로 판단한다. 서버가 여러 대여도 시계 차이로 판단이 어긋나지 않는다.
 *
 * <p>회원별 세션 목록도 둔다. 회원당 세션 수를 제한하고, 탈퇴처럼 회원의 모든 세션을 지워야 할 때 쓴다.
 *
 * <p>토큰 원문은 저장하지 않고 해시만 저장한다. 저장소가 유출되어도 해시로는 재발급을 받을 수 없다. 한 세션의 상태는
 * 키 하나에 모아, 회전·폐기를 한 번에(원자적으로) 처리한다.
 */
public interface DeviceSessionStore extends ActiveSessions {

	/**
	 * 새 기기 세션을 만든다. 로그인 시각은 저장소의 시계로 기록한다.
	 *
	 * @return 저장소가 기록한 로그인 시각
	 */
	Instant create(String sessionId, long memberId, String tokenHash, Duration ttl);

	/**
	 * 세션 ID를 회원별 세션 목록에 넣거나 마지막 사용 시각을 갱신한다. 세션을 만들기 전에 호출해, 목록에 없는 세션이
	 * 생기지 않게 한다(목록에 없으면 {@link #deleteAll}로 지울 수 없다). 세션 생성이 실패해 목록에만 남은 ID는
	 * {@link #enforceLimit}이 정리한다.
	 *
	 * @param lastUsedAt 마지막 사용 시각. 상한을 넘었을 때 오래 쓰지 않은 세션부터 지우는 기준이다.
	 * @param listTtl 회원별 세션 목록의 보관 기간. 세션 최대 수명을 준다(호출할 때마다 연장).
	 */
	void track(long memberId, String sessionId, Instant lastUsedAt, Duration listTtl);

	/**
	 * 회원의 살아 있는 세션이 {@code maxSessions}개를 넘으면 가장 오래 쓰지 않은 세션부터 지운다. 이미 만료·삭제된
	 * 세션은 목록에서 함께 정리한다.
	 *
	 * @return 상한을 넘어 지운 세션 ID(오래 쓰지 않은 순)
	 */
	List<String> enforceLimit(long memberId, int maxSessions);

	/**
	 * 회원의 모든 기기 세션을 지운다(탈퇴, 전체 로그아웃).
	 *
	 * @return 지운 세션 수
	 */
	int deleteAll(long memberId);

	/**
	 * 토큰이 이 세션의 현재·대체·직전 토큰 중 하나이면 세션 주인을 돌려준다(회전 전 회원 확인용). 이때는 상태를 바꾸지
	 * 않는다. 세션은 있는데 어느 토큰과도 맞지 않으면 예전에 회전된 토큰이므로 세션을 지운다.
	 *
	 * @return 확인 결과. 세션이 없으면 {@link Ownership#NONE}
	 */
	Ownership findOwner(String sessionId, String tokenHash);

	/**
	 * 리프레시 토큰을 회전한다. 확인과 변경은 한 번에 처리해 동시 요청 사이에 빈틈이 없다.
	 *
	 * @param presentedHash 클라이언트가 보낸 토큰의 해시
	 * @param newHash 새로 발급할 토큰의 해시
	 * @param reuseGrace 회전된 토큰을 한 번 더 받아 주는 시간
	 * @param ttl 세션 유효 기간. 회전할 때마다 새로 시작하되 최대 수명을 넘지 않는다.
	 * @param maxLifetime 세션 최대 수명. 로그인 시각부터 이 기간이 지났으면 세션을 지운다.
	 */
	Rotation rotate(String sessionId, String presentedHash, String newHash, Duration reuseGrace, Duration ttl,
			Duration maxLifetime);

	/**
	 * 토큰이 이 세션의 것이면 세션을 지운다. 남의 세션 ID만 알아서는 지울 수 없다.
	 *
	 * @return 지웠으면 세션 주인, 세션이 없거나 토큰이 다르면 빈 값
	 */
	Optional<Long> revoke(String sessionId, String tokenHash);

	/** 세션을 지운다. 서명을 확인한 세션 JWT의 {@code sid}로만 호출한다. 없는 세션이어도 오류 없이 끝난다. */
	void delete(String sessionId);

	/**
	 * 토큰 주인 확인 결과.
	 *
	 * @param status 결과 종류
	 * @param memberId 세션 주인. {@link OwnershipStatus#NONE}이면 0이다.
	 */
	record Ownership(OwnershipStatus status, long memberId) {

		static final Ownership NONE = new Ownership(OwnershipStatus.NONE, 0L);

	}

	/** 토큰 주인 확인 결과 종류. */
	enum OwnershipStatus {

		/** 세션의 토큰이다. */
		OWNED,

		/** 세션은 있지만 예전에 회전된 토큰이다. 탈취로 보고 세션을 지웠다. */
		REUSED,

		/** 세션이 없다(만료, 로그아웃, 형식만 맞는 토큰). */
		NONE

	}

	/**
	 * 회전 결과.
	 *
	 * @param outcome 결과 종류
	 * @param memberId 세션 주인. {@link Outcome#INVALID}이면 0이다.
	 * @param remaining 회전 후 세션의 남은 유효 기간. 새 토큰과 쿠키의 유효 기간이 된다. 실패하면 0이다.
	 */
	record Rotation(Outcome outcome, long memberId, Duration remaining) {

		static final Rotation INVALID = new Rotation(Outcome.INVALID, 0L, Duration.ZERO);

		/** 새 토큰을 발급해도 되는지. */
		public boolean succeeded() {
			return this.outcome == Outcome.ROTATED || this.outcome == Outcome.GRACE;
		}

	}

	/** 회전 결과 종류. */
	enum Outcome {

		/** 현재·대체 토큰으로 정상 회전했다. */
		ROTATED,

		/** 유예 시간 안에 직전 토큰이 다시 들어와 대체 토큰을 발급했다(응답 유실, 동시 재발급). */
		GRACE,

		/** 유예 시간이 지난 직전 토큰이나 예전에 회전된 토큰이 들어왔다. 탈취로 보고 세션을 지웠다. */
		REUSED,

		/** 세션 최대 수명이 지났거나 세션 정보가 손상되었다. 세션을 지웠다. */
		EXPIRED,

		/** 세션이 없다. */
		INVALID

	}

}
