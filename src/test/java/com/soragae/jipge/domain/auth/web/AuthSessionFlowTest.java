package com.soragae.jipge.domain.auth.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.soragae.jipge.domain.auth.service.AuthSessionService;
import com.soragae.jipge.domain.auth.token.RefreshTokenService;
import com.soragae.jipge.domain.auth.token.SessionClaims;
import com.soragae.jipge.domain.auth.token.SessionSigningKey;
import com.soragae.jipge.domain.auth.token.SessionTokenService;
import com.soragae.jipge.domain.member.entity.Member;
import com.soragae.jipge.domain.member.entity.MemberRole;
import com.soragae.jipge.domain.member.entity.MemberStatus;
import com.soragae.jipge.domain.member.repository.MemberRepository;

import jakarta.servlet.http.Cookie;

/**
 * 로그인 상태 재발급·로그아웃과 JWK Set 공개를 실제 필터 체인으로 검증한다(jipge-infra DB·Valkey 필요).
 *
 * <p>로그인 콜백은 구글과 통신해야 하므로, 콜백 성공 처리가 호출하는 {@link AuthSessionService#start}로 로그인 상태를
 * 만든 뒤 시작한다. 테스트는 기본 프로필(HTTPS 쿠키: {@code __Host-session}, {@code __Secure-refresh})로 실행된다.
 * 만든 회원은 테스트가 끝나면 지운다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AuthSessionFlowTest {

	private static final String SESSION_COOKIE = "__Host-session";

	private static final String REFRESH_COOKIE = "__Secure-refresh";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private AuthSessionService authSessionService;

	@Autowired
	private SessionTokenService sessionTokenService;

	@Autowired
	private SessionSigningKey signingKey;

	@Autowired
	private RefreshTokenService refreshTokenService;

	@Autowired
	private MemberRepository memberRepository;

	private final List<Long> createdMemberIds = new ArrayList<>();

	private final List<String> issuedRefreshTokens = new ArrayList<>();

	/** 만든 회원과, 폐기되지 않고 남은 리프레시 토큰(Valkey에 14일 보관)을 지운다. */
	@AfterEach
	void cleanUp() {
		issuedRefreshTokens.forEach(refreshTokenService::revoke);
		memberRepository.deleteAllById(createdMemberIds);
	}

	@Test
	void 리프레시_쿠키로_세션을_재발급하고_리프레시_토큰을_회전한다() throws Exception {
		// given
		long memberId = createMember();
		MockHttpServletResponse login = startSession(memberId);

		// when
		MvcResult result = refresh(post("/api/v1/auth/refresh").cookie(login.getCookie(REFRESH_COOKIE)))
			.andExpect(status().isNoContent())
			.andReturn();

		// then
		Cookie session = result.getResponse().getCookie(SESSION_COOKIE);
		Cookie refresh = result.getResponse().getCookie(REFRESH_COOKIE);
		assertThat(sessionTokenService.verify(Objects.requireNonNull(session).getValue())).hasValueSatisfying(
				(claims) -> assertThat(claims.memberId()).isEqualTo(memberId));
		assertThat(Objects.requireNonNull(refresh).getValue())
			.isNotEqualTo(Objects.requireNonNull(login.getCookie(REFRESH_COOKIE)).getValue());
		// 쿠키는 토큰과 함께 만료된다(세션 30분, 리프레시 14일)
		assertThat(session.getMaxAge()).isEqualTo(1800);
		assertThat(refresh.getMaxAge()).isEqualTo(1209600);
	}

	@Test
	void 재발급한_세션에는_회원의_현재_가입_단계를_담는다() throws Exception {
		// given: PENDING으로 로그인한 뒤 약관 동의로 ACTIVE가 되었다
		long memberId = createMember();
		MockHttpServletResponse login = startSession(memberId);
		Member member = memberRepository.findById(memberId).orElseThrow();
		member.activate();
		memberRepository.save(member);

		// when
		MvcResult result = refresh(post("/api/v1/auth/refresh").cookie(login.getCookie(REFRESH_COOKIE)))
			.andExpect(status().isNoContent())
			.andReturn();

		// then
		assertThat(verifySession(result.getResponse()).status()).isEqualTo(MemberStatus.ACTIVE);
	}

	@Test
	void 동시에_재발급하면_늦은_요청에는_세션만_새로_발급한다() throws Exception {
		// given: 두 탭이 같은 리프레시 쿠키로 거의 동시에 재발급한다
		long memberId = createMember();
		Cookie refresh = startSession(memberId).getCookie(REFRESH_COOKIE);
		refresh(post("/api/v1/auth/refresh").cookie(refresh)).andExpect(status().isNoContent());

		// when
		MvcResult late = refresh(post("/api/v1/auth/refresh").cookie(refresh))
			.andExpect(status().isNoContent())
			.andReturn();

		// then: 먼저 받은 새 리프레시 쿠키를 덮어쓰지 않는다
		assertThat(late.getResponse().getCookie(SESSION_COOKIE)).isNotNull();
		assertThat(late.getResponse().getCookie(REFRESH_COOKIE)).isNull();
	}

	@Test
	void 리프레시_쿠키가_없거나_유효하지_않으면_세션_만료로_응답하고_쿠키를_지운다() throws Exception {
		// when
		MvcResult missing = refresh(post("/api/v1/auth/refresh"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("SESSION_EXPIRED"))
			.andReturn();
		MvcResult unknown = mockMvc
			.perform(post("/api/v1/auth/refresh").cookie(new Cookie(REFRESH_COOKIE, "unknown-token")))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("SESSION_EXPIRED"))
			.andReturn();

		// then
		assertCookiesCleared(missing.getResponse());
		assertCookiesCleared(unknown.getResponse());
	}

	@Test
	void 탈퇴한_회원의_리프레시_토큰은_거부한다() throws Exception {
		// given
		long memberId = createMember();
		Cookie refresh = startSession(memberId).getCookie(REFRESH_COOKIE);
		memberRepository.deleteById(memberId);

		// when, then
		refresh(post("/api/v1/auth/refresh").cookie(refresh))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
	}

	@Test
	void 로그아웃하면_세션을_차단하고_리프레시_토큰을_폐기하고_쿠키를_지운다() throws Exception {
		// given
		long memberId = createMember();
		MockHttpServletResponse login = startSession(memberId);
		Cookie session = login.getCookie(SESSION_COOKIE);
		Cookie refresh = login.getCookie(REFRESH_COOKIE);

		// when
		MvcResult result = mockMvc.perform(post("/api/v1/auth/logout").cookie(session, refresh))
			.andExpect(status().isNoContent())
			.andReturn();

		// then
		assertCookiesCleared(result.getResponse());
		assertThat(sessionTokenService.verify(Objects.requireNonNull(session).getValue())).isEmpty();
		refresh(post("/api/v1/auth/refresh").cookie(refresh)).andExpect(status().isUnauthorized());
	}

	@Test
	void 쿠키가_없어도_로그아웃은_성공한다() throws Exception {
		// when
		MvcResult result = mockMvc.perform(post("/api/v1/auth/logout")).andExpect(status().isNoContent()).andReturn();

		// then
		assertCookiesCleared(result.getResponse());
	}

	@Test
	void 세션_JWT_검증용_공개키를_JWK_Set으로_제공한다() throws Exception {
		mockMvc.perform(get("/internal/v1/jwks"))
			.andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "max-age=600, public"))
			.andExpect(jsonPath("$.keys[0].kid").value(signingKey.keyId()))
			.andExpect(jsonPath("$.keys[0].kty").value("RSA"))
			.andExpect(jsonPath("$.keys[0].alg").value("RS256"))
			.andExpect(jsonPath("$.keys[0].d").doesNotExist());
	}

	/** 재발급 요청을 보내고, 응답으로 받은 새 리프레시 토큰을 정리 대상으로 기억한다. */
	private ResultActions refresh(MockHttpServletRequestBuilder request) throws Exception {
		ResultActions actions = mockMvc.perform(request);
		Cookie refresh = actions.andReturn().getResponse().getCookie(REFRESH_COOKIE);
		if (refresh != null && !refresh.getValue().isEmpty()) {
			issuedRefreshTokens.add(refresh.getValue());
		}
		return actions;
	}

	private long createMember() {
		long memberId = Objects.requireNonNull(memberRepository.save(Member.createPending()).getId());
		createdMemberIds.add(memberId);
		return memberId;
	}

	private MockHttpServletResponse startSession(long memberId) {
		MockHttpServletResponse response = new MockHttpServletResponse();
		authSessionService.start(response, memberId, MemberRole.USER, MemberStatus.PENDING);
		issuedRefreshTokens.add(Objects.requireNonNull(response.getCookie(REFRESH_COOKIE)).getValue());
		return response;
	}

	private SessionClaims verifySession(MockHttpServletResponse response) {
		Cookie session = Objects.requireNonNull(response.getCookie(SESSION_COOKIE));
		return sessionTokenService.verify(session.getValue()).orElseThrow();
	}

	private static void assertCookiesCleared(MockHttpServletResponse response) {
		assertThat(response.getHeaders(HttpHeaders.SET_COOKIE)).satisfiesExactlyInAnyOrder(
				(cookie) -> assertThat(cookie).startsWith(SESSION_COOKIE + "=;").contains("Max-Age=0"),
				(cookie) -> assertThat(cookie).startsWith(REFRESH_COOKIE + "=;").contains("Max-Age=0"));
	}

}
