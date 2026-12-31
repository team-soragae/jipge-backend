package com.soragae.jipge.domain.conversation.web;

import static com.soragae.jipge.domain.conversation.web.GuestTestClient.EMPTY_STATE;
import static com.soragae.jipge.domain.conversation.web.GuestTestClient.card;
import static com.soragae.jipge.domain.conversation.web.GuestTestClient.newId;
import static com.soragae.jipge.domain.conversation.web.GuestTestClient.result;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import com.soragae.jipge.domain.auth.service.AuthSessionService;
import com.soragae.jipge.domain.auth.service.GuestLoginMigrator;
import com.soragae.jipge.domain.auth.token.DeviceSessionStore;
import com.soragae.jipge.domain.conversation.store.GuestConversationStore;
import com.soragae.jipge.domain.member.dto.LoginMember;
import com.soragae.jipge.domain.member.dto.SocialAccount;
import com.soragae.jipge.domain.member.entity.AuthProvider;
import com.soragae.jipge.domain.member.entity.Member;
import com.soragae.jipge.domain.member.entity.MemberStatus;
import com.soragae.jipge.domain.member.repository.MemberRepository;
import com.soragae.jipge.domain.member.service.MemberRegistrationService;
import com.soragae.jipge.global.crypto.IpHasher;

import jakarta.servlet.http.Cookie;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** 로그인할 때 비회원 대화를 회원 계정으로 옮기는 과정을 실제 DB와 Valkey로 검증한다(jipge-infra DB·Valkey 필요). */
@SpringBootTest(properties = "jipge.guest.enabled=true")
@AutoConfigureMockMvc
class GuestMigrationFlowTest {

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JsonMapper jsonMapper;

	@Autowired
	private StringRedisTemplate redisTemplate;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private IpHasher ipHasher;

	@Autowired
	private GuestLoginMigrator migrator;

	@Autowired
	private MemberRegistrationService memberRegistrationService;

	@Autowired
	private AuthSessionService authSessionService;

	@Autowired
	private DeviceSessionStore deviceSessionStore;

	@Autowired
	private MemberRepository memberRepository;

	@MockitoSpyBean
	private GuestConversationStore store;

	private final List<Long> memberIds = new ArrayList<>();

	private GuestTestClient client;

	@BeforeEach
	void setUp() {
		client = new GuestTestClient(mockMvc, jsonMapper, redisTemplate);
	}

	@AfterEach
	void cleanUp() {
		client.cleanUp(ipHasher.hash(client.ip));
		memberIds.forEach(deviceSessionStore::deleteAll);
		memberRepository.deleteAllById(memberIds);
	}

	@Test
	void 마지막으로_질문한_대화를_그대로_옮기고_회원으로_이어서_질문할_수_있다() throws Exception {
		// given: 대화 두 개 중 두 번째에 마지막으로 질문했다. 카드는 이전 카드를 대신했고 소득 조건이 있다
		Cookie guest = client.startSession();
		String older = client.createConversation(guest);
		client.complete(client.acceptedTurnId(guest, older, "cm-0"), "옛 답변").andExpect(status().isOk());
		String moved = client.createConversation(guest);
		String[] cards = { newId("cmp_"), newId("cmp_"), newId("cmp_") };
		String resultId = newId("res_");
		String state = EMPTY_STATE.replace("\"conditions\":{}",
				"\"conditions\":{\"income\":{\"householdMonthlyKrw\":2512345}}");
		client.complete(client.acceptedTurnId(guest, moved, "cm-1"), "답변 1", state, 0,
				"[" + card(cards[0], resultId, "[]") + "]", "[" + result(resultId) + "]").andExpect(status().isOk());
		client.complete(client.acceptedTurnId(guest, moved, "cm-2"), "답변 2", state, 1,
				"[" + card(cards[1], resultId, "[\"" + cards[0] + "\"]") + "," + card(cards[2], resultId, "[\"" + cards[1]
						+ "\"]") + "]",
				"[]").andExpect(status().isOk());
		client.createConversation(guest);
		JsonNode detail = client.read(client.getAs(guest, "/api/v1/conversations/{id}", moved));
		JsonNode messages = client.read(client.getAs(guest, "/api/v1/conversations/{id}/messages", moved));
		JsonNode result = client.read(client.getAs(guest, "/api/v1/results/{id}", resultId));

		// when
		long memberId = register(MemberStatus.ACTIVE);
		Cookie session = login(memberId, MemberStatus.ACTIVE);
		migrator.moveConversation(requestWith(guest), memberId, "/");

		// then: 회원으로 조회한 값이 비회원일 때와 같고 목록에 보인다
		assertThat(withoutNanos(client.read(client.getAs(session, "/api/v1/conversations/{id}", moved)), "lastMessageAt"))
			.isEqualTo(withoutNanos(detail, "lastMessageAt"));
		assertThat(client.read(client.getAs(session, "/api/v1/conversations/{id}/messages", moved))).isEqualTo(messages);
		assertThat(withoutNanos(client.read(client.getAs(session, "/api/v1/results/{id}", resultId)), "createdAt"))
			.isEqualTo(withoutNanos(result, "createdAt"));
		client.getAs(session, "/api/v1/conversations").andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.items[0].id").value(moved));
		assertThat(jdbcTemplate.queryForList(
				"SELECT superseded_by FROM ui_components WHERE conversation_id = ? ORDER BY seq", String.class, moved))
			.containsExactly(cards[1], cards[2], null);
		assertThat(jdbcTemplate.queryForObject("SELECT state::text FROM conversations WHERE id = ?", String.class,
				moved)).contains("enc:").doesNotContain("2512345");

		// 옮긴 대화는 비회원에게 더 보이지 않고, 나머지 대화와 질문 수는 남는다
		client.getAs(guest, "/api/v1/conversations/{id}", moved).andExpect(status().isNotFound());
		client.getAs(guest, "/api/v1/results/{id}", resultId).andExpect(status().isNotFound());
		client.getAs(guest, "/api/v1/conversations/{id}", older).andExpect(status().isOk());
		assertThat(client.questionsUsed(guest)).isEqualTo(3);

		// 이어서 질문하고 완료할 수 있다
		JsonNode turn = client.read(mockMvc
			.perform(post("/internal/v1/conversations/{id}/turns", moved)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + session.getValue())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"clientMessageId\":\"cm-3\",\"input\":{\"type\":\"message\",\"text\":\"이어서\"}}"))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.subject.type").value("MEMBER"))
			.andExpect(jsonPath("$.recentMessages.length()").value(4)));
		client.complete(turn.get("turnId").asString(), "이어진 답변", state, 1, "[]", "[]").andExpect(status().isOk());

		// 다시 로그인해도 달라지지 않는다
		migrator.moveConversation(requestWith(guest), memberId, "/");
		client.getAs(session, "/api/v1/conversations").andExpect(jsonPath("$.items.length()").value(1));
	}

	@Test
	void 보고_있던_대화가_있으면_마지막으로_질문한_대화_대신_그_대화를_옮긴다() throws Exception {
		Cookie guest = client.startSession();
		String viewed = client.createConversation(guest);
		client.complete(client.acceptedTurnId(guest, viewed, "cm-1"), "답변").andExpect(status().isOk());
		String latest = client.createConversation(guest);
		client.complete(client.acceptedTurnId(guest, latest, "cm-2"), "답변").andExpect(status().isOk());
		long memberId = register(MemberStatus.ACTIVE);

		migrator.moveConversation(requestWith(guest), memberId, "/chat/" + viewed);

		assertThat(messageCount(viewed)).isEqualTo(2);
		assertThat(messageCount(latest)).isZero();
		client.getAs(guest, "/api/v1/conversations/{id}", latest).andExpect(status().isOk());
	}

	@Test
	void 보고_있던_대화가_비었거나_본인_것이_아니면_마지막으로_질문한_대화를_옮긴다() throws Exception {
		Cookie stranger = client.startSession();
		String others = client.createConversation(stranger);
		client.complete(client.acceptedTurnId(stranger, others, "cm-1"), "답변").andExpect(status().isOk());

		for (boolean viewsOthers : new boolean[] { true, false }) {
			Cookie guest = client.startSession();
			String asked = client.createConversation(guest);
			client.complete(client.acceptedTurnId(guest, asked, "cm-1"), "답변").andExpect(status().isOk());
			String viewed = viewsOthers ? others : client.createConversation(guest);

			migrator.moveConversation(requestWith(guest), register(MemberStatus.ACTIVE), "/chat/" + viewed);

			assertThat(messageCount(asked)).isEqualTo(2);
		}
		assertThat(messageCount(others)).isZero();
		client.getAs(stranger, "/api/v1/conversations/{id}", others).andExpect(status().isOk());
	}

	@Test
	void 실행_중인_턴은_중단_처리해_옮기고_횟수를_돌려주며_늦은_완료_보고를_저장하지_않는다() throws Exception {
		Cookie guest = client.startSession();
		String conversationId = client.createConversation(guest);
		String turnId = client.acceptedTurnId(guest, conversationId, "cm-1");
		long memberId = register(MemberStatus.PENDING);

		// 약관 동의 전 회원도 옮긴다
		migrator.moveConversation(requestWith(guest), memberId, "/");

		assertThat(jdbcTemplate.queryForObject("SELECT status FROM turns WHERE id = ?", String.class, turnId))
			.isEqualTo("INTERRUPTED");
		assertThat(jdbcTemplate.queryForObject("SELECT member_id FROM conversations WHERE id = ?", Long.class,
				conversationId)).isEqualTo(memberId);
		assertThat(client.questionsUsed(guest)).isZero();
		client.complete(turnId, "늦은 답변").andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("TURN_NOT_RUNNING"));
		client.fail(turnId).andExpect(status().isOk());
		assertThat(messageCount(conversationId)).isEqualTo(1);
	}

	@Test
	void DB에_저장하지_못하면_예외_없이_넘어가고_비회원_대화가_남는다() throws Exception {
		Cookie guest = client.startSession();
		String conversationId = client.createConversation(guest);
		client.complete(client.acceptedTurnId(guest, conversationId, "cm-1"), "답변").andExpect(status().isOk());

		// 없는 회원이라 외래 키 오류로 DB 저장이 실패한다
		assertThatCode(() -> migrator.moveConversation(requestWith(guest), -1, "/")).doesNotThrowAnyException();

		client.getAs(guest, "/api/v1/conversations/{id}/messages", conversationId)
			.andExpect(jsonPath("$.messages.length()").value(2));
		assertThat(messageCount(conversationId)).isZero();
		long memberId = register(MemberStatus.ACTIVE);
		migrator.moveConversation(requestWith(guest), memberId, "/");
		assertThat(messageCount(conversationId)).isEqualTo(2);
	}

	@Test
	void 키를_지우지_못했으면_다음_로그인_때_지운다() throws Exception {
		Cookie guest = client.startSession();
		String conversationId = client.createConversation(guest);
		client.complete(client.acceptedTurnId(guest, conversationId, "cm-1"), "답변").andExpect(status().isOk());
		long memberId = register(MemberStatus.ACTIVE);
		doThrow(new QueryTimeoutException("timeout")).when(store).deleteMoved(any());
		migrator.moveConversation(requestWith(guest), memberId, "/");
		assertThat(messageCount(conversationId)).isEqualTo(2);
		reset(store);

		migrator.moveConversation(requestWith(guest), memberId, "/");

		client.getAs(guest, "/api/v1/conversations/{id}", conversationId).andExpect(status().isNotFound());
		assertThat(messageCount(conversationId)).isEqualTo(2);
	}

	@Test
	void 쿠키가_없거나_만료되었거나_질문한_적이_없으면_옮기지_않는다() throws Exception {
		long memberId = register(MemberStatus.ACTIVE);
		Cookie unused = client.startSession();
		client.createConversation(unused);

		migrator.moveConversation(new MockHttpServletRequest(), memberId, "/");
		migrator.moveConversation(requestWith(new Cookie(GuestTestClient.GUEST_COOKIE, "g_*")), memberId, "/");
		migrator.moveConversation(requestWith(unused), memberId, "/");

		assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM conversations WHERE member_id = ?", Integer.class,
				memberId)).isZero();
	}

	/** DB는 시각을 마이크로초까지만 저장하므로 밀리초로 맞춰 비교한다. */
	private static JsonNode withoutNanos(JsonNode node, String field) {
		long millis = Instant.parse(node.get(field).asString()).plusNanos(500).toEpochMilli();
		return ((ObjectNode) node).put(field, millis);
	}

	private static MockHttpServletRequest requestWith(Cookie guest) {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.setCookies(guest);
		return request;
	}

	private int messageCount(String conversationId) {
		return Objects.requireNonNull(jdbcTemplate
			.queryForObject("SELECT count(*) FROM messages WHERE conversation_id = ?", Integer.class, conversationId));
	}

	private long register(MemberStatus status) {
		LoginMember registered = memberRegistrationService.register(new SocialAccount(AuthProvider.GOOGLE,
				"guest-move-test-" + UUID.randomUUID(), "집게 테스트", null, null));
		memberIds.add(registered.memberId());
		if (status == MemberStatus.ACTIVE) {
			Member member = memberRepository.findById(registered.memberId()).orElseThrow();
			member.activate();
			memberRepository.save(member);
		}
		return registered.memberId();
	}

	private Cookie login(long memberId, MemberStatus status) {
		MockHttpServletResponse response = new MockHttpServletResponse();
		authSessionService.start(new MockHttpServletRequest(), response, memberId,
				memberRepository.findById(memberId).orElseThrow().getRole(), status);
		return Objects.requireNonNull(response.getCookie("__Host-session"));
	}

}
