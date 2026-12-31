package com.soragae.jipge.domain.conversation.web;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.soragae.jipge.domain.auth.internal.AllowedCaller;
import com.soragae.jipge.domain.auth.internal.ForwardedUserHeaders;
import com.soragae.jipge.domain.auth.internal.ServiceCaller;
import com.soragae.jipge.domain.auth.service.SessionAuthenticator;
import com.soragae.jipge.domain.auth.token.RunTokenService;
import com.soragae.jipge.domain.auth.web.CurrentGuest;
import com.soragae.jipge.domain.auth.web.CurrentMember;
import com.soragae.jipge.domain.conversation.dto.RunAcceptResponse;
import com.soragae.jipge.domain.conversation.dto.RunCompleteRequest;
import com.soragae.jipge.domain.conversation.dto.RunCompleteResponse;
import com.soragae.jipge.domain.conversation.dto.TurnAcceptResponse;
import com.soragae.jipge.domain.conversation.service.RunService;
import com.soragae.jipge.domain.guest.GuestSessionService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import tools.jackson.databind.JsonNode;

/**
 * FastAPI 전용 실행 API(API 명세 "Spring 내부 API"). {@code /internal}은 Nginx가 외부에 열지 않는다(D-08).
 *
 * <p>모든 요청은 서비스 토큰({@link AllowedCaller})이 필요하다. 실행 접수는 사용자 세션 JWT를 다시 검증해 회원을 확인하거나
 * 비회원 ID의 세션을 확인하고,
 * 완료 보고는 접수 때 발급한 실행 토큰으로 {@code subject}가 접수한 사용자인지 확인한다. 결과 출력 조회는 턴 작업 중에
 * 호출하므로 서비스 토큰만 검사하고, 요청한 회원의 결과인지는 {@code memberId}로 확인한다.
 */
@Tag(name = "내부")
@RestController
public class InternalRunController {

	private final SessionAuthenticator sessionAuthenticator;

	private final RunService runService;

	private final RunTokenService runTokenService;

	private final GuestSessionService guestSessionService;

	public InternalRunController(SessionAuthenticator sessionAuthenticator, RunService runService,
			RunTokenService runTokenService, GuestSessionService guestSessionService) {
		this.sessionAuthenticator = sessionAuthenticator;
		this.runService = runService;
		this.runTokenService = runTokenService;
		this.guestSessionService = guestSessionService;
	}

	@Operation(summary = "실행 접수",
			description = "탭 실행·위험분석을 시작할 때 사용자를 확인하고 실행 토큰을 발급한다. 저장하는 것은 없다. 회원은 사용자 "
					+ "세션 JWT를 Authorization: Bearer 헤더로, 비회원은 비회원 쿠키 값을 X-Guest-Id 헤더로 보낸다. 요청 본문은 없다.")
	@ApiResponse(responseCode = "201", description = "실행 토큰 발급")
	@ApiResponse(responseCode = "401", description = "LOGIN_REQUIRED: 헤더 없음. SESSION_EXPIRED: JWT 만료·무효")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN_RESOURCE: 서비스 토큰 없음·불일치. TERMS_REQUIRED: 약관 동의 전 회원")
	@ApiResponse(responseCode = "410", description = "GUEST_EXPIRED: 비회원 세션 만료")
	@AllowedCaller(ServiceCaller.AI_API)
	@PostMapping("/internal/v1/runs")
	@ResponseStatus(HttpStatus.CREATED)
	public RunAcceptResponse accept(
			@Parameter(description = "Bearer {사용자 세션 JWT}") @RequestHeader(name = HttpHeaders.AUTHORIZATION,
					required = false) @Nullable String authorization,
			@Parameter(description = "비회원 쿠키 값. 비회원일 때만 보낸다.") @RequestHeader(
					name = ForwardedUserHeaders.GUEST_ID, required = false) @Nullable String guestId) {
		TurnAcceptResponse.Subject subject = switch (this.sessionAuthenticator.authenticate(authorization, guestId)) {
			case CurrentMember member -> TurnAcceptResponse.Subject.member(member.requireActive().memberId());
			case CurrentGuest guest ->
				TurnAcceptResponse.Subject.guest(this.guestSessionService.require(guest.guestId()).guestId());
		};
		return new RunAcceptResponse(this.runTokenService.issue(subject.type(), subject.id()), subject);
	}

	@Operation(summary = "실행 완료 보고",
			description = "탭에서 실행한 Tool 결과를 저장한다. 위험분석이면 riskAnalysis로 이력 요약을 함께 저장한다. "
					+ "대화에서 시작한 위험분석은 inputComponentId의 카드와 같은 메시지에 결과 카드를 붙이고, 붙일 수 없으면 카드만 생략한다. "
					+ "같은 보고를 다시 보내면 이미 저장한 결과는 건너뛰고 같은 응답을 준다.")
	@ApiResponse(responseCode = "201", description = "저장 완료(재전송 포함)")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN_RESOURCE: 서비스 토큰·실행 토큰 없음·불일치")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND: 없는 회원")
	@ApiResponse(responseCode = "410", description = "GUEST_EXPIRED: 비회원 세션 만료")
	@ApiResponse(responseCode = "422", description = "VALIDATION_FAILED: 요청 형식 오류, 알 수 없는 subject, 비회원의 위험분석")
	@AllowedCaller(ServiceCaller.AI_WORKER)
	@PostMapping("/internal/v1/runs/complete")
	@ResponseStatus(HttpStatus.CREATED)
	public RunCompleteResponse complete(
			@Parameter(description = "실행 접수 응답의 runToken") @RequestHeader(name = RunTokenService.HEADER,
					required = false) @Nullable String runToken,
			@Valid @RequestBody RunCompleteRequest request) {
		this.runTokenService.requireValid(request.subject().type(), request.subject().id(), runToken);
		return this.runService.complete(request);
	}

	@Operation(summary = "결과 출력 조회",
			description = "저장된 결과의 출력(analysis_results.output)을 그대로 돌려준다. 위험분석 보고서 질문에 답할 때 "
					+ "FastAPI 작업자가 쓴다. 회원의 위험분석 결과만 대상이다.")
	@ApiResponse(responseCode = "200", description = "결과 출력(JSON)")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN_RESOURCE: 서비스 토큰 없음·불일치")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND: 없는 결과, 그 회원의 결과가 아님, 위험분석 결과가 아님")
	@ApiResponse(responseCode = "422", description = "VALIDATION_FAILED: memberId 없음·형식 오류")
	@AllowedCaller(ServiceCaller.AI_WORKER)
	@GetMapping("/internal/v1/results/{resultId}")
	public JsonNode output(@PathVariable String resultId,
			@Parameter(description = "결과를 요청한 회원 ID") @RequestParam long memberId) {
		return this.runService.getOutput(memberId, resultId);
	}

}
