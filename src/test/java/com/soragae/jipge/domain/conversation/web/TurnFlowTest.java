package com.soragae.jipge.domain.conversation.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.soragae.jipge.domain.auth.service.AuthSessionService;
import com.soragae.jipge.domain.auth.token.DeviceSessionStore;
import com.soragae.jipge.domain.member.dto.LoginMember;
import com.soragae.jipge.domain.member.dto.SocialAccount;
import com.soragae.jipge.domain.member.entity.AuthProvider;
import com.soragae.jipge.domain.member.entity.Member;
import com.soragae.jipge.domain.member.entity.MemberStatus;
import com.soragae.jipge.domain.member.repository.MemberRepository;
import com.soragae.jipge.domain.member.service.MemberRegistrationService;

import jakarta.servlet.http.Cookie;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 대화 생성 → 턴 접수 → 완료 보고 → 기록 조회의 한 바퀴를 실제 필터 체인과 DB로 검증한다(jipge-infra DB·Valkey 필요).
 *
 * <p>FastAPI가 하는 일(턴 접수·완료·실패 보고)은 테스트가 내부 API를 직접 호출해 대신한다. 값은 모두 합성 데이터이며,
 * 만든 회원을 지우면 대화·턴·메시지·카드·결과가 함께 지워진다(ON DELETE CASCADE).
 */
@SpringBootTest
@AutoConfigureMockMvc
class TurnFlowTest {

	private static final String SESSION_COOKIE = "__Host-session";

	private static final String EMPTY_STATE = """
			{"conditions":{},"shownResults":[],"pendingQuestion":null,"summary":null,"profileSaveAsked":[]}""";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JsonMapper jsonMapper;

	@Autowired
	private JdbcTemplate jdbcTemplate;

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
	void 대화를_만들고_턴을_완료하면_새로고침_후에도_메시지와_카드를_조회할_수_있다() throws Exception {
		// given
		Cookie session = loginActiveMember();
		String conversationId = createConversation(session);

		// when: FastAPI가 턴을 접수하고, 카드와 결과를 담아 완료를 보고한다
		JsonNode turn = accept(session, conversationId, "cm-1", "강남 근처 월세 60만 원 이하로 추천해줘")
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.subject.type").value("MEMBER"))
			.andExpect(jsonPath("$.profile").isEmpty())
			.andExpect(jsonPath("$.stateVersion").value(0))
			.andExpect(jsonPath("$.state.conditions").isMap())
			.andExpect(jsonPath("$.recentMessages").isEmpty())
			.andReturn()
			.getResponse()
			.getContentAsString()
			.transform(jsonMapper::readTree);
		String componentId = newId("cmp_");
		String resultId = newId("res_");
		complete(turn.get("turnId").asString(), completion("조건에 맞는 지역을 찾았어요.", EMPTY_STATE, 0,
				card(componentId, resultId, "[]"), result(resultId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.assistantMessageId").isNotEmpty())
			.andExpect(jsonPath("$.stateVersion").value(0));

		// then: 사용자 메시지, AI 메시지와 카드가 순서대로 저장되어 있다
		mockMvc.perform(get("/api/v1/conversations/{id}/messages", conversationId).cookie(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.hasMore").value(false))
			.andExpect(jsonPath("$.messages.length()").value(2))
			.andExpect(jsonPath("$.messages[0].id").value(turn.get("userMessageId").asString()))
			.andExpect(jsonPath("$.messages[0].seq").value(1))
			.andExpect(jsonPath("$.messages[0].role").value("USER"))
			.andExpect(jsonPath("$.messages[0].content").value("강남 근처 월세 60만 원 이하로 추천해줘"))
			.andExpect(jsonPath("$.messages[0].components").isEmpty())
			.andExpect(jsonPath("$.messages[1].role").value("ASSISTANT"))
			.andExpect(jsonPath("$.messages[1].status").value("COMPLETE"))
			.andExpect(jsonPath("$.messages[1].components[0].componentId").value(componentId))
			.andExpect(jsonPath("$.messages[1].components[0].type").value("RegionRecommendationCard"))
			.andExpect(jsonPath("$.messages[1].components[0].resultId").value(resultId))
			.andExpect(jsonPath("$.messages[1].components[0].props.regions[0].name").value("역삼동"))
			.andExpect(jsonPath("$.messages[1].components[0].fallbackText").value("추천 지역 1곳"))
			.andExpect(jsonPath("$.messages[1].components[0].status").value("ACTIVE"));
	}

	@Test
	void 같은_clientMessageId로_다시_접수하면_새_턴을_만들지_않는다() throws Exception {
		// given
		Cookie session = loginActiveMember();
		String conversationId = createConversation(session);
		String turnId = turnIdOf(
				accept(session, conversationId, "cm-1", "첫 질문").andExpect(jsonPath("$.replayed").value(false)));

		// when & then: 실행 중이어도 같은 요청의 재전송은 같은 턴으로 응답한다
		accept(session, conversationId, "cm-1", "첫 질문").andExpect(status().isCreated())
			.andExpect(jsonPath("$.turnId").value(turnId))
			.andExpect(jsonPath("$.replayed").value(true));
		mockMvc.perform(get("/api/v1/conversations/{id}/messages", conversationId).cookie(session))
			.andExpect(jsonPath("$.messages.length()").value(1));
	}

	@Test
	void 턴이_실행_중이면_다른_턴을_접수하지_않고_끝나면_접수한다() throws Exception {
		// given
		Cookie session = loginActiveMember();
		String conversationId = createConversation(session);
		String turnId = turnIdOf(accept(session, conversationId, "cm-1", "첫 질문"));

		// when & then
		accept(session, conversationId, "cm-2", "두 번째 질문").andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("TURN_IN_PROGRESS"));
		complete(turnId, completion("첫 답변", EMPTY_STATE, 0, null, null)).andExpect(status().isOk());
		accept(session, conversationId, "cm-2", "두 번째 질문").andExpect(status().isCreated())
			// 이전 턴의 질문과 답변을 맥락으로 받는다
			.andExpect(jsonPath("$.recentMessages.length()").value(2))
			.andExpect(jsonPath("$.recentMessages[0].role").value("USER"))
			.andExpect(jsonPath("$.recentMessages[1].content").value("첫 답변"));
	}

	@Test
	void 조건이_바뀐_완료_보고만_조건_버전을_올리고_다시_보내도_한_번만_저장한다() throws Exception {
		// given
		Cookie session = loginActiveMember();
		String conversationId = createConversation(session);
		String turnId = turnIdOf(accept(session, conversationId, "cm-1", "월세 60만 원 이하"));
		String changed = EMPTY_STATE.replace("\"conditions\":{}",
				"\"conditions\":{\"budget\":{\"monthlyRentMaxKrw\":600000}}");

		// when
		String body = completion("조건을 반영했어요.", changed, 0, null, null);
		String messageId = complete(turnId, body).andExpect(status().isOk())
			.andExpect(jsonPath("$.stateVersion").value(1))
			.andReturn()
			.getResponse()
			.getContentAsString()
			.transform(jsonMapper::readTree)
			.get("assistantMessageId")
			.asString();

		// then: 재시도는 처음 결과를 그대로 돌려주고, 다음 턴은 새 조건을 받는다
		complete(turnId, body).andExpect(status().isOk())
			.andExpect(jsonPath("$.assistantMessageId").value(messageId))
			.andExpect(jsonPath("$.stateVersion").value(1));
		accept(session, conversationId, "cm-2", "다음 질문").andExpect(status().isCreated())
			.andExpect(jsonPath("$.stateVersion").value(1))
			.andExpect(jsonPath("$.state.conditions.budget.monthlyRentMaxKrw").value(600000))
			.andExpect(jsonPath("$.recentMessages.length()").value(2));
	}

	@Test
	void 카드_제출값은_소득_자산과_수급_정보를_빼고_저장한다() throws Exception {
		Cookie session = loginActiveMember();

		assertThat(storedPayload(session, """
				{"type":"onboarding","expectedStateVersion":0,"conditions":{"budget":{"monthlyRentMaxKrw":600000},
				 "income":{"householdMonthlyKrw":2512345},"asset":{"generalKrw":31234567},
				 "originHousehold":{"monthlyIncomeKrw":6123456},
				 "benefit":{"basicLivelihoodRecipient":true}}}""")).isEqualTo(jsonMapper.readTree("""
				{"type":"onboarding","expectedStateVersion":0,"conditions":{"budget":{"monthlyRentMaxKrw":600000}}}"""));
		assertThat(storedPayload(session, """
				{"type":"action","name":"conditions.update","expectedStateVersion":0,
				 "payload":{"household":{"size":1},"income":{"householdMonthlyKrw":2512345},"asset":null}}"""))
			.isEqualTo(jsonMapper.readTree("""
					{"type":"action","name":"conditions.update","expectedStateVersion":0,
					 "payload":{"household":{"size":1}}}"""));
		assertThat(storedPayload(session, """
				{"type":"action","name":"policy.whatif","expectedStateVersion":0,"payload":{"baseResultId":"res_1",
				 "whatIf":{"income":{"householdMonthlyKrw":2512345},"household":{"size":2}}}}"""))
			.isEqualTo(jsonMapper.readTree("""
					{"type":"action","name":"policy.whatif","expectedStateVersion":0,
					 "payload":{"baseResultId":"res_1","whatIf":{"household":{"size":2}}}}"""));
	}

	@Test
	void 완료_보고의_조건_버전이나_state_형식이_맞지_않으면_저장하지_않는다() throws Exception {
		// given
		Cookie session = loginActiveMember();
		String conversationId = createConversation(session);
		String turnId = turnIdOf(accept(session, conversationId, "cm-1", "질문"));

		// when & then
		complete(turnId, completion("답변", EMPTY_STATE, 3, null, null)).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("STATE_VERSION_CONFLICT"));
		complete(turnId, completion("답변", "{\"conditions\":{},\"unknownKey\":1}", 0, null, null))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		mockMvc.perform(get("/api/v1/conversations/{id}/messages", conversationId).cookie(session))
			.andExpect(jsonPath("$.messages.length()").value(1));
	}

	@Test
	void 새_카드가_대신하는_이전_카드는_이전_조건_카드가_되고_핀_목록에도_표시된다() throws Exception {
		// given: 첫 턴에서 카드를 받았다
		Cookie session = loginActiveMember();
		String conversationId = createConversation(session);
		String oldCard = newId("cmp_");
		complete(turnIdOf(accept(session, conversationId, "cm-1", "추천해줘")),
				completion("첫 추천", EMPTY_STATE, 0, card(oldCard, null, "[]"), null))
			.andExpect(status().isOk());
		mockMvc
			.perform(post("/api/v1/me/pins").cookie(session)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"componentId\":\"" + oldCard + "\"}"))
			.andExpect(status().isCreated());

		// when: 조건을 바꿔 다시 계산한 카드가 이전 카드를 대신한다
		String newCard = newId("cmp_");
		complete(turnIdOf(accept(session, conversationId, "cm-2", "월세를 낮춰줘")),
				completion("다시 추천", EMPTY_STATE, 0, card(newCard, null, "[\"" + oldCard + "\"]"), null))
			.andExpect(status().isOk());

		// then
		mockMvc.perform(get("/api/v1/conversations/{id}/messages", conversationId).cookie(session))
			.andExpect(jsonPath("$.messages[1].components[0].status").value("SUPERSEDED"))
			.andExpect(jsonPath("$.messages[3].components[0].status").value("ACTIVE"));
		mockMvc.perform(get("/api/v1/me/pins").cookie(session))
			.andExpect(jsonPath("$[0].componentId").value(oldCard))
			.andExpect(jsonPath("$[0].status").value("SUPERSEDED"));
	}

	@Test
	void 완료_보고의_카드가_없는_결과를_가리키면_저장하지_않는다() throws Exception {
		// given
		Cookie session = loginActiveMember();
		String conversationId = createConversation(session);
		String turnId = turnIdOf(accept(session, conversationId, "cm-1", "추천해줘"));

		// when
		complete(turnId, completion("추천", EMPTY_STATE, 0, card(newId("cmp_"), newId("res_"), "[]"), null))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

		// then: 답변도 남지 않고, 턴은 실행 중이라 실패 보고로 끝낼 수 있다
		mockMvc.perform(get("/api/v1/conversations/{id}/messages", conversationId).cookie(session))
			.andExpect(jsonPath("$.messages.length()").value(1));
		fail(turnId, card(newId("cmp_"), newId("res_"), "[]"), "").andExpect(status().isOk());
	}

	@Test
	void 완료_보고의_카드는_이전_턴에서_저장한_본인_결과를_가리킬_수_있다() throws Exception {
		// given
		Cookie session = loginActiveMember();
		String conversationId = createConversation(session);
		String resultId = newId("res_");
		complete(turnIdOf(accept(session, conversationId, "cm-1", "추천해줘")),
				completion("추천", EMPTY_STATE, 0, null, result(resultId)))
			.andExpect(status().isOk());

		// when & then: 같은 결과를 다시 보내도 건너뛰고 카드를 연결한다
		complete(turnIdOf(accept(session, conversationId, "cm-2", "다시 보여줘")),
				completion("다시", EMPTY_STATE, 0, card(newId("cmp_"), resultId, "[]"), result(resultId)))
			.andExpect(status().isOk());
		mockMvc.perform(get("/api/v1/conversations/{id}/messages", conversationId).cookie(session))
			.andExpect(jsonPath("$.messages[3].components[0].resultId").value(resultId));
	}

	@Test
	void 완료_보고에_다른_회원의_결과와_같은_ID가_있으면_저장하지_않는다() throws Exception {
		// given
		Cookie owner = loginActiveMember();
		String resultId = newId("res_");
		complete(turnIdOf(accept(owner, createConversation(owner), "cm-1", "추천해줘")),
				completion("추천", EMPTY_STATE, 0, null, result(resultId)))
			.andExpect(status().isOk());
		Cookie other = loginActiveMember();
		String conversationId = createConversation(other);
		String turnId = turnIdOf(accept(other, conversationId, "cm-1", "추천해줘"));

		// when & then
		complete(turnId, completion("추천", EMPTY_STATE, 0, card(newId("cmp_"), resultId, "[]"), result(resultId)))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		mockMvc.perform(get("/api/v1/conversations/{id}/messages", conversationId).cookie(other))
			.andExpect(jsonPath("$.messages.length()").value(1));
	}

	@Test
	void 실패_보고의_카드가_쓸_수_없는_결과를_가리키면_결과_연결만_빼고_저장한다() throws Exception {
		// given: 하나는 없는 결과, 하나는 다른 회원의 결과를 가리킨다
		Cookie owner = loginActiveMember();
		String othersResult = newId("res_");
		complete(turnIdOf(accept(owner, createConversation(owner), "cm-1", "추천해줘")),
				completion("추천", EMPTY_STATE, 0, null, result(othersResult)))
			.andExpect(status().isOk());
		Cookie session = loginActiveMember();
		String conversationId = createConversation(session);
		String turnId = turnIdOf(accept(session, conversationId, "cm-1", "추천해줘"));

		// when
		fail(turnId, card(newId("cmp_"), newId("res_"), "[]") + "," + card(newId("cmp_"), othersResult, "[]"),
				result(othersResult))
			.andExpect(status().isOk());

		// then
		mockMvc.perform(get("/api/v1/conversations/{id}/messages", conversationId).cookie(session))
			.andExpect(jsonPath("$.messages[1].status").value("PARTIAL"))
			.andExpect(jsonPath("$.messages[1].components.length()").value(2))
			.andExpect(jsonPath("$.messages[1].components[0].resultId").isEmpty())
			.andExpect(jsonPath("$.messages[1].components[0].fallbackText").value("추천 지역 1곳"))
			.andExpect(jsonPath("$.messages[1].components[1].resultId").isEmpty());
	}

	@Test
	void 실패_보고는_중단된_답변을_남기고_늦은_완료_보고는_받지_않는다() throws Exception {
		// given
		Cookie session = loginActiveMember();
		String conversationId = createConversation(session);
		String turnId = turnIdOf(accept(session, conversationId, "cm-1", "질문"));

		// when
		mockMvc
			.perform(post("/internal/v1/turns/{id}/fail", turnId).contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"code":"AI_FAILED","retryable":true,"partialText":"답변을 만들다가","components":[],"trace":{}}"""))
			.andExpect(status().isOk());

		// then
		complete(turnId, completion("늦은 답변", EMPTY_STATE, 0, null, null)).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("TURN_NOT_RUNNING"));
		mockMvc.perform(get("/api/v1/conversations/{id}/messages", conversationId).cookie(session))
			.andExpect(jsonPath("$.messages.length()").value(2))
			.andExpect(jsonPath("$.messages[1].status").value("PARTIAL"))
			.andExpect(jsonPath("$.messages[1].content").value("답변을 만들다가"));
		// 실패한 턴은 실행 제한을 풀어 다음 질문을 받는다
		accept(session, conversationId, "cm-2", "다시 질문").andExpect(status().isCreated());
	}

	@Test
	void 기록은_최신부터_나눠_읽는다() throws Exception {
		// given: 턴 두 개(메시지 4개)
		Cookie session = loginActiveMember();
		String conversationId = createConversation(session);
		complete(turnIdOf(accept(session, conversationId, "cm-1", "질문 1")),
				completion("답변 1", EMPTY_STATE, 0, null, null));
		complete(turnIdOf(accept(session, conversationId, "cm-2", "질문 2")),
				completion("답변 2", EMPTY_STATE, 0, null, null));

		// when & then
		mockMvc.perform(get("/api/v1/conversations/{id}/messages?size=3", conversationId).cookie(session))
			.andExpect(jsonPath("$.hasMore").value(true))
			.andExpect(jsonPath("$.messages.length()").value(3))
			.andExpect(jsonPath("$.messages[0].seq").value(2))
			.andExpect(jsonPath("$.messages[2].content").value("답변 2"));
		mockMvc.perform(get("/api/v1/conversations/{id}/messages?size=3&before=2", conversationId).cookie(session))
			.andExpect(jsonPath("$.hasMore").value(false))
			.andExpect(jsonPath("$.messages.length()").value(1))
			.andExpect(jsonPath("$.messages[0].content").value("질문 1"));
	}

	@Test
	void 다른_회원의_대화에는_턴을_접수하거나_기록을_조회할_수_없다() throws Exception {
		// given
		String conversationId = createConversation(loginActiveMember());
		Cookie other = loginActiveMember();

		// when & then
		accept(other, conversationId, "cm-1", "질문").andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("FORBIDDEN_RESOURCE"));
		mockMvc.perform(get("/api/v1/conversations/{id}/messages", conversationId).cookie(other))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("FORBIDDEN_RESOURCE"));
		mockMvc.perform(get("/api/v1/conversations/{id}/messages", "c_NOTEXISTS").cookie(other))
			.andExpect(status().isNotFound());
	}

	@Test
	void 사용자_JWT가_없거나_유효하지_않으면_턴을_접수하지_않는다() throws Exception {
		// given
		String conversationId = createConversation(loginActiveMember());
		String body = "{\"clientMessageId\":\"cm-1\",\"input\":{\"type\":\"message\",\"text\":\"질문\"}}";

		// when & then
		mockMvc
			.perform(post("/internal/v1/conversations/{id}/turns", conversationId)
				.contentType(MediaType.APPLICATION_JSON)
				.content(body))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("LOGIN_REQUIRED"));
		mockMvc
			.perform(post("/internal/v1/conversations/{id}/turns", conversationId)
				.header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt")
				.contentType(MediaType.APPLICATION_JSON)
				.content(body))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
	}

	@Test
	void 약관_동의_전_회원은_대화를_만들_수_없다() throws Exception {
		// given
		Cookie pending = login(MemberStatus.PENDING);

		// when & then
		mockMvc.perform(post("/api/v1/conversations").cookie(pending))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("TERMS_REQUIRED"));
		mockMvc.perform(post("/api/v1/conversations"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("LOGIN_REQUIRED"));
	}

	private Cookie loginActiveMember() {
		return login(MemberStatus.ACTIVE);
	}

	/** 합성 계정으로 회원을 가입시키고 로그인 상태를 만든다. */
	private Cookie login(MemberStatus status) {
		LoginMember registered = memberRegistrationService.register(
				new SocialAccount(AuthProvider.GOOGLE, "turn-test-" + UUID.randomUUID(), "집게 테스트", null, null));
		createdMemberIds.add(registered.memberId());
		if (status == MemberStatus.ACTIVE) {
			Member member = memberRepository.findById(registered.memberId()).orElseThrow();
			member.activate();
			memberRepository.save(member);
		}
		MockHttpServletResponse response = new MockHttpServletResponse();
		authSessionService.start(new MockHttpServletRequest(), response, registered.memberId(), registered.role(),
				status);
		return Objects.requireNonNull(response.getCookie(SESSION_COOKIE));
	}

	private String createConversation(Cookie session) throws Exception {
		String body = mockMvc.perform(post("/api/v1/conversations").cookie(session))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.stateVersion").value(0))
			.andExpect(jsonPath("$.state.profileSaveAsked").isArray())
			.andReturn()
			.getResponse()
			.getContentAsString();
		String conversationId = jsonMapper.readTree(body).get("conversationId").asString();
		assertThat(conversationId).startsWith("c_").hasSize(28);
		return conversationId;
	}

	/** FastAPI처럼 사용자 세션 JWT를 Authorization 헤더에 실어 턴을 접수한다. */
	private ResultActions accept(Cookie session, String conversationId, String clientMessageId, String text)
			throws Exception {
		String body = jsonMapper.writeValueAsString(jsonMapper.createObjectNode()
			.put("clientMessageId", clientMessageId)
			.set("input", jsonMapper.createObjectNode().put("type", "message").put("text", text)));
		return mockMvc.perform(post("/internal/v1/conversations/{id}/turns", conversationId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + session.getValue())
			.contentType(MediaType.APPLICATION_JSON)
			.content(body));
	}

	/** 새 대화에 카드 입력으로 턴을 접수하고 DB에 저장된 제출값을 읽는다. */
	private JsonNode storedPayload(Cookie session, String input) throws Exception {
		String body = mockMvc
			.perform(post("/internal/v1/conversations/{id}/turns", createConversation(session))
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + session.getValue())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"clientMessageId\":\"cm-1\",\"input\":" + input + "}"))
			.andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString();
		return jsonMapper.readTree(jdbcTemplate.queryForObject("SELECT input_payload FROM messages WHERE id = ?",
				String.class, jsonMapper.readTree(body).get("userMessageId").asString()));
	}

	private String turnIdOf(ResultActions accepted) throws Exception {
		String body = accepted.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
		return jsonMapper.readTree(body).get("turnId").asString();
	}

	private ResultActions complete(String turnId, String body) throws Exception {
		return mockMvc.perform(post("/internal/v1/turns/{id}/complete", turnId)
			.contentType(MediaType.APPLICATION_JSON)
			.content(body));
	}

	private ResultActions fail(String turnId, String cards, String results) throws Exception {
		return mockMvc.perform(post("/internal/v1/turns/{id}/fail", turnId).contentType(MediaType.APPLICATION_JSON)
			.content("""
					{"code":"AI_FAILED","retryable":true,"partialText":"답변을 만들다가","components":[%s],"results":[%s],
					 "trace":{}}""".formatted(cards, results)));
	}

	/** jipge-ai가 보내는 완료 보고와 같은 형식(trace·timings는 빈 객체). */
	private static String completion(String answer, String state, int baseStateVersion, String card, String result) {
		return """
				{"assistantMessage":"%s","components":[%s],"results":[%s],"supersedes":[],"baseStateVersion":%d,
				 "state":%s,"trace":{},"timings":{}}"""
			.formatted(answer, (card != null) ? card : "", (result != null) ? result : "", baseStateVersion, state);
	}

	private static String card(String componentId, String resultId, String supersedes) {
		return """
				{"componentId":"%s","type":"RegionRecommendationCard","resultId":%s,"schemaVersion":1,
				 "props":{"regions":[{"name":"역삼동"}]},"supersedes":%s,"fallbackText":"추천 지역 1곳"}"""
			.formatted(componentId, (resultId != null) ? "\"" + resultId + "\"" : "null", supersedes);
	}

	private static String result(String resultId) {
		return """
				{"resultId":"%s","tool":"recommend_regions","schemaVersion":1,"input":{"maxRent":600000},
				 "output":{"regions":[{"name":"역삼동"}]},"stateVersion":0,"isWhatIf":false,
				 "ruleVersion":null,"dataVersion":"2026-11"}"""
			.formatted(resultId);
	}

	private static String newId(String prefix) {
		return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 26).toUpperCase();
	}

}
