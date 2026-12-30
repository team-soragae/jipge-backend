package com.soragae.jipge.domain.auth.web;

import com.soragae.jipge.domain.member.entity.MemberRole;
import com.soragae.jipge.domain.member.entity.MemberStatus;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

/**
 * 요청을 보낸 회원. 세션 쿠키의 JWT를 검증해 만든다({@link CurrentMemberArgumentResolver}).
 *
 * <p>Controller 메서드의 파라미터로 선언하면 로그인한 회원만 호출할 수 있다. 회원 ID는 이 값에서만 가져오고, 요청 본문이나
 * 경로의 ID로 본인 여부를 판단하지 않는다(NFR-002·003).
 *
 * <pre>{@code
 * @GetMapping("/api/v1/me")
 * public MeResponse me(@Parameter(hidden = true) CurrentMember member) { ... }
 * }</pre>
 *
 * <p>권한과 가입 단계는 세션 JWT를 발급한 시점의 값이다. 최신 값이 필요하면 회원을 다시 조회한다.
 *
 * @param memberId 회원 ID
 * @param role 권한
 * @param status 가입 단계. 약관 동의 전이면 {@link MemberStatus#PENDING}이다.
 * @param sessionId 기기 세션 ID
 */
public record CurrentMember(long memberId, MemberRole role, MemberStatus status, String sessionId)
		implements CurrentUser {

	/**
	 * 필수 약관 동의를 마친 회원(ACTIVE)인지 확인한다. API 명세의 권한 "회원"은 ACTIVE 회원을 뜻한다.
	 *
	 * @return 이 회원
	 * @throws BusinessException {@link CommonErrorCode#TERMS_REQUIRED}: 약관 동의 전(PENDING) 회원
	 */
	public CurrentMember requireActive() {
		if (this.status != MemberStatus.ACTIVE) {
			throw new BusinessException(CommonErrorCode.TERMS_REQUIRED);
		}
		return this;
	}

	/**
	 * 관리자인지 확인한다. 관리자 API는 첫 줄에서 호출한다(NFR-003).
	 *
	 * @return 이 회원
	 * @throws BusinessException {@link CommonErrorCode#FORBIDDEN_RESOURCE}: 관리자가 아닌 회원.
	 *         {@link CommonErrorCode#TERMS_REQUIRED}: 약관 동의 전(PENDING) 회원
	 */
	public CurrentMember requireAdmin() {
		requireActive();
		if (this.role != MemberRole.ADMIN) {
			throw new BusinessException(CommonErrorCode.FORBIDDEN_RESOURCE);
		}
		return this;
	}

}
