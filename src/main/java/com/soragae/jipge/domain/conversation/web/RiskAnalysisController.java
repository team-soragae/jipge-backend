package com.soragae.jipge.domain.conversation.web;

import org.jspecify.annotations.Nullable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.soragae.jipge.domain.auth.web.CurrentMember;
import com.soragae.jipge.domain.conversation.dto.RiskAnalysisDetailResponse;
import com.soragae.jipge.domain.conversation.dto.RiskAnalysisListResponse;
import com.soragae.jipge.domain.conversation.service.RiskAnalysisService;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 위험분석 이력 API(REQ-046). 회원만 쓸 수 있다.
 */
@Tag(name = "위험분석 이력")
@RestController
@RequestMapping("/api/v1/me/risk-analyses")
public class RiskAnalysisController {

	private final RiskAnalysisService riskAnalysisService;

	public RiskAnalysisController(RiskAnalysisService riskAnalysisService) {
		this.riskAnalysisService = riskAnalysisService;
	}

	@Operation(summary = "위험분석 이력 목록", description = "내 위험분석 이력을 최근에 분석한 순으로 조회한다. 주소는 호수 일부를 "
			+ "가린 값이다. nextCursor가 있으면 그 값을 cursor로 보내 다음 쪽을 읽는다.")
	@ApiResponse(responseCode = "200", description = "이력 목록")
	@ApiResponse(responseCode = "401", description = "LOGIN_REQUIRED, SESSION_EXPIRED")
	@ApiResponse(responseCode = "403", description = "TERMS_REQUIRED: 약관 동의 전 회원")
	@ApiResponse(responseCode = "422", description = "VALIDATION_FAILED: size 범위 오류, 잘못된 cursor")
	@GetMapping
	public RiskAnalysisListResponse list(@Parameter(hidden = true) CurrentMember member,
			@Parameter(description = "앞 쪽 응답의 nextCursor") @RequestParam(required = false) @Nullable String cursor,
			@Parameter(description = "조회할 개수(1~100)") @RequestParam(
					defaultValue = "" + RiskAnalysisService.DEFAULT_LIST_SIZE) int size) {
		if (size < 1 || size > RiskAnalysisService.MAX_LIST_SIZE) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
		return this.riskAnalysisService.list(member.requireActive().memberId(), cursor, size);
	}

	@Operation(summary = "위험분석 이력 상세", description = "사용자가 확인한 추출값(이름 마스킹)과 보고서를 조회한다. 원본 서류는 "
			+ "보관하지 않으므로 주지 않는다.")
	@ApiResponse(responseCode = "200", description = "이력 상세")
	@ApiResponse(responseCode = "401", description = "LOGIN_REQUIRED, SESSION_EXPIRED")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN_RESOURCE: 다른 회원의 이력. TERMS_REQUIRED: 약관 동의 전 회원")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND: 없는 이력")
	@GetMapping("/{id}")
	public RiskAnalysisDetailResponse detail(@Parameter(hidden = true) CurrentMember member, @PathVariable long id) {
		return this.riskAnalysisService.get(member.requireActive().memberId(), id);
	}

}
