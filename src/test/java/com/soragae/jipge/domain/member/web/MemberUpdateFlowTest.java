package com.soragae.jipge.domain.member.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.soragae.jipge.domain.auth.service.AuthSessionService;
import com.soragae.jipge.domain.auth.token.DeviceSessionStore;
import com.soragae.jipge.domain.member.dto.ConsentRequest.Agreement;
import com.soragae.jipge.domain.member.dto.SocialAccount;
import com.soragae.jipge.domain.member.entity.AuthProvider;
import com.soragae.jipge.domain.member.entity.Member;
import com.soragae.jipge.domain.member.repository.MemberRepository;
import com.soragae.jipge.domain.member.service.ConsentService;
import com.soragae.jipge.domain.member.service.MemberRegistrationService;

import jakarta.servlet.http.Cookie;
import tools.jackson.databind.json.JsonMapper;

/**
 * 닉네임 수정과 온보딩 완료 기록을 실제 필터 체인과 DB로 검증한다(REQ-005. jipge-infra DB·Valkey 필요). 값은 모두 합성
 * 데이터다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class MemberUpdateFlowTest {

	private static final String SESSION_COOKIE = "__Host-session";

	private static final String ME = "/api/v1/me";

	private static final String NICKNAME = "집게 테스트";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JsonMapper jsonMapper;

	@Autowired
	private MemberRegistrationService memberRegistrationService;

	@Autowired
	private ConsentService consentService;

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
	void 온보딩_완료만_보내면_닉네임은_그대로다() throws Exception {
		Cookie session = login(registerActive());

		update(session, Map.of("onboardingCompleted", true)).andExpect(status().isOk());

		expectMe(session, NICKNAME, true);
	}

	@Test
	void 닉네임만_보내면_온보딩_여부는_그대로다() throws Exception {
		Cookie session = login(registerActive());

		update(session, Map.of("nickname", "새 이름")).andExpect(status().isOk());

		expectMe(session, "새 이름", false);
	}

	@Test
	void 닉네임_길이는_이모지도_한_글자로_센다() throws Exception {
		Cookie session = login(registerActive());

		update(session, Map.of("nickname", "🏠".repeat(30))).andExpect(status().isOk());
		expectMe(session, "🏠".repeat(30), false);

		expectNicknameRejected(update(session, Map.of("nickname", "🏠".repeat(31))));
		expectMe(session, "🏠".repeat(30), false);
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "   ", "\n", "\u3000" })
	void 빈_닉네임은_거부하고_함께_보낸_온보딩도_저장하지_않는다(String blank) throws Exception {
		Cookie session = login(registerActive());

		expectNicknameRejected(update(session, Map.of("nickname", blank, "onboardingCompleted", true)));

		expectMe(session, NICKNAME, false);
	}

	@Test
	void 로그인하지_않았거나_약관_동의_전이면_수정할_수_없다() throws Exception {
		Cookie pending = login(register());

		mockMvc.perform(patch(ME).contentType(MediaType.APPLICATION_JSON).content("{\"onboardingCompleted\":true}"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("LOGIN_REQUIRED"));
		update(pending, Map.of("onboardingCompleted", true)).andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("TERMS_REQUIRED"));
		expectMe(pending, NICKNAME, false);
	}

	private ResultActions update(Cookie session, Map<String, Object> body) throws Exception {
		return mockMvc.perform(patch(ME).cookie(session)
			.contentType(MediaType.APPLICATION_JSON)
			.content(jsonMapper.writeValueAsString(body)));
	}

	private void expectMe(Cookie session, String nickname, boolean onboardingCompleted) throws Exception {
		mockMvc.perform(get(ME).cookie(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.nickname").value(nickname))
			.andExpect(jsonPath("$.onboardingCompleted").value(onboardingCompleted));
	}

	private static void expectNicknameRejected(ResultActions response) throws Exception {
		response.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
			.andExpect(jsonPath("$.errors[0].field").value("nickname"));
	}

	/** 약관 동의 전(PENDING) 회원을 만든다. */
	private long register() {
		long memberId = memberRegistrationService.register(new SocialAccount(AuthProvider.GOOGLE,
				"update-test-" + UUID.randomUUID(), NICKNAME, "member@example.com", null)).memberId();
		createdMemberIds.add(memberId);
		return memberId;
	}

	/** 약관에 동의해 가입을 마친 회원을 만든다. */
	private long registerActive() {
		long memberId = register();
		consentService.agree(memberId,
				consentService.getTerms().stream().map((terms) -> new Agreement(terms.id(), true)).toList());
		return memberId;
	}

	private Cookie login(long memberId) {
		Member member = memberRepository.findById(memberId).orElseThrow();
		MockHttpServletResponse response = new MockHttpServletResponse();
		authSessionService.start(new MockHttpServletRequest(), response, memberId, member.getRole(),
				member.getStatus());
		return Objects.requireNonNull(response.getCookie(SESSION_COOKIE));
	}

}
