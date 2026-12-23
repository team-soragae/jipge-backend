package com.soragae.jipge.domain.auth.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.soragae.jipge.domain.member.entity.MemberRole;
import com.soragae.jipge.domain.member.entity.MemberStatus;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

/** 관리자 확인이 일반 회원과 약관 동의 전 회원을 막는지 검증한다. */
class CurrentMemberTest {

	@Test
	void 관리자만_통과한다() {
		CurrentMember admin = new CurrentMember(1L, MemberRole.ADMIN, MemberStatus.ACTIVE, "sid");

		assertThat(admin.requireAdmin()).isSameAs(admin);
		assertRejected(MemberRole.USER, MemberStatus.ACTIVE, CommonErrorCode.FORBIDDEN_RESOURCE);
		assertRejected(MemberRole.ADMIN, MemberStatus.PENDING, CommonErrorCode.TERMS_REQUIRED);
	}

	private static void assertRejected(MemberRole role, MemberStatus status, CommonErrorCode expected) {
		assertThatThrownBy(() -> new CurrentMember(1L, role, status, "sid").requireAdmin())
			.isInstanceOfSatisfying(BusinessException.class, (ex) -> assertThat(ex.getErrorCode()).isEqualTo(expected));
	}

}
