package com.soragae.jipge.domain.member.web;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.soragae.jipge.domain.auth.internal.AllowedCaller;
import com.soragae.jipge.domain.auth.internal.ServiceCaller;
import com.soragae.jipge.domain.member.dto.HousingProfileSnapshot;
import com.soragae.jipge.domain.member.service.HousingProfileService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * FastAPI 전용 회원 API(API 명세 "Spring 내부 API"). {@code /internal}은 Nginx가 외부에 열지 않는다(D-08).
 */
@Tag(name = "내부")
@RestController
public class InternalMemberController {

	private final HousingProfileService housingProfileService;

	public InternalMemberController(HousingProfileService housingProfileService) {
		this.housingProfileService = housingProfileService;
	}

	@Operation(summary = "판정용 프로필 조회",
			description = "탭 실행의 기본값으로 쓴다. 소득·자산 원값이 들어 있으므로 규칙 엔진에만 쓴다. 저장한 적이 없으면 모든 "
					+ "항목이 null이고 version이 0이다.")
	@ApiResponse(responseCode = "200", description = "판정용 주거 프로필")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN_RESOURCE: 서비스 토큰 없음·불일치")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND: 없는 회원")
	@AllowedCaller(ServiceCaller.AI_API)
	@GetMapping("/internal/v1/members/{memberId}/profile")
	public HousingProfileSnapshot profile(@PathVariable long memberId) {
		return this.housingProfileService.getSnapshot(memberId);
	}

}
