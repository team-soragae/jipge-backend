package com.soragae.jipge.domain.conversation.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.soragae.jipge.domain.auth.service.AuthSessionService;
import com.soragae.jipge.domain.auth.token.DeviceSessionStore;
import com.soragae.jipge.domain.conversation.entity.Conversation;
import com.soragae.jipge.domain.conversation.entity.Pin;
import com.soragae.jipge.domain.conversation.repository.ConversationRepository;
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
 * 대화 목록·상세·삭제와 첫 질문 기반 제목을 실제 필터 체인과 DB로 검증한다(REQ-060, jipge-infra DB·Valkey 필요).
 *
 * <p>FastAPI가 하는 일(턴 접수·완료 보고)은 테스트가 내부 API를 직접 호출해 대신한다. 값은 모두 합성 데이터이며, 만든
 * 회원을 지우면 대화와 핀이 함께 지워진다(ON DELETE CASCADE).
 */
@SpringBootTest
@AutoConfigureMockMvc
class ConversationListFlowTest {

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
	private ConversationRepository conversationRepository;

	@Autowired
	private PinRepository pinRepository;

	private final List<Long> createdMemberIds = new ArrayList<>();

	@AfterEach
	void cleanUp() {
		createdMemberIds.forEach(deviceSessionStore::deleteAll);
		memberRepository.deleteAllById(createdMemberIds);
	}

	@Test
	void 대화_목록은_마지막_메시지가_최근인_순서이고_커서로_이어_읽는다() throws Exception {
		// given: 대화 셋에 질문하고, 가장 먼저 만든 대화에 마지막으로 질문한다
		Cookie session = loginActiveMember();
		String first = createConversation(session);
		String second = createConversation(session);
		String third = createConversation(session);
		accept(session, second, "cm-1", "두 번째 질문").andExpect(status().isCreated());
		accept(session, third, "cm-1", "세 번째 질문").andExpect(status().isCreated());
		accept(session, first, "cm-1", "강남 근처 월세 추천해줘").andExpect(status().isCreated());

		// when
		JsonNode page = read(mockMvc.perform(get("/api/v1/conversations?size=2").cookie(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(2))
			.andExpect(jsonPath("$.items[0].id").value(first))
			.andExpect(jsonPath("$.items[0].title").value("강남 근처 월세 추천해줘"))
			.andExpect(jsonPath("$.items[0].lastMessageAt").isNotEmpty())
			.andExpect(jsonPath("$.items[1].id").value(third))
			.andExpect(jsonPath("$.items[1].title").value("세 번째 질문"))
			.andExpect(jsonPath("$.nextCursor").isNotEmpty()));

		// then: 다음 쪽은 남은 대화 하나이고 더 읽을 것이 없다
		mockMvc.perform(get("/api/v1/conversations?size=2").param("cursor", page.get("nextCursor").asString())
			.cookie(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.items[0].id").value(second))
			.andExpect(jsonPath("$.nextCursor").isEmpty());
	}

	@Test
	void 조건_카드만_제출한_대화는_제목_없이_보이고_아무것도_보내지_않은_대화는_보이지_않는다() throws Exception {
		// given: 새 대화 화면만 연 대화와, 조건 입력 카드를 제출한 대화
		Cookie session = loginActiveMember();
		String submitted = createConversation(session);
		createConversation(session);
		mockMvc
			.perform(post("/internal/v1/conversations/{id}/turns", submitted)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + session.getValue())
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"clientMessageId":"cm-1","input":{"type":"onboarding","expectedStateVersion":0,
						 "conditions":{"budget":{"monthlyRentMaxKrw":600000}}}}"""))
			.andExpect(status().isCreated());

		// when & then: 빈 대화는 쪽을 나눌 때도 세지 않는다
		mockMvc.perform(get("/api/v1/conversations?size=1").cookie(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.items[0].id").value(submitted))
			.andExpect(jsonPath("$.items[0].title").isEmpty())
			.andExpect(jsonPath("$.nextCursor").isEmpty());
	}

	@Test
	void 대화가_없으면_빈_목록이고_다른_회원의_대화는_보이지_않는다() throws Exception {
		// given
		Cookie session = loginActiveMember();
		Cookie other = loginActiveMember();
		accept(other, createConversation(other), "cm-1", "질문").andExpect(status().isCreated());

		// when & then: size를 보내지 않으면 기본 개수로 읽는다
		mockMvc.perform(get("/api/v1/conversations").cookie(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items").isEmpty())
			.andExpect(jsonPath("$.nextCursor").isEmpty());
	}

	@Test
	void 제목은_첫_질문으로_만들고_이후_질문은_제목을_바꾸지_않는다() throws Exception {
		// given
		Cookie session = loginActiveMember();
		String conversationId = createConversation(session);
		String question = "강남 근처 월세 60만 원 이하로 추천해줘";

		// when
		String turnId = turnIdOf(accept(session, conversationId, "cm-1", question));
		complete(turnId, EMPTY_STATE).andExpect(status().isOk());
		accept(session, conversationId, "cm-2", "다른 질문").andExpect(status().isCreated());

		// then
		mockMvc.perform(get("/api/v1/conversations/{id}", conversationId).cookie(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.title").value(question));
	}

	@Test
	void 첫_질문이_제목_컬럼보다_길면_저장할_수_있는_만큼만_제목으로_쓴다() throws Exception {
		// given: 이모지는 UTF-16으로 두 칸이지만 한 글자로 센다
		Cookie session = loginActiveMember();
		String conversationId = createConversation(session);
		String question = "🏠".repeat(Conversation.TITLE_MAX_LENGTH) + "뒤는 제목에 들어가지 않는다";

		// when
		accept(session, conversationId, "cm-1", question).andExpect(status().isCreated());

		// then
		mockMvc.perform(get("/api/v1/conversations/{id}", conversationId).cookie(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.title").value("🏠".repeat(Conversation.TITLE_MAX_LENGTH)));
	}

	@Test
	void 대화_상세는_제목과_현재_조건과_조건_버전을_준다() throws Exception {
		// given: 조건이 바뀐 완료 보고로 조건 버전이 1이 된다
		Cookie session = loginActiveMember();
		String conversationId = createConversation(session);
		String turnId = turnIdOf(accept(session, conversationId, "cm-1", "월세 60 이하"));
		String state = """
				{"conditions":{"budget":{"monthlyRentMaxKrw":600000},"income":{"householdMonthlyKrw":2512345}},
				 "shownResults":[],"pendingQuestion":null,"summary":null,"profileSaveAsked":[]}""";
		complete(turnId, state).andExpect(status().isOk()).andExpect(jsonPath("$.stateVersion").value(1));

		// when & then: 암호화해 저장한 소득도 원래 값으로 돌려준다
		mockMvc.perform(get("/api/v1/conversations/{id}", conversationId).cookie(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(conversationId))
			.andExpect(jsonPath("$.title").value("월세 60 이하"))
			.andExpect(jsonPath("$.stateVersion").value(1))
			.andExpect(jsonPath("$.state.conditions.budget.monthlyRentMaxKrw").value(600000))
			.andExpect(jsonPath("$.state.conditions.income.householdMonthlyKrw").value(2512345))
			.andExpect(jsonPath("$.state.profileSaveAsked").isArray())
			.andExpect(jsonPath("$.lastMessageAt").isNotEmpty());
	}

	@Test
	void 다른_회원의_대화는_조회하거나_삭제할_수_없다() throws Exception {
		// given
		Cookie owner = loginActiveMember();
		String conversationId = createConversation(owner);
		Cookie other = loginActiveMember();

		// when & then
		mockMvc.perform(get("/api/v1/conversations/{id}", conversationId).cookie(other))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("FORBIDDEN_RESOURCE"));
		mockMvc.perform(delete("/api/v1/conversations/{id}", conversationId).cookie(other))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("FORBIDDEN_RESOURCE"));
		mockMvc.perform(get("/api/v1/conversations/{id}", "c_NOTEXISTS").cookie(other))
			.andExpect(status().isNotFound());
		mockMvc.perform(delete("/api/v1/conversations/{id}", "c_NOTEXISTS").cookie(other))
			.andExpect(status().isNotFound());
		// 거부된 삭제는 대화를 바꾸지 않는다
		mockMvc.perform(get("/api/v1/conversations/{id}", conversationId).cookie(owner)).andExpect(status().isOk());
	}

	@Test
	void 대화를_삭제하면_목록과_조회에서_사라지고_그_대화의_핀도_지워진다() throws Exception {
		// given: 카드가 있는 대화와 그 카드를 고정한 핀, 그리고 남겨 둘 다른 대화
		Cookie session = loginActiveMember();
		long memberId = createdMemberIds.getLast();
		String conversationId = createConversation(session);
		String kept = createConversation(session);
		accept(session, kept, "cm-1", "남겨 둘 질문").andExpect(status().isCreated());
		String componentId = newId("cmp_");
		complete(turnIdOf(accept(session, conversationId, "cm-1", "지역 추천해줘")), EMPTY_STATE, card(componentId))
			.andExpect(status().isOk());
		pinRepository.save(new Pin(memberId, componentId, Instant.now()));

		// when
		mockMvc.perform(delete("/api/v1/conversations/{id}", conversationId).cookie(session))
			.andExpect(status().isNoContent());

		// then
		assertThat(pinRepository.findAll()).noneMatch((pin) -> pin.getMemberId() == memberId);
		mockMvc.perform(get("/api/v1/conversations").cookie(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.items[0].id").value(kept));
		mockMvc.perform(get("/api/v1/conversations/{id}", conversationId).cookie(session))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
		mockMvc.perform(get("/api/v1/conversations/{id}/messages", conversationId).cookie(session))
			.andExpect(status().isNotFound());
		accept(session, conversationId, "cm-2", "삭제한 대화에 질문").andExpect(status().isNotFound());
		// 이미 삭제한 대화를 다시 삭제하면 없는 대화다
		mockMvc.perform(delete("/api/v1/conversations/{id}", conversationId).cookie(session))
			.andExpect(status().isNotFound());
		// 행은 삭제 표시만 하고 남긴다(7일 뒤 배치가 지운다)
		assertThat(conversationRepository.findById(conversationId)).isPresent()
			.get()
			.satisfies((conversation) -> assertThat(conversation.isActive()).isFalse());
	}

	@Test
	void 목록의_size와_cursor가_잘못되면_거부한다() throws Exception {
		Cookie session = loginActiveMember();

		for (String query : List.of("size=0", "size=-1", "size=101", "size=abc", "cursor=not-a-cursor")) {
			mockMvc.perform(get("/api/v1/conversations?" + query).cookie(session))
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		}
	}

	@Test
	void 목록의_size는_100까지_받는다() throws Exception {
		Cookie session = loginActiveMember();
		accept(session, createConversation(session), "cm-1", "질문").andExpect(status().isCreated());

		mockMvc.perform(get("/api/v1/conversations?size=100").cookie(session))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.nextCursor").isEmpty());
	}

	@Test
	void 로그인하지_않았거나_약관_동의_전이면_목록_상세_삭제를_쓸_수_없다() throws Exception {
		// given
		String conversationId = createConversation(loginActiveMember());
		Cookie pending = login(MemberStatus.PENDING);

		// when & then
		mockMvc.perform(get("/api/v1/conversations"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("LOGIN_REQUIRED"));
		mockMvc.perform(get("/api/v1/conversations/{id}", conversationId))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("LOGIN_REQUIRED"));
		mockMvc.perform(delete("/api/v1/conversations/{id}", conversationId))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("LOGIN_REQUIRED"));
		mockMvc.perform(get("/api/v1/conversations").cookie(pending))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("TERMS_REQUIRED"));
		mockMvc.perform(delete("/api/v1/conversations/{id}", conversationId).cookie(pending))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("TERMS_REQUIRED"));
	}

	private Cookie loginActiveMember() {
		return login(MemberStatus.ACTIVE);
	}

	/** 합성 계정으로 회원을 가입시키고 로그인 상태를 만든다. */
	private Cookie login(MemberStatus status) {
		LoginMember registered = memberRegistrationService.register(new SocialAccount(AuthProvider.GOOGLE,
				"conversation-list-test-" + UUID.randomUUID(), "집게 테스트", null, null));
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
