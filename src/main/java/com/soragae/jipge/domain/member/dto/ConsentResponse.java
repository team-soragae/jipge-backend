package com.soragae.jipge.domain.member.dto;

import com.soragae.jipge.domain.member.entity.MemberStatus;

/**
 * 약관 동의 응답.
 *
 * @param memberStatus 동의를 반영한 가입 단계. 필수 약관에 모두 동의했으면 {@code ACTIVE}다.
 */
public record ConsentResponse(MemberStatus memberStatus) {

}
