package com.soragae.jipge.domain.conversation.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import jakarta.servlet.http.Cookie;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 비회원 흐름 테스트가 함께 쓰는 요청 모음. 브라우저와 FastAPI가 보내는 요청을 대신하며 값은 모두 합성 데이터다. */
class GuestTestClient {

	static final String GUEST_COOKIE = "__Host-guest";

	static final String EMPTY_STATE = """
			{"conditions":{},"shownResults":[],"pendingQuestion":null,"summary":null,"profileSaveAsked":[]}""";

	/** 시험마다 다른 문서용 IPv6 주소(2001:db8::/32). */
	final String ip = "2001:db8:" + UUID.randomUUID().toString().substring(0, 4) + ":"
			+ UUID.randomUUID().toString().substring(0, 4) + "::1";

	private final MockMvc mockMvc;

	private final JsonMapper jsonMapper;

	private final StringRedisTemplate redisTemplate;

	private final List<String> guestIds = new ArrayList<>();

	GuestTestClient(MockMvc mockMvc, JsonMapper jsonMapper, StringRedisTemplate redisTemplate) {
		this.mockMvc = mockMvc;
		this.jsonMapper = jsonMapper;
		this.redisTemplate = redisTemplate;
	}

	Cookie startSession() throws Exception {
		Cookie cookie = Objects.requireNonNull(this.mockMvc.perform(post("/api/v1/guest"))
			.andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getCookie(GUEST_COOKIE));
		this.guestIds.add(cookie.getValue());
		return new Cookie(GUEST_COOKIE, cookie.getValue());
	}

	String createConversation(Cookie guest) throws Exception {
		return read(this.mockMvc.perform(post("/api/v1/conversations").cookie(guest)).andExpect(status().isCreated()))
			.get("conversationId")
			.asString();
	}

	ResultActions accept(Cookie guest, String conversationId, String clientMessageId) throws Exception {
		return accept(guest, conversationId, clientMessageId, this.ip);
	}

	ResultActions accept(Cookie guest, String conversationId, String clientMessageId, @Nullable String clientIp)
			throws Exception {
		MockHttpServletRequestBuilder request = post("/internal/v1/conversations/{id}/turns", conversationId)
			.header("X-Guest-Id", guest.getValue())
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"clientMessageId\":\"" + clientMessageId
					+ "\",\"input\":{\"type\":\"message\",\"text\":\"질문 " + clientMessageId + "\"}}");
		if (clientIp != null) {
			request.header("X-Client-IP", clientIp);
		}
		return this.mockMvc.perform(request);
	}

	String acceptedTurnId(Cookie guest, String conversationId, String clientMessageId) throws Exception {
		return read(accept(guest, conversationId, clientMessageId).andExpect(status().isCreated())).get("turnId")
			.asString();
	}

	ResultActions complete(String turnId, String answer) throws Exception {
		return complete(turnId, answer, EMPTY_STATE, 0, "[]", "[]");
	}

	ResultActions complete(String turnId, String answer, String state, int baseStateVersion, String components,
			String results) throws Exception {
		return this.mockMvc.perform(post("/internal/v1/turns/{id}/complete", turnId)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"assistantMessage\":\"" + answer + "\",\"components\":" + components + ",\"results\":" + results
					+ ",\"supersedes\":[],\"baseStateVersion\":" + baseStateVersion + ",\"state\":" + state + "}"));
	}

	ResultActions fail(String turnId) throws Exception {
		return this.mockMvc.perform(post("/internal/v1/turns/{id}/fail", turnId).contentType(MediaType.APPLICATION_JSON)
			.content("{\"code\":\"AI_FAILED\",\"retryable\":true,\"partialText\":\"답변을 만들다가\"}"));
	}

	ResultActions getAs(Cookie cookie, String path, Object... variables) throws Exception {
		return this.mockMvc.perform(get(path, variables).cookie(cookie));
	}

	int questionsUsed(Cookie guest) throws Exception {
		return read(getAs(guest, "/api/v1/guest").andExpect(status().isOk())).get("questionsUsed").asInt();
	}

	JsonNode read(ResultActions actions) throws Exception {
		return this.jsonMapper.readTree(actions.andReturn().getResponse().getContentAsString());
	}

	/** 이 비회원의 모든 키. */
	Set<String> keys(String guestId) {
		return Objects.requireNonNull(this.redisTemplate.keys("guest:" + guestId + "*"));
	}

	void cleanUp(String ipHash) {
		// 턴 조회 키에는 비회원 ID가 없으므로 값(비회원 ID:대화 ID)으로 찾는다
		for (String key : Objects.requireNonNull(this.redisTemplate.keys("guest:turn:*"))) {
			String owner = this.redisTemplate.opsForValue().get(key);
			if (owner != null && this.guestIds.contains(owner.split(":")[0])) {
				this.redisTemplate.delete(key);
			}
		}
		this.guestIds.forEach((id) -> this.redisTemplate.delete(keys(id)));
		this.redisTemplate.delete(Objects.requireNonNull(this.redisTemplate.keys("quota:guest-ip:" + ipHash + ":*")));
	}

	static String newId(String prefix) {
		return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 26).toUpperCase();
	}

	static String card(String componentId, String resultId, String supersedes) {
		return "{\"componentId\":\"" + componentId + "\",\"type\":\"RegionRecommendationCard\",\"resultId\":\"" + resultId
				+ "\",\"schemaVersion\":1,\"props\":{\"regions\":[{\"name\":\"역삼동\"}]},\"supersedes\":" + supersedes
				+ ",\"fallbackText\":\"추천 지역 1곳\"}";
	}

	static String result(String resultId) {
		return "{\"resultId\":\"" + resultId + "\",\"tool\":\"recommend_regions\",\"input\":{\"a\":1},\"output\":{\"b\":2}}";
	}

}
