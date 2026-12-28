package com.soragae.jipge.domain.conversation.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import com.soragae.jipge.domain.auth.service.AuthSessionService;
import com.soragae.jipge.domain.auth.token.DeviceSessionStore;
import com.soragae.jipge.domain.conversation.repository.RiskAnalysisRepository;
import com.soragae.jipge.domain.member.dto.LoginMember;
import com.soragae.jipge.domain.member.dto.SocialAccount;
import com.soragae.jipge.domain.member.entity.AuthProvider;
import com.soragae.jipge.domain.member.entity.Member;
import com.soragae.jipge.domain.member.entity.MemberStatus;
import com.soragae.jipge.domain.member.repository.MemberRepository;
import com.soragae.jipge.domain.member.service.MemberRegistrationService;

import com.jayway.jsonpath.JsonPath;

import jakarta.servlet.http.Cookie;

/**
 * 위험분석 이력 목록·상세 조회를 실제 필터 체인과 DB로 검증한다(jipge-infra DB·Valkey 필요).
 *
 * <p>이력은 실행 완료 보고(내부 API)로 만든다. 값은 모두 합성 데이터이며, 만든 회원을 지우면 이력도 지워진다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class RiskAnalysisFlowTest {

	private static final String SESSION_COOKIE = "__Host-session";

	private static final String PATH = "/api/v1/me/risk-analyses";

	private static final String ADDRESS = "서울 마포구 월드컵로 999, ○○아파트 101동 ****호";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private MemberRegistrationService memberRegistrationService;

	@Autowired
	private AuthSessionService authSessionService;

	@Autowired
	private DeviceSessionStore deviceSessionStore;

	@Autowired
	private MemberRepository memberRepository;

	@Autowired
	private RiskAnalysisRepository riskAnalysisRepository;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private final List<Long> createdMemberIds = new ArrayList<>();

	@AfterEach
	void cleanUp() {
		createdMemberIds.forEach(deviceSessionStore::deleteAll);
		memberRepository.deleteAllById(createdMemberIds);
	}

	@Test
	void 목록은_최근에_분석한_순으로_이어서_읽는다() throws Exception {
		// given: 두 번째와 세 번째는 분석 시각이 같다
		long memberId = registerActiveMember();
		long first = analyze(memberId, "2026-12-20T01:00:00Z");
		long second = analyze(memberId, "2026-12-21T01:00:00.123456Z");
		long third = analyze(memberId, "2026-12-21T01:00:00.123456Z");
		long fourth = analyze(memberId, "2026-12-22T01:00:00Z");
		analyze(registerActiveMember(), "2026-12-23T01:00:00Z");
		Cookie session = login(memberId);

		// when
		String page1 = list(session, null, 2);
		String page2 = list(session, JsonPath.read(page1, "$.nextCursor"), 1);
		String page3 = list(session, JsonPath.read(page2, "$.nextCursor"), 1);

		// then: 겹치거나 빠지지 않고 본인 이력만 나온다
		assertThat(ids(page1)).containsExactly(fourth, third);
		assertThat(ids(page2)).containsExactly(second);
		assertThat(ids(page3)).containsExactly(first);
		assertThat(JsonPath.<Object>read(page3, "$.nextCursor")).isNull();
	}

	@Test
	void 목록은_명세의_항목만_준다() throws Exception {
		// given
		long memberId = registerActiveMember();
		long id = analyze(memberId, "2026-12-20T01:00:00Z");

		// when & then
		mockMvc.perform(get(PATH).cookie(login(memberId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.items[0].length()").value(7))
			.andExpect(jsonPath("$.items[0].id").value(id))
			.andExpect(jsonPath("$.items[0].resultId").value(resultIdOf(id)))
			.andExpect(jsonPath("$.items[0].addressMasked").value(ADDRESS))
			.andExpect(jsonPath("$.items[0].deposit").value(30000000))
			.andExpect(jsonPath("$.items[0].issuedDate").value("2026-12-15"))
			.andExpect(jsonPath("$.items[0].overallLevel").value("CHECK_NEEDED"))
			.andExpect(jsonPath("$.items[0].createdAt").value("2026-12-20T01:00:00Z"))
			.andExpect(jsonPath("$.nextCursor").isEmpty());
	}

	@Test
	void 이력이_없으면_빈_목록이다() throws Exception {
		mockMvc.perform(get(PATH).cookie(login(registerActiveMember())))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items").isEmpty())
			.andExpect(jsonPath("$.nextCursor").isEmpty());
	}

	@Test
	void 목록의_size와_cursor가_잘못되면_거부한다() throws Exception {
		// given
		long memberId = registerActiveMember();
		analyze(memberId, "2026-12-20T01:00:00Z");
		Cookie session = login(memberId);

		// when & then
		for (String size : List.of("0", "-1", "abc")) {
			mockMvc.perform(get(PATH).param("size", size).cookie(session))
				.andExpect(status().isUnprocessableContent())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		}
		mockMvc.perform(get(PATH).param("cursor", "abc").cookie(session))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		// 아주 큰 size도 오류가 아니다
		assertThat(ids(list(session, null, Integer.MAX_VALUE))).hasSize(1);
	}

	@Test
	void 상세는_확인한_추출값과_보고서를_저장한_그대로_준다() throws Exception {
		// given
		long memberId = registerActiveMember();
		long id = analyze(memberId, "2026-12-20T01:00:00Z");

		// when & then
		mockMvc.perform(get(PATH + "/{id}", id).cookie(login(memberId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(9))
			.andExpect(jsonPath("$.id").value(id))
			.andExpect(jsonPath("$.addressMasked").value(ADDRESS))
			.andExpect(jsonPath("$.deposit").value(30000000))
			.andExpect(jsonPath("$.issuedDate").value("2026-12-15"))
			.andExpect(jsonPath("$.overallLevel").value("CHECK_NEEDED"))
			.andExpect(jsonPath("$.counts.signal").value(3))
			.andExpect(jsonPath("$.counts.checkNeeded").value(2))
			.andExpect(jsonPath("$.counts.unknown").value(1))
			.andExpect(jsonPath("$.confirmedData.owners[0].nameMasked").value("홍*동"))
			.andExpect(jsonPath("$.report.findings[0].code").value("MORTGAGE"))
			.andExpect(jsonPath("$.notice").value("원본 서류는 보관하지 않습니다"));
	}

	@Test
	void 다른_회원의_이력과_없는_이력은_볼_수_없다() throws Exception {
		// given
		long id = analyze(registerActiveMember(), "2026-12-20T01:00:00Z");
		Cookie other = login(registerActiveMember());

		// when & then
		mockMvc.perform(get(PATH + "/{id}", id).cookie(other))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("FORBIDDEN_RESOURCE"));
		mockMvc.perform(get(PATH + "/{id}", Long.MAX_VALUE).cookie(other))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
	}

	@Test
	void 로그인하고_약관에_동의한_회원만_볼_수_있다() throws Exception {
		// given
		long memberId = registerActiveMember();
		long id = analyze(memberId, "2026-12-20T01:00:00Z");
		Cookie pending = login(memberId, MemberStatus.PENDING);

		// when & then
		for (String path : List.of(PATH, PATH + "/" + id)) {
			mockMvc.perform(get(path))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("LOGIN_REQUIRED"));
			mockMvc.perform(get(path).cookie(pending))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("TERMS_REQUIRED"));
		}
	}

	/** 합성 계정으로 약관 동의를 마친 회원을 만든다. */
	private long registerActiveMember() {
		LoginMember registered = memberRegistrationService.register(
				new SocialAccount(AuthProvider.GOOGLE, "risk-test-" + UUID.randomUUID(), "집게 테스트", null, null));
		createdMemberIds.add(registered.memberId());
		Member member = memberRepository.findById(registered.memberId()).orElseThrow();
		member.activate();
		memberRepository.save(member);
		return registered.memberId();
	}

	private Cookie login(long memberId) {
		return login(memberId, MemberStatus.ACTIVE);
	}

	private Cookie login(long memberId, MemberStatus status) {
		Member member = memberRepository.findById(memberId).orElseThrow();
		MockHttpServletResponse response = new MockHttpServletResponse();
		authSessionService.start(new MockHttpServletRequest(), response, memberId, member.getRole(), status);
		return Objects.requireNonNull(response.getCookie(SESSION_COOKIE));
	}

	/** 실행 완료 보고로 이력을 만들고, 순서를 정할 수 있게 분석 시각을 바꾼다. */
	private long analyze(long memberId, String createdAt) throws Exception {
		String resultId = "res_" + UUID.randomUUID().toString().replace("-", "").substring(0, 26).toUpperCase();
		mockMvc.perform(MockMvcRequestBuilders.post("/internal/v1/runs/complete")
			.contentType(MediaType.APPLICATION_JSON)
			.content("""
					{"subject":{"type":"MEMBER","id":"%d"},
					 "results":[{"resultId":"%s","tool":"analyze_risk","input":{},
					   "output":{"findings":[{"code":"MORTGAGE"}]}}],
					 "riskAnalysis":{"resultId":"%s","addressMasked":"%s","deposit":30000000,
					   "issuedDate":"2026-12-15","overallLevel":"CHECK_NEEDED","signalCount":3,"checkCount":2,
					   "unknownCount":1,"confirmedData":{"owners":[{"nameMasked":"홍*동"}]}}}"""
				.formatted(memberId, resultId, resultId, ADDRESS)))
			.andExpect(status().isCreated());
		jdbcTemplate.update("UPDATE risk_analyses SET created_at = ? WHERE result_id = ?",
				Timestamp.from(Instant.parse(createdAt)), resultId);
		return Objects.requireNonNull(jdbcTemplate
			.queryForObject("SELECT id FROM risk_analyses WHERE result_id = ?", Long.class, resultId));
	}

	private String resultIdOf(long id) {
		return riskAnalysisRepository.findById(id).orElseThrow().getResultId();
	}

	private String list(Cookie session, String cursor, int size) throws Exception {
		var request = get(PATH).param("size", Integer.toString(size)).cookie(session);
		if (cursor != null) {
			request.param("cursor", cursor);
		}
		MvcResult result = mockMvc.perform(request).andExpect(status().isOk()).andReturn();
		return result.getResponse().getContentAsString();
	}

	private static List<Long> ids(String page) {
		return JsonPath.<List<Number>>read(page, "$.items[*].id").stream().map(Number::longValue).toList();
	}

}
