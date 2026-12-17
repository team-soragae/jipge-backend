package com.soragae.jipge.domain.auth.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.soragae.jipge.domain.auth.service.AuthSessionService;
import com.soragae.jipge.domain.auth.token.DeviceSessionStore;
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
	private DeviceSessionStore deviceSessionStore;

	@Autowired
	private MemberRepository memberRepository;

	private final List<Long> createdMemberIds = new ArrayList<>();

	private final Set<String> createdSessionIds = new HashSet<>();

	/** 만든 회원과, 지워지지 않고 남은 기기 세션·회원별 세션 목록(Valkey에 보관)을 지운다. */
	@AfterEach
	void cleanUp() {
		createdSessionIds.forEach(deviceSessionStore::delete);
		createdMemberIds.forEach(deviceSessionStore::deleteAll);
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

		// then: 같은 기기 세션 안에서 토큰만 바뀐다
		Cookie session = Objects.requireNonNull(result.getResponse().getCookie(SESSION_COOKIE));
		Cookie refresh = Objects.requireNonNull(result.getResponse().getCookie(REFRESH_COOKIE));
		SessionClaims claims = sessionTokenService.verify(session.getValue()).orElseThrow();
		assertThat(claims.memberId()).isEqualTo(memberId);
		assertThat(claims.sessionId()).isEqualTo(sessionIdOf(login.getCookie(REFRESH_COOKIE)));
		assertThat(refresh.getValue()).isNotEqualTo(Objects.requireNonNull(login.getCookie(REFRESH_COOKIE)).getValue());
		// 세션 쿠키도 JWT(30분)가 아니라 기기 세션(14일)만큼 유지한다. 만료된 JWT가 실려야 401로 재발급을 유도할 수 있다
		assertThat(session.getMaxAge()).isEqualTo(1209600);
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
	void 회전된_토큰이_유예_시간_안에_다시_오면_새_토큰을_발급하고_앞서_발급한_토큰도_쓸_수_있다() throws Exception {
		// given: 첫 재발급의 응답을 받지 못했거나, 두 요청이 같은 쿠키로 거의 동시에 재발급한다
		long memberId = createMember();
		Cookie original = startSession(memberId).getCookie(REFRESH_COOKIE);
		Cookie first = refresh(post("/api/v1/auth/refresh").cookie(original)).andExpect(status().isNoContent())
			.andReturn()
			.getResponse()
			.getCookie(REFRESH_COOKIE);

		// when
		MvcResult late = refresh(post("/api/v1/auth/refresh").cookie(original)).andExpect(status().isNoContent())
			.andReturn();

		// then: 늦은 요청도 새 리프레시 토큰을 받고, 어느 응답이 브라우저에 남든 다음 재발급을 할 수 있다
		assertThat(late.getResponse().getCookie(SESSION_COOKIE)).isNotNull();
		assertThat(late.getResponse().getCookie(REFRESH_COOKIE)).isNotNull();
		refresh(post("/api/v1/auth/refresh").cookie(first)).andExpect(status().isNoContent());
	}

	@Test
	void 훔친_토큰이_두_번_넘게_회전된_뒤_원래_사용자가_옛_토큰을_보내면_세션을_지운다() throws Exception {
		// given: 공격자가 원래 토큰으로 두 번 재발급했다
		long memberId = createMember();
		Cookie stolen = startSession(memberId).getCookie(REFRESH_COOKIE);
		Cookie attacker = refreshCookieOf(refresh(post("/api/v1/auth/refresh").cookie(stolen)));
		attacker = refreshCookieOf(refresh(post("/api/v1/auth/refresh").cookie(attacker)));

		// when: 원래 사용자가 가진 옛 토큰으로 재발급한다
		refresh(post("/api/v1/auth/refresh").cookie(stolen)).andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));

		// then: 공격자의 토큰도 더 쓸 수 없다
		assertThat(deviceSessionStore.isActive(sessionIdOf(stolen))).isFalse();
		refresh(post("/api/v1/auth/refresh").cookie(attacker)).andExpect(status().isUnauthorized());
	}

	@Test
	void 리프레시_쿠키가_없거나_유효하지_않으면_세션_만료로_응답하고_쿠키를_지운다() throws Exception {
		// when
		MvcResult missing = refresh(post("/api/v1/auth/refresh"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("SESSION_EXPIRED"))
			.andReturn();
		MvcResult malformed = mockMvc
			.perform(post("/api/v1/auth/refresh").cookie(new Cookie(REFRESH_COOKIE, "unknown-token")))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("SESSION_EXPIRED"))
			.andReturn();
		MvcResult unknown = mockMvc
			.perform(post("/api/v1/auth/refresh")
				.cookie(new Cookie(REFRESH_COOKIE, "A".repeat(22) + "." + "B".repeat(43))))
			.andExpect(status().isUnauthorized())
			.andReturn();

		// then
		assertCookiesCleared(missing.getResponse());
		assertCookiesCleared(malformed.getResponse());
		assertCookiesCleared(unknown.getResponse());
	}

	@Test
	void 탈퇴한_회원의_리프레시_토큰은_거부하고_기기_세션을_지운다() throws Exception {
		// given
		long memberId = createMember();
		Cookie refresh = startSession(memberId).getCookie(REFRESH_COOKIE);
		memberRepository.deleteById(memberId);

		// when, then
		refresh(post("/api/v1/auth/refresh").cookie(refresh))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
		assertThat(deviceSessionStore.isActive(sessionIdOf(refresh))).isFalse();
	}

	@Test
	void 로그아웃하면_기기_세션을_지워_세션_JWT와_리프레시_토큰이_즉시_무효가_된다() throws Exception {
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
	void 세션_쿠키만_있어도_로그아웃하면_기기_세션을_지운다() throws Exception {
		// given
		long memberId = createMember();
		MockHttpServletResponse login = startSession(memberId);

		// when
		mockMvc.perform(post("/api/v1/auth/logout").cookie(login.getCookie(SESSION_COOKIE)))
			.andExpect(status().isNoContent());

		// then
		refresh(post("/api/v1/auth/refresh").cookie(login.getCookie(REFRESH_COOKIE)))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void 같은_브라우저에서_다시_로그인하면_이전_세션을_지운다() throws Exception {
		// given: A로 로그인한 브라우저에서 로그아웃하지 않고 B로 로그인한다
		long memberA = createMember();
		long memberB = createMember();
		MockHttpServletResponse loginA = startSession(memberA);
		MockHttpServletRequest callback = new MockHttpServletRequest();
		callback.setCookies(loginA.getCookie(SESSION_COOKIE), loginA.getCookie(REFRESH_COOKIE));

		// when
		MockHttpServletResponse loginB = startSession(callback, memberB);

		// then: A의 세션은 지워지고 B의 세션만 남는다
		assertThat(sessionTokenService.verify(Objects.requireNonNull(loginA.getCookie(SESSION_COOKIE)).getValue()))
			.isEmpty();
		refresh(post("/api/v1/auth/refresh").cookie(loginA.getCookie(REFRESH_COOKIE)))
			.andExpect(status().isUnauthorized());
		assertThat(verifySession(loginB).memberId()).isEqualTo(memberB);
	}

	@Test
	void 쿠키가_없어도_로그아웃은_성공한다() throws Exception {
		// when
		MvcResult result = mockMvc.perform(post("/api/v1/auth/logout")).andExpect(status().isNoContent()).andReturn();

		// then
		assertCookiesCleared(result.getResponse());
	}

	@Test
	void 회원당_세션이_5개를_넘으면_가장_오래된_세션을_지운다() throws Exception {
		// given: 서로 다른 기기 5대에서 로그인했다
		long memberId = createMember();
		List<MockHttpServletResponse> logins = new ArrayList<>();
		for (int i = 0; i < 5; i++) {
			logins.add(startSession(memberId));
		}

		// when: 6번째 기기에서 로그인한다
		MockHttpServletResponse sixth = startSession(memberId);

		// then
		refresh(post("/api/v1/auth/refresh").cookie(logins.get(0).getCookie(REFRESH_COOKIE)))
			.andExpect(status().isUnauthorized());
		refresh(post("/api/v1/auth/refresh").cookie(logins.get(1).getCookie(REFRESH_COOKIE)))
			.andExpect(status().isNoContent());
		refresh(post("/api/v1/auth/refresh").cookie(sixth.getCookie(REFRESH_COOKIE))).andExpect(status().isNoContent());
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

	/** 재발급 요청을 보낸다. 재발급은 기존 기기 세션 안에서만 일어나므로 정리할 세션이 늘지 않는다. */
	private ResultActions refresh(MockHttpServletRequestBuilder request) throws Exception {
		return mockMvc.perform(request);
	}

	private static Cookie refreshCookieOf(ResultActions result) throws Exception {
		return Objects.requireNonNull(
				result.andExpect(status().isNoContent()).andReturn().getResponse().getCookie(REFRESH_COOKIE));
	}

	private long createMember() {
		long memberId = Objects.requireNonNull(memberRepository.save(Member.createPending()).getId());
		createdMemberIds.add(memberId);
		return memberId;
	}

	private MockHttpServletResponse startSession(long memberId) {
		return startSession(new MockHttpServletRequest(), memberId);
	}

	/** 로그인 콜백 요청({@code request}, 브라우저에 남은 쿠키 포함)으로 로그인 상태를 만든다. */
	private MockHttpServletResponse startSession(MockHttpServletRequest request, long memberId) {
		MockHttpServletResponse response = new MockHttpServletResponse();
		authSessionService.start(request, response, memberId, MemberRole.USER, MemberStatus.PENDING);
		createdSessionIds.add(sessionIdOf(response.getCookie(REFRESH_COOKIE)));
		return response;
	}

	/** 리프레시 토큰({@code 세션 ID.비밀값})에서 기기 세션 ID를 꺼낸다. */
	private static String sessionIdOf(Cookie refresh) {
		String value = Objects.requireNonNull(refresh).getValue();
		return value.substring(0, value.indexOf('.'));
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
