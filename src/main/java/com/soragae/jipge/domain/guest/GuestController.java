package com.soragae.jipge.domain.guest;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.soragae.jipge.domain.auth.web.AuthCookies;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 비회원 세션 API(API 명세 "인증·회원"). 비회원 ID는 쿠키로만 주고받고 응답 본문에는 넣지 않는다.
 */
@Tag(name = "비회원")
@RestController
@RequestMapping("/api/v1/guest")
public class GuestController {

	private final GuestSessionService guestSessionService;

	private final AuthCookies authCookies;

	private final GuestProperties properties;

	public GuestController(GuestSessionService guestSessionService, AuthCookies authCookies,
			GuestProperties properties) {
		this.guestSessionService = guestSessionService;
		this.authCookies = authCookies;
		this.properties = properties;
	}

	@Operation(summary = "비회원 세션 시작", description = "비회원 쿠키를 발급한다. 유효한 세션이 이미 있으면 그대로 돌려주고 "
			+ "만료 시각도 늘리지 않는다. 비회원은 처음 질문하기 전에 호출한다.")
	@ApiResponse(responseCode = "201", description = "비회원 세션(이미 있던 세션 포함)")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public GuestResponse start(HttpServletRequest request, HttpServletResponse response) {
		GuestSession session = this.guestSessionService.find(this.authCookies.readGuest(request).orElse(null))
			.orElseGet(() -> {
				GuestSession created = this.guestSessionService.create();
				this.authCookies.writeGuest(response, created.guestId(), this.properties.sessionTtl());
				return created;
			});
		return toResponse(session);
	}

	@Operation(summary = "비회원 남은 질문 수", description = "세션에서 할 수 있는 질문 수와 사용한 수를 조회한다.")
	@ApiResponse(responseCode = "200", description = "비회원 세션")
	@ApiResponse(responseCode = "401", description = "LOGIN_REQUIRED: 비회원 쿠키 없음")
	@ApiResponse(responseCode = "410", description = "GUEST_EXPIRED: 비회원 세션 만료")
	@GetMapping
	public GuestResponse get(HttpServletRequest request) {
		String guestId = this.authCookies.readGuest(request)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.LOGIN_REQUIRED));
		return toResponse(this.guestSessionService.require(guestId));
	}

	private GuestResponse toResponse(GuestSession session) {
		return new GuestResponse(this.guestSessionService.questionLimit(), session.questionsUsed(),
				session.expiresAt());
	}

}
