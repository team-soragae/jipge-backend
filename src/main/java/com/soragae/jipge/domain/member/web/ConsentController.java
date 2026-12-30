package com.soragae.jipge.domain.member.web;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.soragae.jipge.domain.auth.service.AuthSessionService;
import com.soragae.jipge.domain.auth.web.CurrentMember;
import com.soragae.jipge.domain.member.dto.ConsentRequest;
import com.soragae.jipge.domain.member.dto.ConsentResponse;
import com.soragae.jipge.domain.member.exception.MemberErrorCode;
import com.soragae.jipge.domain.member.service.ConsentService;
import com.soragae.jipge.domain.member.service.ConsentService.Outcome;
import com.soragae.jipge.global.exception.BusinessException;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

/**
 * 약관 동의 API(API 명세 "인증·회원"). 가입 전(PENDING) 회원도 호출할 수 있다.
 *
 * <p>동의 결과에 따라 로그인 상태를 함께 바꾼다. 가입을 마치면 세션 JWT에 담긴 가입 단계가 옛 값이 되므로 새 JWT를
 * 쿠키로 다시 발급하고, 가입을 취소하면 로그인 상태를 끝낸다.
 */
@Tag(name = "회원")
@RestController
public class ConsentController {

	private final ConsentService consentService;

	private final AuthSessionService authSessionService;

	public ConsentController(ConsentService consentService, AuthSessionService authSessionService) {
		this.consentService = consentService;
		this.authSessionService = authSessionService;
	}

	@Operation(summary = "약관 동의",
			description = "필수 약관 3개(이용약관, 개인정보 수집·이용, 만 14세 이상 확인)에 모두 동의하면 가입이 완료되고(ACTIVE) "
					+ "세션 쿠키를 새로 발급한다. 일부만 동의하면 동의한 것만 기록하고 PENDING으로 남는다. "
					+ "가입 전 회원이 만 14세 이상 확인에 agreed=false를 보내면 가입을 취소하고 회원을 삭제한다. "
					+ "민감정보 동의(SENSITIVE, 선택)는 소득·자산을 처음 저장하기 전에 보낸다.")
	@ApiResponse(responseCode = "200", description = "동의를 반영한 가입 단계")
	@ApiResponse(responseCode = "401", description = "LOGIN_REQUIRED, SESSION_EXPIRED")
	@ApiResponse(responseCode = "403", description = "UNDER_14: 만 14세 이상 확인 미동의. 회원을 삭제하고 인증 쿠키를 지운다.")
	@ApiResponse(responseCode = "422", description = "VALIDATION_FAILED: 요청 형식 오류, 시행 중인 약관이 아닌 termsId, 중복된 termsId")
	@PostMapping("/api/v1/me/consents")
	public ConsentResponse agree(@Parameter(hidden = true) CurrentMember member,
			@Valid @RequestBody ConsentRequest request, HttpServletResponse response) {
		Outcome outcome = this.consentService.agree(member.memberId(), request.agreements());
		if (outcome == Outcome.SIGNUP_CANCELED) {
			this.authSessionService.endAll(response, member.memberId());
			throw new BusinessException(MemberErrorCode.UNDER_14);
		}
		if (outcome == Outcome.ACTIVATED) {
			this.authSessionService.reissue(response, member.memberId(), member.sessionId());
		}
		return new ConsentResponse(outcome.memberStatus());
	}

	@Operation(summary = "선택 동의 철회",
			description = "민감정보(소득·자산) 동의를 철회하고 저장한 소득·자산을 지운다. 이미 철회했어도 204다.")
	@ApiResponse(responseCode = "204", description = "철회 완료")
	@ApiResponse(responseCode = "401", description = "LOGIN_REQUIRED, SESSION_EXPIRED")
	@ApiResponse(responseCode = "403", description = "TERMS_REQUIRED: 약관 동의 전 회원")
	@ApiResponse(responseCode = "404", description = "NOT_FOUND: 없는 약관")
	@ApiResponse(responseCode = "422", description = "VALIDATION_FAILED: 필수 약관. 필수 동의는 탈퇴로만 거둘 수 있다.")
	@DeleteMapping("/api/v1/me/consents/{termsId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void revoke(@Parameter(hidden = true) CurrentMember member, @PathVariable long termsId) {
		this.consentService.revoke(member.requireActive().memberId(), termsId);
	}

}
