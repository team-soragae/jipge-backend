package com.soragae.jipge.domain.conversation.web;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.soragae.jipge.domain.auth.internal.AllowedCaller;
import com.soragae.jipge.domain.auth.internal.ForwardedUserHeaders;
import com.soragae.jipge.domain.auth.internal.ServiceCaller;
import com.soragae.jipge.domain.auth.service.SessionAuthenticator;
import com.soragae.jipge.domain.auth.token.TurnTokenService;
import com.soragae.jipge.domain.auth.web.CurrentGuest;
import com.soragae.jipge.domain.auth.web.CurrentMember;
import com.soragae.jipge.domain.conversation.dto.TurnAcceptRequest;
import com.soragae.jipge.domain.conversation.dto.TurnAcceptResponse;
import com.soragae.jipge.domain.conversation.dto.TurnCompleteRequest;
import com.soragae.jipge.domain.conversation.dto.TurnCompleteResponse;
import com.soragae.jipge.domain.conversation.dto.TurnFailRequest;
import com.soragae.jipge.domain.conversation.service.GuestTurnService;
import com.soragae.jipge.domain.conversation.service.TurnService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * FastAPI 전용 턴 API(API 명세 "Spring 내부 API"). {@code /internal}은 Nginx가 외부에 열지 않는다(D-08).
 *
 * <p>모든 요청은 서비스 토큰({@link AllowedCaller})이 필요하다. 턴 접수는 사용자 세션 JWT를 다시 검증해 회원을 확인하거나
 * 비회원 ID의 세션을 확인하고,
 * 완료·실패 보고는 접수 때 발급한 턴 토큰으로 그 턴의 보고인지 확인한다.
 */
@Tag(name = "내부")
@RestController
@RequestMapping("/internal/v1")
public class InternalTurnController {

	private final SessionAuthenticator sessionAuthenticator;

	private final TurnService turnService;

	private final GuestTurnService guestTurnService;

	private final TurnTokenService turnTokenService;

	public InternalTurnController(SessionAuthenticator sessionAuthenticator, TurnService turnService,
			GuestTurnService guestTurnService, TurnTokenService turnTokenService) {
		this.sessionAuthenticator = sessionAuthenticator;
		this.turnService = turnService;
		this.guestTurnService = guestTurnService;
		this.turnTokenService = turnTokenService;
	}

	@Operation(summary = "턴 접수",
			description = "턴과 사용자 메시지를 저장하고 현재 대화 상태와 최근 메시지를 돌려준다. 같은 clientMessageId로 다시 "
					+ "보내면 처음 접수한 턴을 돌려준다. 회원은 사용자 세션 JWT를 Authorization: Bearer 헤더로, 비회원은 "
					+ "비회원 쿠키 값을 X-Guest-Id, 사용자 IP를 X-Client-IP 헤더로 보낸다.")
	@ApiResponse(responseCode = "201", description = "턴 접수(재전송 포함)")
	@ApiResponse(responseCode = "401", description = "LOGIN_REQUIRED: 헤더 없음. SESSION_EXPIRED: JWT 만료·무효")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN_RESOURCE: 다른 회원의 대화, 서비스 토큰 불일치. TERMS_REQUIRED: 약관 동의 전 회원")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND: 없거나 삭제된 대화")
	@ApiResponse(responseCode = "409", description = "TURN_IN_PROGRESS, STATE_VERSION_CONFLICT")
	@ApiResponse(responseCode = "410", description = "GUEST_EXPIRED: 비회원 세션 만료")
	@ApiResponse(responseCode = "422", description = "VALIDATION_FAILED: 요청 형식 오류, 비회원인데 X-Client-IP 없음")
	@ApiResponse(responseCode = "429", description = "QUOTA_EXCEEDED: 질문 상한 초과. Retry-After: 회원과 비회원 IP는 다음 "
			+ "자정(한국 시간), 비회원 세션은 세션 만료까지 남은 초")
	@AllowedCaller(ServiceCaller.AI_API)
	@PostMapping("/conversations/{conversationId}/turns")
	@ResponseStatus(HttpStatus.CREATED)
	public TurnAcceptResponse accept(
			@Parameter(description = "Bearer {사용자 세션 JWT}") @RequestHeader(name = HttpHeaders.AUTHORIZATION,
					required = false) @Nullable String authorization,
			@Parameter(description = "비회원 쿠키 값. 비회원일 때만 보낸다.") @RequestHeader(
					name = ForwardedUserHeaders.GUEST_ID, required = false) @Nullable String guestId,
			@Parameter(description = "사용자 IP(Nginx의 X-Real-IP). 비회원은 필수다.") @RequestHeader(
					name = ForwardedUserHeaders.CLIENT_IP, required = false) @Nullable String clientIp,
			@PathVariable String conversationId, @Valid @RequestBody TurnAcceptRequest request) {
		return switch (this.sessionAuthenticator.authenticate(authorization, guestId)) {
			case CurrentMember member ->
				this.turnService.accept(member.requireActive().memberId(), conversationId, request);
			case CurrentGuest guest ->
				this.guestTurnService.accept(guest.guestId(), clientIp, conversationId, request);
		};
	}

	@Operation(summary = "턴 완료 보고",
			description = "AI 메시지, 결과, 카드, 대화 상태를 한 트랜잭션으로 저장한다. 이미 완료한 턴에 다시 보내면 처음 "
					+ "결과를 돌려준다. FastAPI는 이 응답을 받은 뒤 SSE done을 보낸다.")
	@ApiResponse(responseCode = "200", description = "저장 완료")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND: 없는 턴")
	@ApiResponse(responseCode = "409",
			description = "STATE_VERSION_CONFLICT: baseStateVersion 불일치. TURN_NOT_RUNNING: 이미 실패·중단된 턴")
	@ApiResponse(responseCode = "422",
			description = "VALIDATION_FAILED: state·카드 검사 실패, 카드가 가리키는 결과가 없음, 다른 회원의 결과와 같은 "
					+ "resultId. 재시도하지 않는다.")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN_RESOURCE: 서비스 토큰·턴 토큰 없음·불일치")
	@AllowedCaller(ServiceCaller.AI_WORKER)
	@PostMapping("/turns/{turnId}/complete")
	public TurnCompleteResponse complete(@PathVariable String turnId,
			@Parameter(description = "턴 접수 응답의 turnToken") @RequestHeader(name = TurnTokenService.HEADER,
					required = false) @Nullable String turnToken,
			@Valid @RequestBody TurnCompleteRequest request) {
		this.turnTokenService.requireValid(turnId, turnToken);
		return this.turnService.complete(turnId, request);
	}

	@Operation(summary = "턴 실패 보고",
			description = "턴을 실패로 끝낸다. 이미 보낸 카드와 중단된 답변은 저장하고 대화 상태는 바꾸지 않는다. 쓸 수 없는 "
					+ "결과를 가리키는 카드는 결과 연결만 빼고 저장한다. 이미 끝난 턴이면 아무것도 하지 않고 200으로 응답한다.")
	@ApiResponse(responseCode = "200", description = "처리 완료")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND: 없는 턴")
	@ApiResponse(responseCode = "403", description = "FORBIDDEN_RESOURCE: 서비스 토큰·턴 토큰 없음·불일치")
	@AllowedCaller(ServiceCaller.AI_WORKER)
	@PostMapping("/turns/{turnId}/fail")
	public void fail(@PathVariable String turnId,
			@Parameter(description = "턴 접수 응답의 turnToken") @RequestHeader(name = TurnTokenService.HEADER,
					required = false) @Nullable String turnToken,
			@Valid @RequestBody TurnFailRequest request) {
		this.turnTokenService.requireValid(turnId, turnToken);
		this.turnService.fail(turnId, request);
	}

}
