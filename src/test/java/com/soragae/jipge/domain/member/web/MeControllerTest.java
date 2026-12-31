package com.soragae.jipge.domain.member.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

import com.soragae.jipge.domain.auth.service.AuthSessionService;
import com.soragae.jipge.domain.auth.token.DeviceSessionStore;
import com.soragae.jipge.domain.member.dto.LoginMember;
import com.soragae.jipge.domain.member.dto.SocialAccount;
import com.soragae.jipge.domain.member.entity.AuthProvider;
import com.soragae.jipge.domain.member.repository.MemberRepository;
import com.soragae.jipge.domain.member.service.MemberRegistrationService;

import jakarta.servlet.http.Cookie;

/**
 * 세션 쿠키로 회원을 식별하는 처리와 내 정보 조회를 실제 필터 체인으로 검증한다(jipge-infra DB·Valkey 필요).
 *
 * <p>테스트는 기본 프로필(HTTPS 쿠키: {@code __Host-session})로 실행된다. 만든 회원과 기기 세션은 테스트가 끝나면 지운다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class MeControllerTest {

	private static final String SESSION_COOKIE = "__Host-session";

	private static final String REFRESH_COOKIE = "__Secure-refresh";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private MemberRegistrationService memberRegistrationService;

	@Autowired
	private AuthSessionService authSessionService;

	@Autowired
	private DeviceSessionStore deviceSessionStore;

	@Autowired
	private MemberRepository memberRepository;

	private final List<Long> createdMemberIds = new ArrayList<>();

	@AfterEach
	void cleanUp() {
		createdMemberIds.forEach(deviceSessionStore::deleteAll);
		memberRepository.deleteAllById(createdMemberIds);
	}

	@Test
	void 로그인한_회원의_정보를_돌려준다() throws Exception {
		// given: 처음 로그인해 약관 동의 전(PENDING)인 회원
		LoginMember member = register("집게 테스트");
		MockHttpServletResponse login = startSession(member);

		// when & then
		mockMvc.perform(get("/api/v1/me").cookie(login.getCookie(SESSION_COOKIE)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(member.memberId()))
			.andExpect(jsonPath("$.nickname").value("집게 테스트"))
			.andExpect(jsonPath("$.email").value("member@example.com"))
			.andExpect(jsonPath("$.profileImageUrl").isEmpty())
			.andExpect(jsonPath("$.role").value("USER"))
			.andExpect(jsonPath("$.status").value("PENDING"))
			.andExpect(jsonPath("$.onboardingCompleted").value(false))
			.andExpect(jsonPath("$.reconsentTermsIds").isEmpty())
			.andExpect(jsonPath("$.usage.dailyLimit").value(50))
			.andExpect(jsonPath("$.usage.usedToday").value(0));
	}

	@Test
	void 세션_쿠키가_없으면_비회원이므로_LOGIN_REQUIRED로_응답한다() throws Exception {
		mockMvc.perform(get("/api/v1/me"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("LOGIN_REQUIRED"));
	}

	@Test
	void 세션_쿠키의_JWT가_유효하지_않으면_SESSION_EXPIRED로_응답한다() throws Exception {
		mockMvc.perform(get("/api/v1/me").cookie(new Cookie(SESSION_COOKIE, "not-a-jwt")))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
	}

	@Test
	void 로그아웃한_세션의_JWT는_SESSION_EXPIRED로_응답한다() throws Exception {
		// given
		MockHttpServletResponse login = startSession(register("집게 테스트"));
		mockMvc
			.perform(post("/api/v1/auth/logout").cookie(login.getCookie(SESSION_COOKIE),
					login.getCookie(REFRESH_COOKIE)))
			.andExpect(status().isNoContent());

		// when & then: 서명과 만료 시각은 유효하지만 기기 세션이 지워졌다
		mockMvc.perform(get("/api/v1/me").cookie(login.getCookie(SESSION_COOKIE)))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
	}

	@Test
	void 세션은_남아_있는데_회원이_탈퇴했으면_SESSION_EXPIRED로_응답한다() throws Exception {
		// given
		LoginMember member = register("집게 테스트");
		MockHttpServletResponse login = startSession(member);
		memberRepository.deleteById(member.memberId());

		// when & then
		mockMvc.perform(get("/api/v1/me").cookie(login.getCookie(SESSION_COOKIE)))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
	}

	@Test
	void 테스트_로그인은_local_프로필이_아니면_제공하지_않는다() throws Exception {
		mockMvc.perform(get("/api/v1/auth/test-login")).andExpect(status().isNotFound());
	}

	/** 합성 계정으로 회원을 가입시킨다. 계정 ID는 테스트마다 달라 서로 겹치지 않는다. */
	private LoginMember register(String name) {
		LoginMember member = memberRegistrationService.register(new SocialAccount(AuthProvider.GOOGLE,
				"me-test-" + UUID.randomUUID(), name, "member@example.com", null));
		createdMemberIds.add(member.memberId());
		return member;
	}

	private MockHttpServletResponse startSession(LoginMember member) {
		MockHttpServletResponse response = new MockHttpServletResponse();
		authSessionService.start(new MockHttpServletRequest(), response, member.memberId(), member.role(),
				member.status());
		return response;
	}

}
