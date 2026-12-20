package com.soragae.jipge.domain.member.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.soragae.jipge.domain.auth.web.CurrentMember;
import com.soragae.jipge.domain.member.dto.MeResponse;
import com.soragae.jipge.domain.member.service.MemberQueryService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 내 정보 API(API 명세 "인증·회원").
 */
@Tag(name = "회원")
@RestController
@RequestMapping("/api/v1/me")
public class MeController {

	private final MemberQueryService memberQueryService;

	public MeController(MemberQueryService memberQueryService) {
		this.memberQueryService = memberQueryService;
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

}
