package com.soragae.jipge.domain.member.web;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.soragae.jipge.domain.member.dto.TermsResponse;
import com.soragae.jipge.domain.member.service.ConsentService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 약관 목록 API(API 명세 "인증·회원"). 로그인하지 않아도 볼 수 있다.
 */
@Tag(name = "회원")
@RestController
public class TermsController {

	private final ConsentService consentService;

	public TermsController(ConsentService consentService) {
		this.consentService = consentService;
	}

	@Operation(summary = "약관 목록", description = "유형별로 지금 시행 중인 약관. 동의할 때 여기서 받은 id를 termsId로 보낸다.")
	@ApiResponse(responseCode = "200", description = "약관 목록")
	@GetMapping("/api/v1/terms")
	public List<TermsResponse> terms() {
		return this.consentService.getTerms();
	}

}
