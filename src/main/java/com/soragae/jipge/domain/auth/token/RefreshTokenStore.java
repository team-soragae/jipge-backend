package com.soragae.jipge.domain.auth.token;

import java.time.Duration;
import java.util.Optional;

/**
 * 리프레시 토큰 저장소(API 명세 "리프레시", 테이블 정의서 "테이블로 만들지 않는 것").
 *
 * <p>토큰 원문은 저장하지 않고 해시만 저장한다. 저장소가 유출되어도 해시로는 재발급을 받을 수 없다.
 */
public interface RefreshTokenStore {

	/** 새 리프레시 토큰을 저장한다. */
	void save(String tokenHash, long memberId, Duration ttl);

	/**
	 * 리프레시 토큰을 한 번만 쓸 수 있게 꺼낸다(회전). 꺼낸 토큰은 즉시 삭제하고, {@code reuseGrace} 동안만 회전된
	 * 토큰으로 기억한다. 꺼내기와 기억하기는 한 번에(원자적으로) 처리해, 동시 요청 사이에 빈틈이 없다.
	 *
	 * @return 유효한 토큰이면 회원 ID와 사용 방식, 없거나 만료되었으면 빈 값
	 */
	Optional<RefreshTokenUse> consume(String tokenHash, Duration reuseGrace);

	/** 리프레시 토큰을 폐기한다(로그아웃). 회전된 토큰 기록도 함께 지운다. */
	void delete(String tokenHash);

	/**
	 * 리프레시 토큰 사용 결과.
	 *
	 * @param memberId 토큰 주인
	 * @param graceReuse 유예 시간 안에 이미 회전된 토큰을 다시 쓴 경우. 다른 요청이 새 리프레시 토큰을 받아 갔으므로,
	 *        이 요청에는 리프레시 토큰을 새로 발급하지 않는다.
	 */
	record RefreshTokenUse(long memberId, boolean graceReuse) {

	}

}
