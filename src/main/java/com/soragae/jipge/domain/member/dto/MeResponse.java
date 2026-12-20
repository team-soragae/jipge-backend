package com.soragae.jipge.domain.member.dto;

import org.jspecify.annotations.Nullable;

import com.soragae.jipge.domain.member.entity.MemberRole;
import com.soragae.jipge.domain.member.entity.MemberStatus;

/**
 * 내 정보 응답({@code GET /api/v1/me}).
 *
 * @param id 회원 ID
 * @param nickname 닉네임
 * @param email 소셜 계정 이메일. 제공자가 주지 않았으면 {@code null}이다.
 * @param profileImageUrl 프로필 이미지 주소. 없으면 {@code null}이다.
 * @param role 권한
 * @param status 가입 단계. {@code PENDING}이면 프론트엔드가 약관 동의 화면으로 보낸다.
 * @param onboardingCompleted 첫 로그인 온보딩을 마쳤는지 여부
 * @param usage 오늘의 질문 사용량
 */
public record MeResponse(long id, String nickname, @Nullable String email, @Nullable String profileImageUrl,
		MemberRole role, MemberStatus status, boolean onboardingCompleted, Usage usage) {

	/**
	 * @param dailyLimit 하루 질문 상한
	 * @param usedToday 오늘 사용한 횟수
	 */
	public record Usage(int dailyLimit, int usedToday) {

	}

}
