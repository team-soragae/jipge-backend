package com.soragae.jipge.domain.conversation.web;

import static com.soragae.jipge.domain.conversation.web.GuestTestClient.EMPTY_STATE;
import static com.soragae.jipge.domain.conversation.web.GuestTestClient.GUEST_COOKIE;
import static com.soragae.jipge.domain.conversation.web.GuestTestClient.card;
import static com.soragae.jipge.domain.conversation.web.GuestTestClient.newId;
import static com.soragae.jipge.domain.conversation.web.GuestTestClient.result;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.soragae.jipge.global.crypto.IpHasher;

import jakarta.servlet.http.Cookie;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 비회원 세션, 대화, 턴, 탭 실행을 실제 필터 체인과 Valkey로 검증한다(jipge-infra DB·Valkey 필요). */
@SpringBootTest(properties = "jipge.guest.enabled=true")
@AutoConfigureMockMvc
class GuestFlowTest {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JsonMapper jsonMapper;

	@Autowired
	private StringRedisTemplate redisTemplate;

	@Autowired
	private IpHasher ipHasher;

	private GuestTestClient client;

	@BeforeEach
	void setUp() {
		client = new GuestTestClient(mockMvc, jsonMapper, redisTemplate);
	}

	@AfterEach
	void cleanUp() {
		client.cleanUp(ipHasher.hash(client.ip));
	}

	@Test
	void 세션을_시작하면_24시간_쿠키를_주고_이미_있으면_그대로_돌려준다() throws Exception {
		Cookie guest = client.startSession();
		assertThat(guest.getValue()).matches("g_[0-9A-Z]{26}");
		JsonNode first = client.read(client.getAs(guest, "/api/v1/guest").andExpect(status().isOk())
			.andExpect(jsonPath("$.questionLimit").value(10))
			.andExpect(jsonPath("$.questionsUsed").value(0)));

		JsonNode again = client.read(mockMvc.perform(post("/api/v1/guest").cookie(guest))
			.andExpect(status().isCreated())
			.andExpect(cookie().doesNotExist(GUEST_COOKIE)));

		assertThat(again).isEqualTo(first);
		assertThat(redisTemplate.getExpire("guest:" + guest.getValue(), TimeUnit.SECONDS)).isBetween(86_300L, 86_401L);
		mockMvc.perform(post("/api/v1/guest"))
			.andExpect(cookie().httpOnly(GUEST_COOKIE, true))
			.andExpect(cookie().secure(GUEST_COOKIE, true))
			.andExpect(cookie().path(GUEST_COOKIE, "/"))
			.andExpect(cookie().maxAge(GUEST_COOKIE, 86_400))
			.andDo((result) -> redisTemplate
				.delete("guest:" + Objects.requireNonNull(result.getResponse().getCookie(GUEST_COOKIE)).getValue()));
	}

	@Test
	void 만료된_세션이나_꾸며_낸_쿠키는_410이고_새로_시작할_수_있다() throws Exception {
		Cookie guest = client.startSession();
		String conversationId = client.createConversation(guest);
		redisTemplate.delete("guest:" + guest.getValue());

		for (Cookie invalid : new Cookie[] { guest, new Cookie(GUEST_COOKIE, "g_*"),
				new Cookie(GUEST_COOKIE, "turn:t_1") }) {
			client.getAs(invalid, "/api/v1/guest").andExpect(status().isGone())
				.andExpect(jsonPath("$.code").value("GUEST_EXPIRED"));
			mockMvc.perform(post("/api/v1/conversations").cookie(invalid)).andExpect(status().isGone());
			client.getAs(invalid, "/api/v1/conversations/{id}", conversationId).andExpect(status().isGone());
			client.getAs(invalid, "/api/v1/results/{id}", "res_1").andExpect(status().isGone());
			client.accept(invalid, conversationId, "cm-1").andExpect(status().isGone());
		}
		mockMvc.perform(get("/api/v1/guest")).andExpect(status().isUnauthorized());
		mockMvc.perform(post("/api/v1/guest").cookie(guest))
			.andExpect(status().isCreated())
			.andExpect(cookie().exists(GUEST_COOKIE))
			.andDo((result) -> redisTemplate
				.delete("guest:" + Objects.requireNonNull(result.getResponse().getCookie(GUEST_COOKIE)).getValue()));
	}

	@Test
	void 질문하고_새로고침해도_대화와_카드와_조건이_남아_있다() throws Exception {
		Cookie guest = client.startSession();
		String conversationId = client.createConversation(guest);
		String componentId = newId("cmp_");
		String resultId = newId("res_");
		String state = EMPTY_STATE.replace("\"conditions\":{}",
				"\"conditions\":{\"income\":{\"householdMonthlyKrw\":2512345}}");

		JsonNode turn = client.read(client.accept(guest, conversationId, "cm-1").andExpect(status().isCreated())
			.andExpect(jsonPath("$.subject.type").value("GUEST"))
			.andExpect(jsonPath("$.subject.id").value(guest.getValue()))
			.andExpect(jsonPath("$.profile").isEmpty())
			.andExpect(jsonPath("$.recentMessages").isEmpty()));
		client.complete(turn.get("turnId").asString(), "답변", state, 0, "[" + card(componentId, resultId, "[]") + "]",
				"[" + result(resultId) + "]").andExpect(status().isOk()).andExpect(jsonPath("$.stateVersion").value(1));

		client.getAs(guest, "/api/v1/conversations/{id}", conversationId).andExpect(status().isOk())
			.andExpect(jsonPath("$.title").value("질문 cm-1"))
			.andExpect(jsonPath("$.stateVersion").value(1))
			.andExpect(jsonPath("$.state.conditions.income.householdMonthlyKrw").value(2512345));
		client.getAs(guest, "/api/v1/conversations/{id}/messages", conversationId).andExpect(status().isOk())
			.andExpect(jsonPath("$.hasMore").value(false))
			.andExpect(jsonPath("$.messages.length()").value(2))
			.andExpect(jsonPath("$.messages[0].id").value(turn.get("userMessageId").asString()))
			.andExpect(jsonPath("$.messages[1].components[0].componentId").value(componentId))
			.andExpect(jsonPath("$.messages[1].components[0].resultId").value(resultId))
			.andExpect(jsonPath("$.messages[1].components[0].props.regions[0].name").value("역삼동"));
		client.getAs(guest, "/api/v1/conversations/{id}/messages?size=1", conversationId)
			.andExpect(jsonPath("$.hasMore").value(true))
			.andExpect(jsonPath("$.messages[0].seq").value(2));
		client.getAs(guest, "/api/v1/results/{id}", resultId).andExpect(status().isOk())
			.andExpect(jsonPath("$.output.b").value(2));
		client.accept(guest, conversationId, "cm-2").andExpect(status().isCreated())
			.andExpect(jsonPath("$.stateVersion").value(1))
			.andExpect(jsonPath("$.recentMessages.length()").value(2))
			.andExpect(jsonPath("$.recentMessages[1].components[0].resultId").value(resultId));

		// 모든 키가 세션과 함께 만료되고, 소득과 IP 원문은 남지 않는다
		Long expiresAt = expiresAt("guest:" + guest.getValue());
		assertThat(client.keys(guest.getValue())).hasSize(3)
			.allSatisfy((key) -> assertThat(expiresAt(key)).isEqualTo(expiresAt));
		assertThat(expiresAt("guest:turn:" + turn.get("turnId").asString())).isEqualTo(expiresAt);
		assertThat(redisTemplate.opsForHash()
			.get("guest:" + guest.getValue() + ":conv:" + conversationId, "data")
			.toString()).contains("enc:").doesNotContain("2512345");
		assertThat(redisTemplate.opsForHash().entries("guest:" + guest.getValue()).toString()).doesNotContain(client.ip);
	}

	@Test
	void 턴_규칙은_회원과_같다() throws Exception {
		Cookie guest = client.startSession();
		String conversationId = client.createConversation(guest);
		String turnId = client
			.read(client.accept(guest, conversationId, "cm-1")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.replayed").value(false)))
			.get("turnId")
			.asString();

		// 재전송은 같은 턴, 실행 중에는 다른 턴을 받지 않는다
		client.accept(guest, conversationId, "cm-1").andExpect(status().isCreated())
			.andExpect(jsonPath("$.turnId").value(turnId))
			.andExpect(jsonPath("$.replayed").value(true));
		client.accept(guest, conversationId, "cm-2").andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("TURN_IN_PROGRESS"));
		client.complete(turnId, "답변", EMPTY_STATE, 3, "[]", "[]").andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("STATE_VERSION_CONFLICT"));
		client.complete(turnId, "답변", "{\"unknown\":1}", 0, "[]", "[]").andExpect(status().isUnprocessableContent());
		assertThat(client.questionsUsed(guest)).isEqualTo(1);

		// 완료 보고를 다시 보내도 한 번만 저장한다
		String oldCard = newId("cmp_");
		String oldResult = newId("res_");
		client.complete(turnId, "답변", EMPTY_STATE, 0, "[" + card(oldCard, oldResult, "[]") + "]", "[]")
			.andExpect(status().isUnprocessableContent());
		JsonNode done = client.read(client.complete(turnId, "답변", EMPTY_STATE, 0,
				"[" + card(oldCard, oldResult, "[]") + "]", "[" + result(oldResult) + "]").andExpect(status().isOk()));
		assertThat(client.read(client.complete(turnId, "다른 답변").andExpect(status().isOk()))).isEqualTo(done);

		// 새 카드는 이전 카드를 대신한다
		client.complete(client.acceptedTurnId(guest, conversationId, "cm-2"), "답변 2", EMPTY_STATE, 0,
				"[" + card(newId("cmp_"), oldResult, "[\"" + oldCard + "\"]") + "]", "[]").andExpect(status().isOk());
		client.getAs(guest, "/api/v1/conversations/{id}/messages", conversationId)
			.andExpect(jsonPath("$.messages.length()").value(4))
			.andExpect(jsonPath("$.messages[1].components[0].status").value("SUPERSEDED"))
			.andExpect(jsonPath("$.messages[1].components[0].resultId").value(oldResult))
			.andExpect(jsonPath("$.messages[3].components[0].status").value("ACTIVE"));

		// 실패하면 중단된 답변을 남기고, 늦은 완료 보고는 받지 않는다
		String failed = client.acceptedTurnId(guest, conversationId, "cm-3");
		client.fail(failed).andExpect(status().isOk());
		client.complete(failed, "늦은 답변").andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("TURN_NOT_RUNNING"));
		client.getAs(guest, "/api/v1/conversations/{id}/messages", conversationId)
			.andExpect(jsonPath("$.messages[5].status").value("PARTIAL"));
		client.complete("t_NOTEXISTS", "답변").andExpect(status().isNotFound());
	}

	@Test
	void 다른_비회원의_대화와_결과는_볼_수_없다() throws Exception {
		Cookie owner = client.startSession();
		String conversationId = client.createConversation(owner);
		String resultId = newId("res_");
		client.complete(client.acceptedTurnId(owner, conversationId, "cm-1"), "답변", EMPTY_STATE, 0, "[]",
				"[" + result(resultId) + "]").andExpect(status().isOk());
		Cookie other = client.startSession();

		client.getAs(other, "/api/v1/conversations/{id}", conversationId).andExpect(status().isNotFound());
		client.getAs(other, "/api/v1/conversations/{id}/messages", conversationId).andExpect(status().isNotFound());
		client.getAs(other, "/api/v1/results/{id}", resultId).andExpect(status().isNotFound());
		client.accept(other, conversationId, "cm-2").andExpect(status().isNotFound());
		assertThat(client.questionsUsed(other)).isZero();
	}

	@Test
	void 회원_기능은_비회원에게_열지_않고_만료된_회원을_비회원으로_처리하지_않는다() throws Exception {
		Cookie guest = client.startSession();
		String conversationId = client.createConversation(guest);

		for (String path : new String[] { "/api/v1/conversations", "/api/v1/me", "/api/v1/me/pins",
				"/api/v1/me/profile", "/api/v1/me/risk-analyses" }) {
			client.getAs(guest, path).andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("LOGIN_REQUIRED"));
		}
		mockMvc.perform(post("/api/v1/conversations").cookie(guest, new Cookie("__Host-session", "expired")))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
		mockMvc
			.perform(post("/internal/v1/conversations/{id}/turns", conversationId)
				.header(HttpHeaders.AUTHORIZATION, "Bearer expired")
				.header("X-Guest-Id", guest.getValue())
				.header("X-Client-IP", client.ip)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"clientMessageId\":\"cm-1\",\"input\":{\"type\":\"message\",\"text\":\"질문\"}}"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
	}

	@Test
	void 사용자_IP가_없거나_IP가_아니면_비회원의_질문을_받지_않는다() throws Exception {
		Cookie guest = client.startSession();
		String conversationId = client.createConversation(guest);

		for (String ip : new String[] { null, "", "unknown", "203.0.113.7, 10.0.0.1" }) {
			client.accept(guest, conversationId, "cm-1", ip).andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		}
		assertThat(client.questionsUsed(guest)).isZero();
	}

	@Test
	void 비회원의_탭_실행_결과를_저장하고_조회한다() throws Exception {
		Cookie guest = client.startSession();
		String resultId = newId("res_");
		mockMvc.perform(post("/internal/v1/runs").header("X-Guest-Id", guest.getValue()))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.runToken").isNotEmpty())
			.andExpect(jsonPath("$.subject.type").value("GUEST"))
			.andExpect(jsonPath("$.subject.id").value(guest.getValue()));

		String report = "{\"subject\":{\"type\":\"GUEST\",\"id\":\"" + guest.getValue() + "\"},\"results\":["
				+ result(resultId) + "]";
		runComplete(report + "}").andExpect(status().isCreated()).andExpect(jsonPath("$.resultIds[0]").value(resultId));
		// 다시 보내면 처음 저장한 결과를 그대로 둔다
		runComplete(report.replace("\"b\":2", "\"b\":3") + "}").andExpect(status().isCreated());
		client.getAs(guest, "/api/v1/results/{id}", resultId).andExpect(status().isOk())
			.andExpect(jsonPath("$.tool").value("recommend_regions"))
			.andExpect(jsonPath("$.output.b").value(2));

		// 위험분석은 회원만 쓴다
		runComplete(report + ",\"riskAnalysis\":{\"resultId\":\"" + resultId
				+ "\",\"addressMasked\":\"서울시 ***\",\"deposit\":1,\"issuedDate\":\"2026-12-01\",\"overallLevel\":"
				+ "\"NO_SIGNAL\",\"confirmedData\":{}}}").andExpect(status().isUnprocessableContent());
		assertThat(client.questionsUsed(guest)).isZero();

		redisTemplate.delete("guest:" + guest.getValue());
		mockMvc.perform(post("/internal/v1/runs").header("X-Guest-Id", guest.getValue())).andExpect(status().isGone());
		runComplete(report + "}").andExpect(status().isGone()).andExpect(header().doesNotExist(HttpHeaders.RETRY_AFTER));
	}

	private ResultActions runComplete(String body) throws Exception {
		return mockMvc
			.perform(post("/internal/v1/runs/complete").contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private Long expiresAt(String key) {
		return redisTemplate.execute(RedisScript.of("return redis.call('PEXPIRETIME', KEYS[1])", Long.class),
				List.of(key));
	}

}
