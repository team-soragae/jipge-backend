package com.soragae.jipge.domain.conversation.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Objects;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import tools.jackson.databind.json.JsonMapper;

/**
 * 턴 접수가 하루 질문 상한을 지키는지 검증한다(jipge-infra DB·Valkey 필요). 상한은 2회로 줄여 쓰고, 값은 모두 합성
 * 데이터다.
 */
@SpringBootTest(properties = "jipge.quota.member-daily=2")
@AutoConfigureMockMvc
class DailyQuotaFlowTest {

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

	private long memberId;

	private String jwt;

	private String conversationId;

	@BeforeEach
	void setUp() throws Exception {
		LoginMember registered = memberRegistrationService.register(new SocialAccount(AuthProvider.GOOGLE,
				"daily-quota-test-" + UUID.randomUUID(), "집게 테스트", null, null));
		memberId = registered.memberId();
		Member member = memberRepository.findById(memberId).orElseThrow();
		member.activate();
		memberRepository.save(member);
		MockHttpServletResponse response = new MockHttpServletResponse();
		authSessionService.start(new MockHttpServletRequest(), response, memberId, registered.role(),
				MemberStatus.ACTIVE);
		jwt = Objects.requireNonNull(response.getCookie("__Host-session")).getValue();
		conversationId = read(mockMvc
			.perform(post("/api/v1/conversations").cookie(Objects.requireNonNull(response.getCookie("__Host-session")))),
				"conversationId");
	}

	@AfterEach
	void cleanUp() {
		deviceSessionStore.deleteAll(memberId);
		memberRepository.deleteById(memberId);
	}

	@Test
	void 상한을_넘으면_429와_자정까지_남은_시간을_주고_턴을_남기지_않는다() throws Exception {
		complete(read(accept("cm-1", "첫 질문"), "turnId"));
		complete(read(accept("cm-2", "두 번째 질문"), "turnId"));

		String retryAfter = accept("cm-3", "세 번째 질문").andExpect(status().isTooManyRequests())
			.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"))
			.andExpect(jsonPath("$.detail").value("오늘 질문 가능 횟수를 모두 사용했어요. 내일 다시 이용해주세요."))
			.andReturn()
			.getResponse()
			.getHeader(HttpHeaders.RETRY_AFTER);

		assertThat(Long.parseLong(Objects.requireNonNull(retryAfter))).isBetween(1L, 86_400L);
		assertThat(turnCount()).isEqualTo(2);
		expectUsedToday(2);
	}

	@Test
	void 접수한_턴은_실패해도_1회로_센다() throws Exception {
		String turnId = read(accept("cm-1", "첫 질문"), "turnId");
		mockMvc
			.perform(post("/internal/v1/turns/{id}/fail", turnId).contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"code":"AI_FAILED"}"""))
			.andExpect(status().isOk());

		expectUsedToday(1);
	}

	@Test
	void 같은_요청을_다시_보내면_세지_않고_상한을_다_써도_처음_턴을_돌려준다() throws Exception {
		complete(read(accept("cm-1", "첫 질문"), "turnId"));
		String turnId = read(accept("cm-2", "두 번째 질문"), "turnId");

		assertThat(read(accept("cm-2", "두 번째 질문"), "turnId")).isEqualTo(turnId);
		expectUsedToday(2);
	}

	@Test
	void 거부한_요청은_세지_않는다() throws Exception {
		accept("cm-0", " ").andExpect(status().isUnprocessableContent());
		expectUsedToday(0);

		accept("cm-1", "첫 질문").andExpect(status().isCreated());
		accept("cm-2", "답변 중에 보낸 질문").andExpect(status().isConflict());
		expectUsedToday(1);
	}

	@Test
	void 저장에_실패한_요청은_세지_않는다() throws Exception {
		// PostgreSQL은 text에 NUL 문자를 저장하지 못한다
		accept("cm-1", "질문\0").andExpect(status().is5xxServerError());

		assertThat(turnCount()).isZero();
		expectUsedToday(0);
	}

	private void complete(String turnId) throws Exception {
		mockMvc
			.perform(post("/internal/v1/turns/{id}/complete", turnId).contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"assistantMessage":"답변","components":[],"results":[],"supersedes":[],"baseStateVersion":0,
						 "state":{"conditions":{},"shownResults":[],"pendingQuestion":null,"summary":null,
						 "profileSaveAsked":[]},"trace":{},"timings":{}}"""))
			.andExpect(status().isOk());
	}

	private void expectUsedToday(int expected) throws Exception {
		mockMvc.perform(get("/api/v1/me").cookie(new Cookie("__Host-session", jwt)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.usage.dailyLimit").value(2))
			.andExpect(jsonPath("$.usage.usedToday").value(expected));
	}

	private ResultActions accept(String clientMessageId, String text) throws Exception {
		String body = jsonMapper.writeValueAsString(jsonMapper.createObjectNode()
			.put("clientMessageId", clientMessageId)
			.set("input", jsonMapper.createObjectNode().put("type", "message").put("text", text)));
		return mockMvc.perform(post("/internal/v1/conversations/{id}/turns", conversationId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt)
			.contentType(MediaType.APPLICATION_JSON)
			.content(body));
	}

	private String read(ResultActions created, String field) throws Exception {
		String body = created.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
		return jsonMapper.readTree(body).get(field).asString();
	}

	private Integer turnCount() {
		return jdbcTemplate.queryForObject("SELECT count(*) FROM turns WHERE conversation_id = ?", Integer.class,
				conversationId);
	}

}
