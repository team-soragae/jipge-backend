package com.soragae.jipge.domain.member.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.LinkedHashMap;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.soragae.jipge.domain.auth.service.AuthSessionService;
import com.soragae.jipge.domain.auth.token.DeviceSessionStore;
import com.soragae.jipge.domain.member.dto.ConsentRequest.Agreement;
import com.soragae.jipge.domain.member.dto.LoginMember;
import com.soragae.jipge.domain.member.dto.SocialAccount;
import com.soragae.jipge.domain.member.entity.AuthProvider;
import com.soragae.jipge.domain.member.entity.Member;
import com.soragae.jipge.domain.member.repository.MemberRepository;
import com.soragae.jipge.domain.member.service.ConsentService;
import com.soragae.jipge.domain.member.service.MemberRegistrationService;
import com.soragae.jipge.domain.member.service.MemberWithdrawalService;

import jakarta.servlet.http.Cookie;
import tools.jackson.databind.json.JsonMapper;

/**
 * 탈퇴하면 대화만 익명으로 남고 회원 데이터와 로그인 상태가 모두 지워지는지 실제 필터 체인과 DB로 검증한다(REQ-006, D-13. jipge-infra DB·Valkey
 * 필요). 값은 모두 합성 데이터다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class WithdrawalFlowTest {

	private static final String SESSION_COOKIE = "__Host-session";

	private static final String REFRESH_COOKIE = "__Secure-refresh";

	private static final String ME = "/api/v1/me";

	private static final String OF_CONVERSATION =
			"conversation_id IN (SELECT id FROM conversations WHERE member_id = ?)";

	/** 회원 데이터가 저장되는 테이블과, 그 회원의 행을 찾는 조건. */
	private static final Map<String, String> MEMBER_ROWS = Map.ofEntries(Map.entry("members", "id = ?"),
			Map.entry("member_profiles", "member_id = ?"), Map.entry("member_identities", "member_id = ?"),
			Map.entry("member_consents", "member_id = ?"), Map.entry("housing_profiles", "member_id = ?"),
			Map.entry("conversations", "member_id = ?"), Map.entry("analysis_results", "member_id = ?"),
			Map.entry("pins", "member_id = ?"), Map.entry("risk_analyses", "member_id = ?"),
			Map.entry("turns", OF_CONVERSATION), Map.entry("messages", OF_CONVERSATION),
			Map.entry("ui_components", OF_CONVERSATION));

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private JsonMapper jsonMapper;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private MemberRegistrationService memberRegistrationService;

	@Autowired
	private ConsentService consentService;

	@Autowired
	private AuthSessionService authSessionService;

	@Autowired
	private DeviceSessionStore deviceSessionStore;

	@Autowired
	private MemberRepository memberRepository;

	@Autowired
	private MemberWithdrawalService memberWithdrawalService;

	private final List<Long> createdMemberIds = new ArrayList<>();

	@AfterEach
	void cleanUp() {
		createdMemberIds.forEach(deviceSessionStore::deleteAll);
		memberRepository.deleteAllById(createdMemberIds.stream().filter(memberRepository::existsById).toList());
	}

	@Test
	void 탈퇴하면_대화만_익명으로_남고_나머지는_삭제되며_다른_회원의_데이터는_남는다() throws Exception {
		// given: 두 회원 모두 소득·자산, 대화, 카드, 핀, 위험분석 이력까지 가지고 있다
		long memberId = registerActive(newAccount());
		long otherId = registerActive(newAccount());
		SavedIds saved = fillMemberData(memberId);
		fillMemberData(otherId);
		Map<String, Integer> otherBefore = countRows(otherId);
		assertThat(countRows(memberId)).allSatisfy((table, count) -> assertThat(count).as(table).isPositive());

		// when
		mockMvc.perform(delete(ME).cookie(login(memberId).session())).andExpect(status().isNoContent());

		// then: 탈퇴한 회원의 번호로는 아무것도 찾을 수 없다
		long anonymousId = ownerOf(saved.conversationId());
		createdMemberIds.add(anonymousId);
		assertThat(anonymousId).isNotIn(memberId, otherId);
		assertThat(countRows(memberId)).allSatisfy((table, count) -> assertThat(count).as(table).isZero());
		// 대화와 대화에서 만든 결과만 남고 개인정보, 핀, 위험분석 이력은 남지 않는다
		assertThat(countRows(anonymousId)).containsAllEntriesOf(Map.ofEntries(Map.entry("members", 1),
				Map.entry("member_profiles", 0), Map.entry("member_identities", 0), Map.entry("member_consents", 0),
				Map.entry("housing_profiles", 0), Map.entry("pins", 0), Map.entry("risk_analyses", 0),
				Map.entry("conversations", 1), Map.entry("turns", 1), Map.entry("messages", 2),
				Map.entry("ui_components", 2), Map.entry("analysis_results", 1)));
		assertThat(resultIdOf(saved.componentId())).isEqualTo(saved.chatResultId());
		assertThat(resultIdOf(saved.riskCardId())).isNull();
		assertThat(countById("analysis_results", saved.riskResultId())).isZero();
		assertThat(countRows(otherId)).isEqualTo(otherBefore);
	}

	@Test
	void 탈퇴하고_2주가_지나면_남긴_대화도_삭제한다() throws Exception {
		long memberId = registerActive(newAccount());
		SavedIds saved = fillMemberData(memberId);
		mockMvc.perform(delete(ME).cookie(login(memberId).session())).andExpect(status().isNoContent());
		long anonymousId = ownerOf(saved.conversationId());
		createdMemberIds.add(anonymousId);
		long activeId = registerActive(newAccount());
		backdate(activeId, "15 days");

		backdate(anonymousId, "13 days 23 hours");
		memberWithdrawalService.purgeExpired();
		assertThat(countById("conversations", saved.conversationId())).isEqualTo(1);

		backdate(anonymousId, "14 days 1 minute");
		memberWithdrawalService.purgeExpired();
		assertThat(countRows(anonymousId)).allSatisfy((table, count) -> assertThat(count).as(table).isZero());
		assertThat(countById("turns", saved.turnId())).isZero();
		assertThat(countById("ui_components", saved.componentId())).isZero();
		// 가입한 지 2주가 넘은 실제 회원은 지우지 않는다
		assertThat(memberRepository.existsById(activeId)).isTrue();
	}

	@Test
	void 대화가_없으면_익명_보관용_행을_만들지_않는다() throws Exception {
		long memberId = registerActive(newAccount());
		Cookie session = login(memberId).session();
		String countAnonymous = "SELECT count(*) FROM members m WHERE NOT EXISTS "
				+ "(SELECT 1 FROM member_identities i WHERE i.member_id = m.id)";
		Integer before = jdbcTemplate.queryForObject(countAnonymous, Integer.class);

		mockMvc.perform(delete(ME).cookie(session)).andExpect(status().isNoContent());

		assertThat(memberRepository.existsById(memberId)).isFalse();
		assertThat(jdbcTemplate.queryForObject(countAnonymous, Integer.class)).isEqualTo(before);
	}

	@Test
	void 탈퇴하면_쿠키를_지우고_모든_기기의_로그인을_끝낸다() throws Exception {
		// given: 기기 두 대에서 로그인했다
		long memberId = registerActive(newAccount());
		Login first = login(memberId);
		Login second = login(memberId);

		// when
		mockMvc.perform(delete(ME).cookie(first.session(), first.refresh()))
			.andExpect(status().isNoContent())
			.andExpect(cookie().maxAge(SESSION_COOKIE, 0))
			.andExpect(cookie().maxAge(REFRESH_COOKIE, 0));

		// then
		for (Login login : List.of(first, second)) {
			mockMvc.perform(get(ME).cookie(login.session()))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
			mockMvc.perform(post("/api/v1/auth/refresh").cookie(login.refresh()))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
		}
		assertThat(deviceSessionStore.deleteAll(memberId)).isZero();
	}

	@Test
	void 같은_구글_계정으로_다시_로그인하면_새_계정으로_가입된다() throws Exception {
		// given
		SocialAccount account = newAccount();
		long memberId = registerActive(account);
		mockMvc.perform(delete(ME).cookie(login(memberId).session())).andExpect(status().isNoContent());

		// when
		LoginMember rejoined = memberRegistrationService.register(account);
		createdMemberIds.add(rejoined.memberId());

		// then: 약관 동의부터 다시 시작한다
		assertThat(rejoined.memberId()).isNotEqualTo(memberId);
		mockMvc.perform(get(ME).cookie(login(rejoined.memberId()).session()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("PENDING"))
			.andExpect(jsonPath("$.onboardingCompleted").value(false));
	}

	@Test
	void 로그인하지_않았거나_약관_동의_전이면_탈퇴할_수_없다() throws Exception {
		// given
		LoginMember pending = memberRegistrationService.register(newAccount());
		createdMemberIds.add(pending.memberId());

		// when & then
		mockMvc.perform(delete(ME))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("LOGIN_REQUIRED"));
		mockMvc.perform(delete(ME).cookie(login(pending.memberId()).session()))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("TERMS_REQUIRED"));
		assertThat(memberRepository.existsById(pending.memberId())).isTrue();
	}

	private static SocialAccount newAccount() {
		return new SocialAccount(AuthProvider.GOOGLE, "withdraw-test-" + UUID.randomUUID(), "집게 테스트",
				"member@example.com", null);
	}

	/** 민감정보를 포함한 모든 약관에 동의해 가입을 마친 회원을 만든다. */
	private long registerActive(SocialAccount account) {
		long memberId = memberRegistrationService.register(account).memberId();
		createdMemberIds.add(memberId);
		consentService.agree(memberId,
				consentService.getTerms().stream().map((terms) -> new Agreement(terms.id(), true)).toList());
		return memberId;
	}

	private Login login(long memberId) {
		Member member = memberRepository.findById(memberId).orElseThrow();
		MockHttpServletResponse response = new MockHttpServletResponse();
		authSessionService.start(new MockHttpServletRequest(), response, memberId, member.getRole(),
				member.getStatus());
		return new Login(Objects.requireNonNull(response.getCookie(SESSION_COOKIE)),
				Objects.requireNonNull(response.getCookie(REFRESH_COOKIE)));
	}

	/** 프로필, 결과 카드가 있는 대화, 핀, 위험분석 이력을 저장한다. 핀 API는 아직 없어(#20) DB에 직접 넣는다. */
	private SavedIds fillMemberData(long memberId) throws Exception {
		Cookie session = login(memberId).session();
		send(put("/api/v1/me/profile").cookie(session),
				"{\"depositMax\":20000000,\"income\":30000000,\"assets\":10000000,\"expectedVersion\":0}")
			.andExpect(status().isOk());

		String conversationId = readField(
				mockMvc.perform(post("/api/v1/conversations").cookie(session)).andExpect(status().isCreated()),
				"conversationId");
		String turnId = readField(send(
				post("/internal/v1/conversations/{id}/turns", conversationId).header(HttpHeaders.AUTHORIZATION,
						"Bearer " + session.getValue()),
				"{\"clientMessageId\":\"cm-1\",\"input\":{\"type\":\"message\",\"text\":\"추천해줘\"}}")
			.andExpect(status().isCreated()), "turnId");
		String componentId = newId("cmp_");
		String chatResultId = newId("res_");
		send(post("/internal/v1/turns/{id}/complete", turnId), """
				{"assistantMessage":"추천 결과예요.","results":[%s],"supersedes":[],"baseStateVersion":0,
				 "components":[{"componentId":"%s","type":"RegionRecommendationCard","resultId":"%s",
				  "schemaVersion":1,"props":{"regions":[]},"supersedes":[],"fallbackText":"추천 지역"}],
				 "state":{"conditions":{},"shownResults":[],"pendingQuestion":null,"summary":null,
				  "profileSaveAsked":[]},"trace":{},"timings":{}}"""
			.formatted(result(chatResultId, "recommend_regions"), componentId, chatResultId))
			.andExpect(status().isOk());
		jdbcTemplate.update("INSERT INTO pins (member_id, component_id) VALUES (?, ?)", memberId, componentId);

		String riskResultId = newId("res_");
		send(post("/internal/v1/runs/complete"), """
				{"subject":{"type":"MEMBER","id":"%d"},"results":[%s],"conversationId":null,"components":[],
				 "riskAnalysis":{"resultId":"%s","addressMasked":"서울 마포구 월드컵로 999","deposit":30000000,
				  "issuedDate":"2026-12-15","overallLevel":"NO_SIGNAL","signalCount":0,"checkCount":0,
				  "unknownCount":0,"confirmedData":{}}}"""
			.formatted(memberId, result(riskResultId, "analyze_risk"), riskResultId))
			.andExpect(status().isCreated());
		// 대화에서 시작한 위험분석의 결과 카드. 대화 밖의 결과를 가리킨다
		String riskCardId = newId("cmp_");
		jdbcTemplate.update("""
				INSERT INTO ui_components (id, conversation_id, message_id, result_id, type, props, fallback_text, seq)
				SELECT ?, conversation_id, message_id, ?, 'RiskReportCard', '{}', '위험분석 결과', 2
				FROM ui_components WHERE id = ?""", riskCardId, riskResultId, componentId);
		return new SavedIds(conversationId, turnId, componentId, chatResultId, riskCardId, riskResultId);
	}

	private Map<String, Integer> countRows(long memberId) {
		Map<String, Integer> counts = new LinkedHashMap<>();
		MEMBER_ROWS.forEach((table, condition) -> counts.put(table, jdbcTemplate
			.queryForObject("SELECT count(*) FROM " + table + " WHERE " + condition, Integer.class, memberId)));
		return counts;
	}

	private long ownerOf(String conversationId) {
		return Objects.requireNonNull(jdbcTemplate.queryForObject("SELECT member_id FROM conversations WHERE id = ?",
				Long.class, conversationId));
	}

	private String resultIdOf(String componentId) {
		return jdbcTemplate.queryForObject("SELECT result_id FROM ui_components WHERE id = ?", String.class,
				componentId);
	}

	private void backdate(long memberId, String age) {
		jdbcTemplate.update("UPDATE members SET created_at = now() - CAST(? AS interval) WHERE id = ?", age, memberId);
	}

	private int countById(String table, String id) {
		return Objects.requireNonNull(
				jdbcTemplate.queryForObject("SELECT count(*) FROM " + table + " WHERE id = ?", Integer.class, id));
	}

	private ResultActions send(MockHttpServletRequestBuilder request, String body) throws Exception {
		return mockMvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private String readField(ResultActions response, String field) throws Exception {
		return jsonMapper.readTree(response.andReturn().getResponse().getContentAsString()).get(field).asString();
	}

	private static String result(String resultId, String tool) {
		return """
				{"resultId":"%s","tool":"%s","schemaVersion":1,"input":{"maxRent":600000},"output":{"regions":[]},
				 "isWhatIf":false,"ruleVersion":null,"dataVersion":"2026-11"}""".formatted(resultId, tool);
	}

	private static String newId(String prefix) {
		return prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 26).toUpperCase();
	}

	/** 한 번의 로그인으로 받은 쿠키. */
	private record Login(Cookie session, Cookie refresh) {
	}

	/** 회원 행이 지워진 뒤에도 하위 행이 남았는지 확인할 ID. */
	private record SavedIds(String conversationId, String turnId, String componentId, String chatResultId,
			String riskCardId, String riskResultId) {
	}

}
