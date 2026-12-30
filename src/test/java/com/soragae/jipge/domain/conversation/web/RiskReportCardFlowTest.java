package com.soragae.jipge.domain.conversation.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
 * 대화에서 시작한 위험분석의 결과 카드 저장과, 다음 턴 접수 때 {@code shownResults}에 합치는 것을 실제 DB로 검증한다
 * (jipge-infra DB·Valkey 필요, OCR·위험분석 설계서 9.4절). 값은 모두 합성 데이터다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class RiskReportCardFlowTest {

	private static final String SESSION_COOKIE = "__Host-session";

	private static final String INPUT_CARD = "RiskReviewCard";

	private static final String REPORT_CARD = "RiskReportCard";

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
	void 결과_카드를_입력_카드와_같은_메시지에_붙이고_다시_보내도_한_번만_저장한다() throws Exception {
		// given
		User user = login();
		String conversationId = createConversation(user);
		String input = askWithCard(user, conversationId, INPUT_CARD, 0, state("{}", "[]"));
		String later = askWithCard(user, conversationId, "ConditionInputCard", 0, state("{}", "[]"));
		String resultId = newId("res_");
		String card = newId("cmp_");

		// when: 작업자가 응답을 받지 못해 같은 보고를 다시 보낸다
		analyze(user, resultId, conversationId, input, card(card, REPORT_CARD, resultId)).andExpect(status().isCreated());
		analyze(user, resultId, conversationId, input, card(card, REPORT_CARD, resultId)).andExpect(status().isCreated())
			.andExpect(jsonPath("$.resultIds[0]").value(resultId));

		// then: 순번은 대화의 다음 순서이고, 결과는 대화와 연결하지 않는다
		Map<String, Object> saved = component(card);
		assertThat(saved.get("message_id")).isEqualTo(component(input).get("message_id"));
		assertThat(saved.get("conversation_id")).isEqualTo(conversationId);
		assertThat(saved.get("result_id")).isEqualTo(resultId);
		assertThat(saved.get("status")).isEqualTo("ACTIVE");
		assertThat((Integer) saved.get("seq")).isGreaterThan((Integer) component(later).get("seq"));
		assertThat(count("ui_components", "result_id", resultId)).isOne();
		assertThat(jdbcTemplate.queryForMap("SELECT conversation_id, source FROM analysis_results WHERE id = ?", resultId))
			.containsEntry("conversation_id", null)
			.containsEntry("source", "TAB");

		// 화면은 대화 메시지를 다시 조회해 결과 카드를 그린다
		JsonNode messages = read(
				mockMvc.perform(get("/api/v1/conversations/{id}/messages", conversationId).cookie(user.session())))
			.get("messages");
		assertThat(messages.valueStream()
			.filter((message) -> message.toString().contains(card))
			.map(JsonNode::toString)).singleElement().asString().contains(input, REPORT_CARD);
	}

	@Test
	void 카드를_붙일_수_없으면_카드만_생략하고_보고서와_이력은_저장한다() throws Exception {
		// given
		User user = login();
		String conversationId = createConversation(user);
		String input = askWithCard(user, conversationId, INPUT_CARD, 0, state("{}", "[]"));
		String otherTypeCard = askWithCard(user, conversationId, "ConditionInputCard", 0, state("{}", "[]"));
		String otherConversation = createConversation(user);
		String deleted = createConversation(user);
		String deletedInput = askWithCard(user, deleted, INPUT_CARD, 0, state("{}", "[]"));
		mockMvc.perform(delete("/api/v1/conversations/{id}", deleted).cookie(user.session()))
			.andExpect(status().isNoContent());
		User stranger = login();
		String strangerConversation = createConversation(stranger);
		String strangerInput = askWithCard(stranger, strangerConversation, INPUT_CARD, 0, state("{}", "[]"));

		// when & then
		assertCardSkipped(user, conversationId, null);
		assertCardSkipped(user, conversationId, "cmp_NOTEXISTS");
		assertCardSkipped(user, conversationId, otherTypeCard);
		assertCardSkipped(user, otherConversation, input);
		assertCardSkipped(user, deleted, deletedInput);
		assertCardSkipped(user, strangerConversation, strangerInput);
	}

	@Test
	void 형식이_맞지_않는_카드는_생략하고_보고서와_이력은_저장한다() throws Exception {
		// given
		User user = login();
		String conversationId = createConversation(user);
		String input = askWithCard(user, conversationId, INPUT_CARD, 0, state("{}", "[]"));
		String resultId = newId("res_");
		String valid = newId("cmp_");
		String tooBig = card(newId("cmp_"), REPORT_CARD, resultId).replace("CHECK_NEEDED", "a".repeat(64 * 1024));

		// when
		analyze(user, resultId, conversationId, input, card(newId("cmp_"), "RegionRecommendationCard", resultId),
				card(newId("cmp_"), REPORT_CARD, "res_OTHER"), tooBig, card(valid, REPORT_CARD, resultId),
				card(valid, REPORT_CARD, resultId))
			.andExpect(status().isCreated());

		// then
		assertThat(count("risk_analyses", "result_id", resultId)).isOne();
		assertThat(jdbcTemplate.queryForList("SELECT id FROM ui_components WHERE conversation_id = ? AND id <> ?",
				String.class, conversationId, input))
			.containsExactly(valid);
	}

	@Test
	void 다음_턴을_접수할_때_결과_카드를_shownResults에_한_번만_합친다() throws Exception {
		// given: 조건이 바뀌어 버전 1이 된 턴이 입력 카드를 만들고, 그 뒤 버전 2가 됐다
		User user = login();
		String conversationId = createConversation(user);
		String input = askWithCard(user, conversationId, INPUT_CARD, 0, state("{\"a\":1}", "[]"));
		askWithCard(user, conversationId, "ConditionInputCard", 1, state("{\"a\":2}", "[]"));
		String firstResult = newId("res_");
		String first = newId("cmp_");
		analyze(user, firstResult, conversationId, input, card(first, REPORT_CARD, firstResult))
			.andExpect(status().isCreated());

		// when
		JsonNode accepted = read(accept(user, conversationId).andExpect(status().isCreated()));

		// then
		JsonNode shown = accepted.get("state").get("shownResults");
		assertThat(shown).hasSize(1);
		assertThat(shown.get(0)).isEqualTo(jsonMapper.readTree("""
				{"componentId":"%s","resultId":"%s","type":"RiskReportCard","stateVersion":1}"""
			.formatted(first, firstResult)));
		assertThat(accepted.get("stateVersion").asInt()).isEqualTo(2);
		// 저장된 상태는 바꾸지 않는다
		mockMvc.perform(get("/api/v1/conversations/{id}", conversationId).cookie(user.session()))
			.andExpect(jsonPath("$.state.shownResults").isEmpty());

		// when: AI가 받은 목록을 그대로 저장한 뒤 다른 보고서가 하나 더 생긴다
		complete(accepted.get("turnId").asString(), 2, state("{\"a\":2}", shown.toString()), null)
			.andExpect(status().isOk());
		String secondResult = newId("res_");
		String second = newId("cmp_");
		analyze(user, secondResult, conversationId, input, card(second, REPORT_CARD, secondResult))
			.andExpect(status().isCreated());

		// then: 저장된 카드는 겹치지 않고, 보고서끼리는 대체하지 않고 쌓인다
		JsonNode next = read(accept(user, conversationId).andExpect(status().isCreated()));
		assertThat(next.get("state").get("shownResults").valueStream().map((item) -> item.get("componentId").asString()))
			.containsExactly(first, second);
	}

	@Test
	void 이전_조건이_된_결과_카드는_합치지_않는다() throws Exception {
		// given
		User user = login();
		String conversationId = createConversation(user);
		String input = askWithCard(user, conversationId, INPUT_CARD, 0, state("{}", "[]"));
		String resultId = newId("res_");
		String card = newId("cmp_");
		analyze(user, resultId, conversationId, input, card(card, REPORT_CARD, resultId)).andExpect(status().isCreated());
		jdbcTemplate.update("UPDATE ui_components SET status = 'SUPERSEDED' WHERE id = ?", card);

		// when & then
		accept(user, conversationId).andExpect(status().isCreated())
			.andExpect(jsonPath("$.state.shownResults").isEmpty());
	}

	@Test
	void 턴이_실행_중일_때_분석이_끝나도_둘_다_저장한다() throws Exception {
		// given
		User user = login();
		String conversationId = createConversation(user);
		String input = askWithCard(user, conversationId, INPUT_CARD, 0, state("{}", "[]"));
		String turnId = read(accept(user, conversationId)).get("turnId").asString();
		String resultId = newId("res_");
		String report = newId("cmp_");

		// when
		analyze(user, resultId, conversationId, input, card(report, REPORT_CARD, resultId))
			.andExpect(status().isCreated());
		String answer = newId("cmp_");
		complete(turnId, 0, state("{}", "[]"), card(answer, "ConditionInputCard", null)).andExpect(status().isOk());

		// then: 턴이 state를 덮어써도 다음 턴에서 보고서를 찾을 수 있다
		assertThat((Integer) component(answer).get("seq")).isGreaterThan((Integer) component(report).get("seq"));
		accept(user, conversationId).andExpect(jsonPath("$.state.shownResults[0].componentId").value(report));
	}

	private void assertCardSkipped(User user, String conversationId, String inputComponentId) throws Exception {
		String resultId = newId("res_");
		String card = newId("cmp_");
		analyze(user, resultId, conversationId, inputComponentId, card(card, REPORT_CARD, resultId))
			.andExpect(status().isCreated());
		assertThat(count("ui_components", "id", card)).as("input %s", inputComponentId).isZero();
		assertThat(count("risk_analyses", "result_id", resultId)).isOne();
	}

	/** FastAPI 작업자처럼 위험분석의 실행 완료 보고를 보낸다. */
	private ResultActions analyze(User user, String resultId, String conversationId, String inputComponentId,
			String... cards) throws Exception {
		String body = """
				{"subject":{"type":"MEMBER","id":"%d"},"conversationId":"%s","inputComponentId":%s,
				 "results":[{"resultId":"%s","tool":"analyze_risk","input":{},"output":{"findings":[]}}],
				 "riskAnalysis":{"resultId":"%s","addressMasked":"서울 마포구 월드컵로 ***","deposit":30000000,
				   "issuedDate":"2026-12-15","overallLevel":"CHECK_NEEDED","confirmedData":{}},
				 "components":[%s]}""".formatted(user.memberId(), conversationId,
				(inputComponentId == null) ? "null" : "\"" + inputComponentId + "\"", resultId, resultId,
				String.join(",", cards));
		return mockMvc.perform(post("/internal/v1/runs/complete").contentType(MediaType.APPLICATION_JSON).content(body));
	}

	/** 질문 하나를 접수하고 카드 한 장을 담아 완료한다. */
	private String askWithCard(User user, String conversationId, String type, int baseStateVersion, String state)
			throws Exception {
		String turnId = read(accept(user, conversationId).andExpect(status().isCreated())).get("turnId").asString();
		String componentId = newId("cmp_");
		complete(turnId, baseStateVersion, state, card(componentId, type, null)).andExpect(status().isOk());
		return componentId;
	}

	private ResultActions accept(User user, String conversationId) throws Exception {
		return mockMvc.perform(post("/internal/v1/conversations/{id}/turns", conversationId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + user.session().getValue())
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"clientMessageId\":\"" + UUID.randomUUID()
					+ "\",\"input\":{\"type\":\"message\",\"text\":\"이 집 괜찮아?\"}}"));
	}

	private ResultActions complete(String turnId, int baseStateVersion, String state, String card) throws Exception {
		return mockMvc.perform(post("/internal/v1/turns/{id}/complete", turnId).contentType(MediaType.APPLICATION_JSON)
			.content("""
					{"assistantMessage":"답변","components":[%s],"results":[],"supersedes":[],"baseStateVersion":%d,
					 "state":%s,"trace":{},"timings":{}}"""
				.formatted((card == null) ? "" : card, baseStateVersion, state)));
	}

	private static String card(String componentId, String type, String resultId) {
		return """
				{"componentId":"%s","type":"%s","resultId":%s,"schemaVersion":1,
				 "props":{"overallLevel":"CHECK_NEEDED"},"supersedes":[],"fallbackText":"등기부 분석: 확인 필요"}"""
			.formatted(componentId, type, (resultId == null) ? "null" : "\"" + resultId + "\"");
	}

	private static String state(String conditions, String shownResults) {
		return "{\"conditions\":" + conditions + ",\"shownResults\":" + shownResults
				+ ",\"pendingQuestion\":null,\"summary\":null,\"profileSaveAsked\":[]}";
	}

	private String createConversation(User user) throws Exception {
		return read(mockMvc.perform(post("/api/v1/conversations").cookie(user.session())).andExpect(status().isCreated()))
			.get("conversationId")
			.asString();
	}

	/** 합성 계정으로 약관 동의를 마친 회원을 만들고 로그인한다. */
	private User login() {
		LoginMember registered = memberRegistrationService.register(new SocialAccount(AuthProvider.GOOGLE,
				"risk-card-test-" + UUID.randomUUID(), "집게 테스트", null, null));
		createdMemberIds.add(registered.memberId());
		Member member = memberRepository.findById(registered.memberId()).orElseThrow();
		member.activate();
		memberRepository.save(member);
		MockHttpServletResponse response = new MockHttpServletResponse();
		authSessionService.start(new MockHttpServletRequest(), response, registered.memberId(), registered.role(),
				MemberStatus.ACTIVE);
		return new User(registered.memberId(), Objects.requireNonNull(response.getCookie(SESSION_COOKIE)));
	}

	private Map<String, Object> component(String id) {
		return jdbcTemplate.queryForMap("SELECT * FROM ui_components WHERE id = ?", id);
	}

	private int count(String table, String column, String value) {
		return Objects.requireNonNull(jdbcTemplate
			.queryForObject("SELECT count(*) FROM " + table + " WHERE " + column + " = ?", Integer.class, value));
	}

	private JsonNode read(ResultActions response) throws Exception {
		return jsonMapper.readTree(response.andReturn().getResponse().getContentAsString());
	}

	private static String newId(String prefix) {
		return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 26).toUpperCase();
	}

	private record User(long memberId, Cookie session) {

	}

}
