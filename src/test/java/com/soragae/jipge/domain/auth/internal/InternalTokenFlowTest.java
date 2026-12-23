package com.soragae.jipge.domain.auth.internal;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.soragae.jipge.domain.auth.service.AuthSessionService;
import com.soragae.jipge.domain.auth.token.DeviceSessionStore;
import com.soragae.jipge.domain.auth.token.TurnTokenService;
import com.soragae.jipge.domain.member.dto.LoginMember;
import com.soragae.jipge.domain.member.dto.SocialAccount;
import com.soragae.jipge.domain.member.entity.AuthProvider;
import com.soragae.jipge.domain.member.entity.Member;
import com.soragae.jipge.domain.member.entity.MemberStatus;
import com.soragae.jipge.domain.member.repository.MemberRepository;
import com.soragae.jipge.domain.member.service.MemberRegistrationService;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 내부 API 토큰 검사를 켠 상태에서 턴 접수·완료·실패 보고를 실제 필터 체인으로 검증한다(jipge-infra DB·Valkey 필요).
 */
@SpringBootTest(properties = { "jipge.internal-api.enforced=true",
		"jipge.internal-api.ai-api-token=" + InternalTokenFlowTest.API_TOKEN,
		"jipge.internal-api.ai-worker-token=" + InternalTokenFlowTest.WORKER_TOKEN })
@AutoConfigureMockMvc
class InternalTokenFlowTest {

	static final String API_TOKEN = "test-ai-api-token-0123456789abcdef";

	static final String WORKER_TOKEN = "test-ai-worker-token-0123456789abc";

	private static final String FAIL_BODY = "{\"code\":\"AI_FAILED\",\"retryable\":true}";

	private static final String COMPLETE_BODY = """
			{"assistantMessage":"답변","components":[],"results":[],"supersedes":[],"baseStateVersion":0,
			 "state":{"conditions":{},"shownResults":[],"pendingQuestion":null,"summary":null,"profileSaveAsked":[]}}""";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JsonMapper jsonMapper;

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
	void 알맞은_토큰으로_턴을_접수하고_완료한다() throws Exception {
		// given
		String jwt = loginActiveMember();
		String conversationId = createConversation(jwt);

		// when & then
		JsonNode turn = accepted(accept(conversationId, jwt, API_TOKEN));
		report(turn, "complete", COMPLETE_BODY, WORKER_TOKEN, turn.get("turnToken").asString())
			.andExpect(status().isOk());
	}

	@Test
	void 서비스_토큰이_없거나_다른_서비스의_토큰이면_턴을_접수하지_않는다() throws Exception {
		// given
		String jwt = loginActiveMember();
		String conversationId = createConversation(jwt);

		// when & then
		expectForbidden(accept(conversationId, jwt, null));
		expectForbidden(accept(conversationId, jwt, "wrong"));
		expectForbidden(accept(conversationId, jwt, WORKER_TOKEN));
	}

	@Test
	void 완료_보고는_작업자_토큰과_그_턴의_토큰이_모두_있어야_한다() throws Exception {
		// given
		String jwt = loginActiveMember();
		JsonNode turn = accepted(accept(createConversation(jwt), jwt, API_TOKEN));
		JsonNode otherTurn = accepted(accept(createConversation(jwt), jwt, API_TOKEN));
		String turnToken = turn.get("turnToken").asString();

		// when & then
		expectForbidden(report(turn, "complete", COMPLETE_BODY, null, turnToken));
		expectForbidden(report(turn, "complete", COMPLETE_BODY, API_TOKEN, turnToken));
		expectForbidden(report(turn, "complete", COMPLETE_BODY, WORKER_TOKEN, null));
		expectForbidden(report(turn, "complete", COMPLETE_BODY, WORKER_TOKEN, otherTurn.get("turnToken").asString()));
		// 같은 키로 서명한 세션 JWT도 턴 토큰으로 쓸 수 없다
		expectForbidden(report(turn, "complete", COMPLETE_BODY, WORKER_TOKEN, jwt));
		// 거부된 보고는 턴을 바꾸지 않으므로 올바른 보고는 여전히 저장된다
		report(turn, "complete", COMPLETE_BODY, WORKER_TOKEN, turnToken).andExpect(status().isOk());
	}

	@Test
	void 실패_보고도_턴_토큰을_검사한다() throws Exception {
		// given
		String jwt = loginActiveMember();
		JsonNode turn = accepted(accept(createConversation(jwt), jwt, API_TOKEN));

		// when & then
		expectForbidden(report(turn, "fail", FAIL_BODY, WORKER_TOKEN, null));
		report(turn, "fail", FAIL_BODY, WORKER_TOKEN, turn.get("turnToken").asString()).andExpect(status().isOk());
	}

	@Test
	void 실행_완료_보고는_작업자_토큰이_필요하다() throws Exception {
		// 토큰을 본문보다 먼저 검사하므로 본문이 잘못돼도 403이다
		expectForbidden(mockMvc.perform(json(post("/internal/v1/runs/complete"), "{}")));
		mockMvc
			.perform(json(post("/internal/v1/runs/complete"), "{}").header(ServiceTokenInterceptor.HEADER, WORKER_TOKEN))
			.andExpect(status().isUnprocessableContent());
	}

	@Test
	void 프로필_조회는_API_서버_토큰이_필요하다() throws Exception {
		loginActiveMember();
		String path = "/internal/v1/members/" + createdMemberIds.getLast() + "/profile";

		expectForbidden(mockMvc.perform(get(path)));
		expectForbidden(mockMvc.perform(get(path).header(ServiceTokenInterceptor.HEADER, WORKER_TOKEN)));
		mockMvc.perform(get(path).header(ServiceTokenInterceptor.HEADER, API_TOKEN)).andExpect(status().isOk());
	}

	@Test
	void JWK_Set은_토큰_없이_조회한다() throws Exception {
		mockMvc.perform(get("/internal/v1/jwks")).andExpect(status().isOk());
	}

	private static void expectForbidden(ResultActions actions) throws Exception {
		actions.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN_RESOURCE"));
	}

	private ResultActions accept(String conversationId, String jwt, @Nullable String serviceToken) throws Exception {
		MockHttpServletRequestBuilder request = json(post("/internal/v1/conversations/{id}/turns", conversationId),
				"{\"clientMessageId\":\"cm-1\",\"input\":{\"type\":\"message\",\"text\":\"질문\"}}")
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt);
		return mockMvc.perform(withHeader(request, ServiceTokenInterceptor.HEADER, serviceToken));
	}

	private ResultActions report(JsonNode turn, String action, String body, @Nullable String serviceToken,
			@Nullable String turnToken) throws Exception {
		MockHttpServletRequestBuilder request = json(
				post("/internal/v1/turns/{id}/" + action, turn.get("turnId").asString()), body);
		withHeader(request, ServiceTokenInterceptor.HEADER, serviceToken);
		return mockMvc.perform(withHeader(request, TurnTokenService.HEADER, turnToken));
	}

	private static MockHttpServletRequestBuilder withHeader(MockHttpServletRequestBuilder request, String name,
			@Nullable String value) {
		return (value == null) ? request : request.header(name, value);
	}

	private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
		return request.contentType(MediaType.APPLICATION_JSON).content(body);
	}

	private JsonNode accepted(ResultActions actions) throws Exception {
		return jsonMapper
			.readTree(actions.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
	}

	private String createConversation(String jwt) throws Exception {
		return accepted(mockMvc
			.perform(post("/api/v1/conversations").cookie(new jakarta.servlet.http.Cookie("__Host-session", jwt))))
			.get("conversationId")
			.asString();
	}

	/** 합성 계정으로 로그인하고 세션 JWT를 돌려준다. */
	private String loginActiveMember() {
		LoginMember registered = memberRegistrationService.register(new SocialAccount(AuthProvider.GOOGLE,
				"internal-token-test-" + UUID.randomUUID(), "집게 테스트", null, null));
		createdMemberIds.add(registered.memberId());
		Member member = memberRepository.findById(registered.memberId()).orElseThrow();
		member.activate();
		memberRepository.save(member);
		MockHttpServletResponse response = new MockHttpServletResponse();
		authSessionService.start(new MockHttpServletRequest(), response, registered.memberId(), registered.role(),
				MemberStatus.ACTIVE);
		return Objects.requireNonNull(response.getCookie("__Host-session")).getValue();
	}

}
