package com.soragae.jipge.domain.member.web;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.soragae.jipge.domain.auth.service.AuthSessionService;
import com.soragae.jipge.domain.auth.web.CurrentMember;
import com.soragae.jipge.domain.member.dto.MeResponse;
import com.soragae.jipge.domain.member.service.MemberQueryService;
import com.soragae.jipge.domain.member.service.MemberWithdrawalService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 내 정보와 탈퇴 API(API 명세 "인증·회원").
 */
@Tag(name = "회원")
@RestController
@RequestMapping("/api/v1/me")
public class MeController {

	private final MemberQueryService memberQueryService;

	private final MemberWithdrawalService memberWithdrawalService;

	private final AuthSessionService authSessionService;

	public MeController(MemberQueryService memberQueryService, MemberWithdrawalService memberWithdrawalService,
			AuthSessionService authSessionService) {
		this.memberQueryService = memberQueryService;
		this.memberWithdrawalService = memberWithdrawalService;
		this.authSessionService = authSessionService;
	}

	@Operation(summary = "내 정보", description = "로그인한 회원의 정보. 약관 동의 전(PENDING) 회원도 조회할 수 있다. "
			+ "프론트엔드는 이 응답으로 회원 여부를 판단하며, 401이면 비회원으로 본다.")
	@ApiResponse(responseCode = "200", description = "내 정보")
	@ApiResponse(responseCode = "401",
			description = "LOGIN_REQUIRED: 세션 쿠키 없음(비회원). SESSION_EXPIRED: 세션 JWT 만료·무효, 재발급 후 다시 호출한다.")
	@GetMapping
	public MeResponse me(@Parameter(hidden = true) CurrentMember member) {
		return this.memberQueryService.getMe(member.memberId());
	}

	@Operation(summary = "탈퇴", description = "회원 데이터(프로필, 소득·자산, 대화, 핀, 위험분석 이력)를 즉시 삭제하고, 모든 기기에서 "
			+ "로그아웃하며 인증 쿠키를 지운다. 복구할 수 없다. 같은 구글 계정으로 다시 로그인하면 새 계정이 된다.")
	@ApiResponse(responseCode = "204", description = "탈퇴 완료")
	@ApiResponse(responseCode = "401", description = "LOGIN_REQUIRED, SESSION_EXPIRED")
	@ApiResponse(responseCode = "403", description = "TERMS_REQUIRED: 약관 동의 전 회원")
	@DeleteMapping
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void withdraw(@Parameter(hidden = true) CurrentMember member, HttpServletResponse response) {
		long memberId = member.requireActive().memberId();
		this.memberWithdrawalService.withdraw(memberId);
		this.authSessionService.endAll(response, memberId);
	}

}
