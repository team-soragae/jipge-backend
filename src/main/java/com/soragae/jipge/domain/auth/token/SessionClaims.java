package com.soragae.jipge.domain.auth.token;

import java.time.Instant;

import com.soragae.jipge.domain.member.entity.MemberRole;
import com.soragae.jipge.domain.member.entity.MemberStatus;

/**
 * 검증을 통과한 세션 JWT의 내용.
 *
 * <p>권한과 가입 단계는 발급 시점의 값이다. 약관 동의(#11)처럼 회원 상태가 바뀌면 세션 JWT를 새로 발급해야 반영된다.
 *
 * @param memberId 회원 ID({@code sub})
 * @param role 권한({@code role})
 * @param status 가입 단계({@code status})
 * @param tokenId 토큰 ID({@code jti})
 * @param sessionId 기기 세션 ID({@code sid})
 * @param expiresAt 만료 시각({@code exp})
 */
public record SessionClaims(long memberId, MemberRole role, MemberStatus status, String tokenId, String sessionId,
		Instant expiresAt) {

}
