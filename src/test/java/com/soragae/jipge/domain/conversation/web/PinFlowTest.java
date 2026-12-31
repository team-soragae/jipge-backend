package com.soragae.jipge.domain.conversation.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.soragae.jipge.domain.auth.service.AuthSessionService;
import com.soragae.jipge.domain.auth.token.DeviceSessionStore;
import com.soragae.jipge.domain.conversation.repository.PinRepository;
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
 * 카드 핀 고정·해제·조회를 실제 필터 체인과 DB로 검증한다(REQ-009, REQ-017, jipge-infra DB·Valkey 필요).
 *
 * <p>FastAPI가 하는 일(턴 접수·완료 보고)은 테스트가 내부 API를 직접 호출해 대신한다. 값은 모두 합성 데이터이며, 만든
 * 회원을 지우면 대화·카드·핀이 함께 지워진다(ON DELETE CASCADE).
 */
@SpringBootTest
@AutoConfigureMockMvc
class PinFlowTest {

	private static final String SESSION_COOKIE = "__Host-session";

	private static final String EMPTY_STATE = """
			{"conditions":{},"shownResults":[],"pendingQuestion":null,"summary":null,"profileSaveAsked":[]}""";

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
	private PinRepository pinRepository;

	private final List<Long> createdMemberIds = new ArrayList<>();

	@AfterEach
	void cleanUp() {
		createdMemberIds.forEach(deviceSessionStore::deleteAll);
		memberRepository.deleteAllById(createdMemberIds);
	}

	@Test
	void 카드를_핀하면_목록에서_카드_내용과_원래_대화를_볼_수_있다() throws Exception {
		// given
		Cookie session = loginActiveMember();
		String conversationId = createConversation(session);
		String componentId = cardIn(session, conversationId, "cm-1");

		// when
		long pinId = pin(session, componentId).andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString()
			.transform(jsonMapper::readTree)
			.get("pinId")
			.asLong();

		// then
		mockMvc.perform(get("/api/v1/me/pins").cookie(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].pinId").value(pinId))
			.andExpect(jsonPath("$[0].componentId").value(componentId))
			.andExpect(jsonPath("$[0].conversationId").value(conversationId))
			.andExpect(jsonPath("$[0].type").value("RegionRecommendationCard"))
			.andExpect(jsonPath("$[0].schemaVersion").value(1))
			.andExpect(jsonPath("$[0].props.regions[0].name").value("역삼동"))
			.andExpect(jsonPath("$[0].fallbackText").value("추천 지역 1곳"))
			.andExpect(jsonPath("$[0].status").value("ACTIVE"))
			.andExpect(jsonPath("$[0].pinnedAt").isNotEmpty());
	}

	@Test
	void 핀_목록은_최근에_고정한_순서이고_다른_회원의_핀은_보이지_않는다() throws Exception {
		// given
		Cookie session = loginActiveMember();
		String conversationId = createConversation(session);
		String first = cardIn(session, conversationId, "cm-1");
		String second = cardIn(session, conversationId, "cm-2");
		pin(session, first).andExpect(status().isCreated());
		pin(session, second).andExpect(status().isCreated());
		Cookie other = loginActiveMember();
		pin(other, cardIn(other, createConversation(other), "cm-1")).andExpect(status().isCreated());

		// when & then
		mockMvc.perform(get("/api/v1/me/pins").cookie(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(2))
			.andExpect(jsonPath("$[0].componentId").value(second))
			.andExpect(jsonPath("$[1].componentId").value(first));
	}

	@Test
	void 핀한_카드가_없으면_빈_목록이다() throws Exception {
		mockMvc.perform(get("/api/v1/me/pins").cookie(loginActiveMember()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$").isArray())
			.andExpect(jsonPath("$").isEmpty());
	}

	@Test
	void 이미_핀한_카드를_다시_핀하면_같은_핀을_돌려준다() throws Exception {
		// given
		Cookie session = loginActiveMember();
		long memberId = createdMemberIds.getLast();
		String componentId = cardIn(session, createConversation(session), "cm-1");
		String first = pin(session, componentId).andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString();

		// when & then
		pin(session, componentId).andExpect(status().isCreated())
			.andExpect(jsonPath("$.pinId").value(jsonMapper.readTree(first).get("pinId").asLong()));
		assertThat(pinRepository.findByMemberIdOrderByPinnedAtDescIdDesc(memberId)).hasSize(1);
	}

	@Test
	void 핀을_해제하면_목록에서_사라진다() throws Exception {
		// given
		Cookie session = loginActiveMember();
		String componentId = cardIn(session, createConversation(session), "cm-1");
		long pinId = jsonMapper
			.readTree(pin(session, componentId).andExpect(status().isCreated())
				.andReturn()
				.getResponse()
				.getContentAsString())
			.get("pinId")
			.asLong();

		// when
		mockMvc.perform(delete("/api/v1/me/pins/{id}", pinId).cookie(session)).andExpect(status().isNoContent());

		// then
		mockMvc.perform(get("/api/v1/me/pins").cookie(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$").isEmpty());
		// 이미 해제한 핀은 없는 핀이다
		mockMvc.perform(delete("/api/v1/me/pins/{id}", pinId).cookie(session))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
	}

	@Test
	void 다른_회원의_카드는_핀할_수_없고_다른_회원의_핀은_해제할_수_없다() throws Exception {
		// given
		Cookie owner = loginActiveMember();
		long ownerId = createdMemberIds.getLast();
		String componentId = cardIn(owner, createConversation(owner), "cm-1");
		long pinId = jsonMapper
			.readTree(pin(owner, componentId).andExpect(status().isCreated())
				.andReturn()
				.getResponse()
				.getContentAsString())
			.get("pinId")
			.asLong();
		Cookie other = loginActiveMember();

		// when & then
		pin(other, componentId).andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("FORBIDDEN_RESOURCE"));
		mockMvc.perform(delete("/api/v1/me/pins/{id}", pinId).cookie(other))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("FORBIDDEN_RESOURCE"));
		// 거부된 요청은 핀을 바꾸지 않는다
		assertThat(pinRepository.findByMemberIdOrderByPinnedAtDescIdDesc(ownerId)).hasSize(1);
		mockMvc.perform(get("/api/v1/me/pins").cookie(other)).andExpect(jsonPath("$").isEmpty());
	}

	@Test
	void 없는_카드와_삭제한_대화의_카드는_핀할_수_없다() throws Exception {
		// given
		Cookie session = loginActiveMember();
		String conversationId = createConversation(session);
		String componentId = cardIn(session, conversationId, "cm-1");
		mockMvc.perform(delete("/api/v1/conversations/{id}", conversationId).cookie(session))
			.andExpect(status().isNoContent());

		// when & then
		pin(session, "cmp_NOTEXISTS").andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
		pin(session, componentId).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
	}

	@Test
	void 카드_ID가_없으면_거부한다() throws Exception {
		Cookie session = loginActiveMember();

		for (String body : List.of("{}", "{\"componentId\":\"\"}", "{\"componentId\":null}")) {
			mockMvc.perform(post("/api/v1/me/pins").cookie(session).contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		}
	}

	@Test
	void 로그인하지_않았거나_약관_동의_전이면_핀을_쓸_수_없다() throws Exception {
		// given
		Cookie pending = login(MemberStatus.PENDING);

		// when & then
		mockMvc.perform(get("/api/v1/me/pins"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("LOGIN_REQUIRED"));
		mockMvc
			.perform(post("/api/v1/me/pins").contentType(MediaType.APPLICATION_JSON)
				.content("{\"componentId\":\"cmp_1\"}"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("LOGIN_REQUIRED"));
		mockMvc.perform(delete("/api/v1/me/pins/{id}", 1))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("LOGIN_REQUIRED"));
		mockMvc.perform(get("/api/v1/me/pins").cookie(pending))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("TERMS_REQUIRED"));
	}

	/** 대화에 질문하고 카드 하나가 담긴 완료 보고를 저장한 뒤 그 카드 ID를 돌려준다. */
	private String cardIn(Cookie session, String conversationId, String clientMessageId) throws Exception {
		String componentId = newId("cmp_");
		complete(turnIdOf(accept(session, conversationId, clientMessageId, "지역 추천해줘")), EMPTY_STATE,
				card(componentId))
			.andExpect(status().isOk());
		return componentId;
	}

	private ResultActions pin(Cookie session, String componentId) throws Exception {
		return mockMvc.perform(post("/api/v1/me/pins").cookie(session)
			.contentType(MediaType.APPLICATION_JSON)
			.content(jsonMapper.writeValueAsString(jsonMapper.createObjectNode().put("componentId", componentId))));
	}

	private Cookie loginActiveMember() {
		return login(MemberStatus.ACTIVE);
	}

	/** 합성 계정으로 회원을 가입시키고 로그인 상태를 만든다. */
	private Cookie login(MemberStatus status) {
		LoginMember registered = memberRegistrationService.register(new SocialAccount(AuthProvider.GOOGLE,
				"pin-test-" + UUID.randomUUID(), "집게 테스트", null, null));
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

	private ResultActions complete(String turnId, String state) throws Exception {
		return complete(turnId, state, "");
	}

	private ResultActions complete(String turnId, String state, String card) throws Exception {
		String body = """
				{"assistantMessage":"답변","components":[%s],"results":[],"supersedes":[],"baseStateVersion":0,
				 "state":%s,"trace":{},"timings":{}}"""
			.formatted(card, state);
		return mockMvc
			.perform(post("/internal/v1/turns/{id}/complete", turnId).contentType(MediaType.APPLICATION_JSON)
				.content(body));
	}

	private static String card(String componentId) {
		return """
				{"componentId":"%s","type":"RegionRecommendationCard","resultId":null,"schemaVersion":1,
				 "props":{"regions":[{"name":"역삼동"}]},"supersedes":[],"fallbackText":"추천 지역 1곳"}"""
			.formatted(componentId);
	}

	private JsonNode read(ResultActions response) throws Exception {
		return jsonMapper.readTree(response.andReturn().getResponse().getContentAsString());
	}

	private static String newId(String prefix) {
		return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 26).toUpperCase();
	}

}
