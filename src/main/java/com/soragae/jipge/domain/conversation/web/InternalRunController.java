package com.soragae.jipge.domain.conversation.web;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.soragae.jipge.domain.auth.internal.AllowedCaller;
import com.soragae.jipge.domain.auth.internal.ServiceCaller;
import com.soragae.jipge.domain.conversation.dto.RunCompleteRequest;
import com.soragae.jipge.domain.conversation.dto.RunCompleteResponse;
import com.soragae.jipge.domain.conversation.service.RunService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * FastAPI 전용 실행 완료 API(API 명세 "Spring 내부 API"). {@code /internal}은 Nginx가 외부에 열지 않는다(D-08).
 *
 * <p>서비스 토큰으로 FastAPI 작업자인지만 확인하고 요청의 {@code subject}는 그대로 믿는다. 실행 토큰 검사는 #10의 다음
 * PR에서 붙인다.
 */
@Tag(name = "내부")
@RestController
public class InternalRunController {

	private final RunService runService;

	public InternalRunController(RunService runService) {
		this.runService = runService;
	}

	@Operation(summary = "실행 완료 보고",
			description = "탭에서 실행한 Tool 결과를 저장한다. 위험분석이면 riskAnalysis로 이력 요약을 함께 저장한다. "
					+ "같은 보고를 다시 보내면 이미 저장한 결과는 건너뛰고 같은 응답을 준다.")
	@ApiResponse(responseCode = "201", description = "저장 완료(재전송 포함)")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN_RESOURCE: 서비스 토큰 없음·불일치")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND: 없는 회원")
	@ApiResponse(responseCode = "422", description = "VALIDATION_FAILED: 요청 형식 오류, 회원이 아닌 subject")
	@AllowedCaller(ServiceCaller.AI_WORKER)
	@PostMapping("/internal/v1/runs/complete")
	@ResponseStatus(HttpStatus.CREATED)
	public RunCompleteResponse complete(@Valid @RequestBody RunCompleteRequest request) {
		return this.runService.complete(request);
	}

}
