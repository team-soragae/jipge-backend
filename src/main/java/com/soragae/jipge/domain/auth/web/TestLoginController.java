package com.soragae.jipge.domain.auth.web;

import java.io.IOException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.soragae.jipge.domain.auth.history.LoginHistoryService;
import com.soragae.jipge.domain.auth.history.LoginResult;
import com.soragae.jipge.domain.auth.oauth2.LoginRedirector;
import com.soragae.jipge.domain.auth.oauth2.ReturnPaths;
import com.soragae.jipge.domain.auth.service.AuthSessionService;
import com.soragae.jipge.domain.auth.service.GuestLoginMigrator;
import com.soragae.jipge.domain.member.dto.LoginMember;
import com.soragae.jipge.domain.member.service.TestMemberService;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 점검용 테스트 로그인. <b>local 프로필에서만</b> 등록되며, 운영(prod)에서는 이 경로가 없어 404로 응답한다.
 *
 * <p>구글 로그인 콜백과 같은 방식으로 세션 JWT·리프레시 쿠키를 발급하고 비회원 대화 이전과 로그인 기록까지 마친 뒤
 * 프론트엔드 메인 화면으로 보낸다. 구글 개발 키가
 * 없어도 브라우저 주소창에 {@code /api/v1/auth/test-login}을 입력하면 회원으로 로그인된다. API 명세에 없는 개발 전용
 * 경로이며(M1 얇은 연결 점검용, #42), 약관 동의 절차 없이 ACTIVE 회원으로 로그인된다.
 */
@Tag(name = "인증")
@RestController
@Profile("local")
public class TestLoginController {

	private static final Logger log = LoggerFactory.getLogger(TestLoginController.class);

	private final TestMemberService testMemberService;

	private final AuthSessionService authSessionService;

	private final GuestLoginMigrator guestLoginMigrator;

	private final LoginHistoryService loginHistoryService;

	private final LoginRedirector loginRedirector;

	public TestLoginController(TestMemberService testMemberService, AuthSessionService authSessionService,
			GuestLoginMigrator guestLoginMigrator, LoginHistoryService loginHistoryService,
			LoginRedirector loginRedirector) {
		this.testMemberService = testMemberService;
		this.authSessionService = authSessionService;
		this.guestLoginMigrator = guestLoginMigrator;
		this.loginHistoryService = loginHistoryService;
		this.loginRedirector = loginRedirector;
	}

	@Operation(summary = "테스트 로그인(로컬 전용)",
			description = "테스트 회원으로 로그인하고 프론트엔드 메인 화면으로 이동한다. local 프로필에서만 제공한다.")
	@ApiResponse(responseCode = "302", description = "세션·리프레시 쿠키 발급 후 프론트엔드로 이동")
	@ApiResponse(responseCode = "422", description = "VALIDATION_FAILED: 테스트 회원 번호가 1~99가 아님")
	@GetMapping("/api/v1/auth/test-login")
	public void testLogin(
			@Parameter(description = "테스트 회원 번호(1~99). 번호마다 다른 회원이다.") @RequestParam(
					defaultValue = "1") int account,
			HttpServletRequest request, HttpServletResponse response) throws IOException {
		if (account < TestMemberService.MIN_ACCOUNT || account > TestMemberService.MAX_ACCOUNT) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
		LoginMember member = this.testMemberService.getOrCreate(account);
		this.authSessionService.start(request, response, member.memberId(), member.role(), member.status());
		this.guestLoginMigrator.moveConversation(request, member.memberId(), ReturnPaths.DEFAULT_PATH);
		// 테스트 회원은 구글 계정으로 가입시킨다(TestMemberService)
		this.loginHistoryService.record(request, "google", member.memberId(), LoginResult.SUCCESS);
		log.info("Test login: memberId={}, account={}, newlyRegistered={}", member.memberId(), account,
				member.newlyRegistered());
		this.loginRedirector.redirect(request, response, ReturnPaths.DEFAULT_PATH);
	}

}
