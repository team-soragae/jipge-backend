package com.soragae.jipge.domain.conversation.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.soragae.jipge.domain.auth.web.CurrentMember;
import com.soragae.jipge.domain.conversation.dto.ResultResponse;
import com.soragae.jipge.domain.conversation.service.RunService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 결과 조회 API(API 명세 "대화·결과·핀"). 지금은 회원만 쓸 수 있고, 비회원 결과는 #12에서 추가한다.
 */
@Tag(name = "대화")
@RestController
public class ResultController {

	private final RunService runService;

	public ResultController(RunService runService) {
		this.runService = runService;
	}

	@Operation(summary = "결과 상세", description = "저장된 Tool 실행 결과의 계산 입력·출력과 기준(규칙 버전, 데이터 기준)을 "
			+ "조회한다. 탭 실행은 SSE done의 resultId로, 채팅은 카드의 resultId로 조회한다.")
	@ApiResponse(responseCode = "200", description = "결과 상세")
	@ApiResponse(responseCode = "401", description = "LOGIN_REQUIRED, SESSION_EXPIRED")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN_RESOURCE: 다른 회원의 결과. TERMS_REQUIRED: 약관 동의 전 회원")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND: 없는 결과")
	@GetMapping("/api/v1/results/{resultId}")
	public ResultResponse result(@Parameter(hidden = true) CurrentMember member, @PathVariable String resultId) {
		return this.runService.getResult(member.requireActive().memberId(), resultId);
	}

}
