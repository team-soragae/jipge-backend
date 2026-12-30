package com.soragae.jipge.domain.conversation.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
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
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.soragae.jipge.domain.auth.service.AuthSessionService;
import com.soragae.jipge.domain.auth.token.DeviceSessionStore;
import com.soragae.jipge.domain.conversation.repository.ConversationRepository;
import com.soragae.jipge.domain.conversation.service.ConversationPurgeService;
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
 * 삭제한 지 7일이 지난 대화의 행을 지우는 정리 작업을 실제 DB로 검증한다(jipge-infra DB·Valkey 필요).
 *
 * <p>주기 실행을 기다리지 않고 작업을 직접 호출한다. 값은 모두 합성 데이터다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ConversationPurgeFlowTest {

	private static final String SESSION_COOKIE = "__Host-session";

	private static final String EMPTY_STATE = """
			{"conditions":{},"shownResults":[],"pendingQuestion":null,"summary":null,"profileSaveAsked":[]}""";

	private static final Duration EXPIRED = Duration.ofDays(7).plusMinutes(1);

	private static final Duration NOT_EXPIRED = Duration.ofDays(7).minusMinutes(1);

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

	@Autowired
	private ConversationRepository conversationRepository;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private ConversationPurgeService conversationPurgeService;

	@Autowired
	private ScheduledTaskHolder scheduledTaskHolder;

	private final List<Long> createdMemberIds = new ArrayList<>();

	@AfterEach
	void cleanUp() {
		createdMemberIds.forEach(deviceSessionStore::deleteAll);
		memberRepository.deleteAllById(createdMemberIds);
	}

	@Test
	void 삭제한_지_7일이_지난_대화만_지운다() throws Exception {
		// given
		Cookie session = loginActiveMember();
		String active = createConversation(session);
		String recent = createConversation(session);
		String expired = createConversation(session);
		// 오래됐어도 삭제하지 않은 대화는 지우지 않는다
		jdbcTemplate.update("UPDATE conversations SET created_at = ?, last_message_at = ? WHERE id = ?",
				Timestamp.from(Instant.now().minus(Duration.ofDays(365))),
				Timestamp.from(Instant.now().minus(Duration.ofDays(365))), active);
		deleteConversation(session, recent, NOT_EXPIRED);
		deleteConversation(session, expired, EXPIRED);

		// when
		conversationPurgeService.purgeExpired();

		// then
		assertThat(conversationRepository.existsById(active)).isTrue();
		assertThat(conversationRepository.existsById(recent)).isTrue();
		assertThat(conversationRepository.existsById(expired)).isFalse();
	}

	@Test
	void 딸린_턴_메시지_카드_결과를_함께_지우고_다른_대화의_것은_남긴다() throws Exception {
		// given
		Cookie session = loginActiveMember();
		String expired = createConversation(session);
		String kept = createConversation(session);
		String expiredResult = newId("res_");
		String keptResult = newId("res_");
		askWithCard(session, expired, expiredResult, expiredResult);
		askWithCard(session, kept, keptResult, keptResult);
		deleteConversation(session, expired, EXPIRED);

		// when
		conversationPurgeService.purgeExpired();

		// then
		for (String table : List.of("turns", "messages", "ui_components", "analysis_results")) {
			assertThat(count(table, "conversation_id", expired)).as(table).isZero();
			assertThat(count(table, "conversation_id", kept)).as(table).isPositive();
		}
	}

	@Test
	void 대화의_카드가_가리키던_위험분석_이력은_남는다() throws Exception {
		// given
		Cookie session = loginActiveMember();
		String conversationId = createConversation(session);
		String resultId = analyzeRisk(createdMemberIds.getLast());
		String componentId = askWithCard(session, conversationId, resultId, null);
		assertThat(count("ui_components", "result_id", resultId)).isOne();
		deleteConversation(session, conversationId, EXPIRED);

		// when
		conversationPurgeService.purgeExpired();

		// then
		assertThat(count("ui_components", "id", componentId)).isZero();
		assertThat(count("analysis_results", "id", resultId)).isOne();
		assertThat(count("risk_analyses", "result_id", resultId)).isOne();
	}

	@Test
	void 한_대화를_지우지_못해도_나머지는_지운다() throws Exception {
		// given: 먼저 삭제한 대화의 결과를 다른 대화의 카드가 가리켜 DB가 삭제를 거부한다
		Cookie session = loginActiveMember();
		String blocked = createConversation(session);
		String referring = createConversation(session);
		String expired = createConversation(session);
		String resultId = newId("res_");
		askWithCard(session, blocked, resultId, resultId);
		String referringCard = askWithCard(session, referring, resultId, null);
		deleteConversation(session, blocked, EXPIRED.plusDays(1));
		deleteConversation(session, expired, EXPIRED);

		// when
		conversationPurgeService.purgeExpired();

		// then: 지우지 못한 대화는 딸린 행까지 그대로다
		assertThat(conversationRepository.existsById(expired)).isFalse();
		assertThat(conversationRepository.existsById(blocked)).isTrue();
		assertThat(count("messages", "conversation_id", blocked)).isPositive();
		assertThat(count("ui_components", "id", referringCard)).isOne();
	}

	@Test
	void 서버가_켜지고_1시간_뒤부터_1시간마다_실행하도록_등록된다() {
		assertThat(scheduledTaskHolder.getScheduledTasks()).map(ScheduledTask::getTask)
			.filteredOn((task) -> task.toString().contains("ConversationPurgeService.purgeExpired"))
			.singleElement()
			.isInstanceOfSatisfying(FixedDelayTask.class, (task) -> {
				assertThat(task.getIntervalDuration()).isEqualTo(Duration.ofHours(1));
				assertThat(task.getInitialDelayDuration()).isEqualTo(Duration.ofHours(1));
			});
	}

	private Cookie loginActiveMember() {
		return login(MemberStatus.ACTIVE);
	}

	/** 합성 계정으로 회원을 가입시키고 로그인 상태를 만든다. */
	private Cookie login(MemberStatus status) {
		LoginMember registered = memberRegistrationService.register(new SocialAccount(AuthProvider.GOOGLE,
				"conversation-purge-test-" + UUID.randomUUID(), "집게 테스트", null, null));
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
		return read(mockMvc.perform(post("/api/v1/conversations").cookie(session)).andExpect(status().isCreated()))
			.get("conversationId")
			.asString();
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

	private String turnIdOf(ResultActions accepted) throws Exception {
		return read(accepted.andExpect(status().isCreated())).get("turnId").asString();
	}

	/** 질문 하나를 접수하고, 카드 한 장과 (있으면) 결과를 담아 완료 보고를 보낸다. */
	private String askWithCard(Cookie session, String conversationId, String cardResultId, String newResultId)
			throws Exception {
		String turnId = turnIdOf(accept(session, conversationId, "cm-1", "지역 추천해줘"));
		String componentId = newId("cmp_");
		String results = (newResultId == null) ? "" : """
				{"resultId":"%s","tool":"recommend_regions","input":{},"output":{"regions":[]}}""".formatted(newResultId);
		mockMvc.perform(post("/internal/v1/turns/{id}/complete", turnId).contentType(MediaType.APPLICATION_JSON)
			.content("""
					{"assistantMessage":"답변","components":[{"componentId":"%s","type":"RegionRecommendationCard",
					   "resultId":"%s","schemaVersion":1,"props":{"regions":[]},"supersedes":[],
					   "fallbackText":"추천 지역"}],
					 "results":[%s],"supersedes":[],"baseStateVersion":0,"state":%s,"trace":{},"timings":{}}"""
				.formatted(componentId, cardResultId, results, EMPTY_STATE)))
			.andExpect(status().isOk());
		return componentId;
	}

	/** 위험분석 탭처럼 실행 완료 보고로 결과와 이력을 만든다. */
	private String analyzeRisk(long memberId) throws Exception {
		String resultId = newId("res_");
		mockMvc.perform(post("/internal/v1/runs/complete").contentType(MediaType.APPLICATION_JSON)
			.content("""
					{"subject":{"type":"MEMBER","id":"%d"},
					 "results":[{"resultId":"%s","tool":"analyze_risk","input":{},"output":{"findings":[]}}],
					 "riskAnalysis":{"resultId":"%s","addressMasked":"서울 강남구 역삼동 1**","deposit":30000000,
					   "issuedDate":"2026-12-15","overallLevel":"NO_SIGNAL","confirmedData":{}}}"""
				.formatted(memberId, resultId, resultId)))
			.andExpect(status().isCreated());
		return resultId;
	}

	/** 화면처럼 API로 삭제한 뒤, 삭제한 지 {@code age}가 지난 것으로 바꾼다. */
	private void deleteConversation(Cookie session, String conversationId, Duration age) throws Exception {
		mockMvc.perform(delete("/api/v1/conversations/{id}", conversationId).cookie(session))
			.andExpect(status().isNoContent());
		jdbcTemplate.update("UPDATE conversations SET deleted_at = ? WHERE id = ?",
				Timestamp.from(Instant.now().minus(age)), conversationId);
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

}
