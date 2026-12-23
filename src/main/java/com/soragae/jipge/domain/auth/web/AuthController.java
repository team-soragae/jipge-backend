package com.soragae.jipge.domain.auth.web;

import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.soragae.jipge.domain.auth.service.AuthSessionService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 로그인 상태 연장·종료 API(API 명세 "인증·회원"). 토큰은 모두 쿠키로 주고받으므로 요청·응답 본문이 없다.
 */
@Tag(name = "인증")
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

	private final AuthSessionService authSessionService;

	public AuthController(AuthSessionService authSessionService) {
		this.authSessionService = authSessionService;
	}

	@Operation(summary = "CSRF 토큰 발급",
			description = "XSRF-TOKEN 쿠키를 발급한다. POST·PUT·PATCH·DELETE 요청은 이 쿠키 값을 X-CSRF-Token 헤더로 보낸다. "
					+ "이미 쿠키가 있으면 그대로 쓴다. 화면을 처음 열 때와 403 CSRF_INVALID를 받았을 때 호출한다.")
	@ApiResponse(responseCode = "204", description = "CSRF 토큰 쿠키 발급")
	@GetMapping("/csrf")
	public ResponseEntity<Void> csrf(@Parameter(hidden = true) CsrfToken csrfToken) {
		// 토큰은 값을 읽을 때 만들어져 쿠키에 저장된다.
		csrfToken.getToken();
		return ResponseEntity.noContent().build();
	}

	@Operation(summary = "세션 재발급",
			description = "리프레시 쿠키로 세션 JWT 쿠키를 다시 발급하고 리프레시 쿠키를 회전한다. "
					+ "세션 JWT가 만료되어 API가 401 SESSION_EXPIRED를 돌려주면 호출한다.")
	@ApiResponse(responseCode = "204", description = "새 세션·리프레시 쿠키 발급")
	@ApiResponse(responseCode = "401",
			description = "SESSION_EXPIRED: 리프레시 쿠키가 없거나, 만료·폐기되었거나, 재사용이 감지됨. 인증 쿠키를 지운다.")
	@PostMapping("/refresh")
	public ResponseEntity<Void> refresh(HttpServletRequest request, HttpServletResponse response) {
		this.authSessionService.refresh(request, response);
		return ResponseEntity.noContent().build();
	}

	@Operation(summary = "로그아웃", description = "인증 쿠키를 지우고 기기 세션을 삭제한다(그 세션의 세션 JWT·리프레시 토큰이 즉시 무효). "
			+ "이미 로그아웃했거나 세션이 만료되었어도 204로 응답한다.")
	@ApiResponse(responseCode = "204", description = "로그아웃 완료")
	@PostMapping("/logout")
	public ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response) {
		this.authSessionService.logout(request, response);
		return ResponseEntity.noContent().build();
	}

}
