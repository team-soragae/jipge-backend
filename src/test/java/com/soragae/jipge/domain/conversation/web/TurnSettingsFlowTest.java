package com.soragae.jipge.domain.conversation.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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

import tools.jackson.databind.json.JsonMapper;

/**
 * 턴 제한 시간과 최근 턴 수가 설정값대로 동작하는지 검증한다(jipge-infra DB·Valkey 필요). 코드에 고정된 값이 아님을
 * 확인하려고 기본값과 다른 값을 쓴다. 값은 모두 합성 데이터다.
 */
@SpringBootTest(properties = { "jipge.conversation.running-turn-timeout=10m", "jipge.conversation.recent-turns=1" })
@AutoConfigureMockMvc
class TurnSettingsFlowTest {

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
				"turn-settings-test-" + UUID.randomUUID(), "집게 테스트", null, null));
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
	void 제한_시간이_지난_실행_중_턴만_중단하고_새_턴을_접수한다() throws Exception {
		String turnId = read(accept("cm-1", "첫 질문"), "turnId");

		startedAgo(turnId, "9 minutes");
		accept("cm-2", "두 번째 질문").andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("TURN_IN_PROGRESS"));
		assertThat(statusOf(turnId)).isEqualTo("RUNNING");

		startedAgo(turnId, "11 minutes");
		accept("cm-2", "두 번째 질문").andExpect(status().isCreated());
		assertThat(statusOf(turnId)).isEqualTo("INTERRUPTED");
	}

	@Test
	void 접수_응답에는_설정한_수만큼의_최근_턴만_담는다() throws Exception {
		for (String text : new String[] { "첫 질문", "두 번째 질문" }) {
			String turnId = read(accept(text, text), "turnId");
			mockMvc
				.perform(post("/internal/v1/turns/{id}/complete", turnId).contentType(MediaType.APPLICATION_JSON)
					.content("""
							{"assistantMessage":"답변","components":[],"results":[],"supersedes":[],"baseStateVersion":0,
							 "state":{"conditions":{},"shownResults":[],"pendingQuestion":null,"summary":null,
							 "profileSaveAsked":[]},"trace":{},"timings":{}}"""))
				.andExpect(status().isOk());
		}

		accept("cm-3", "세 번째 질문").andExpect(status().isCreated())
			.andExpect(jsonPath("$.recentMessages.length()").value(2))
			.andExpect(jsonPath("$.recentMessages[0].content").value("두 번째 질문"));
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

	private void startedAgo(String turnId, String interval) {
		jdbcTemplate.update("UPDATE turns SET started_at = now() - CAST(? AS interval) WHERE id = ?", interval, turnId);
	}

	private String statusOf(String turnId) {
		return jdbcTemplate.queryForObject("SELECT status FROM turns WHERE id = ?", String.class, turnId);
	}

}
