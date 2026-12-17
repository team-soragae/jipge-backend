package com.soragae.jipge.domain.member.dto;

import com.soragae.jipge.domain.member.entity.MemberRole;
import com.soragae.jipge.domain.member.entity.MemberStatus;

/**
 * 소셜 로그인으로 확인한 회원. 로그인 후 이동할 화면과 발급할 인증 정보를 정하는 데 쓴다.
 *
 * @param memberId 회원 ID. 세션 JWT의 {@code sub}가 된다.
 * @param role 권한. 세션 JWT의 {@code role} 클레임이 된다.
 * @param status 가입 단계. {@link MemberStatus#PENDING}이면 약관 동의 화면으로 보낸다.
 * @param newlyRegistered 이번 로그인으로 처음 가입했는지 여부
 */
public record LoginMember(long memberId, MemberRole role, MemberStatus status, boolean newlyRegistered) {

}
