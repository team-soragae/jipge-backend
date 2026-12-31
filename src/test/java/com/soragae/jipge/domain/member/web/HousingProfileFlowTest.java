package com.soragae.jipge.domain.member.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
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

import com.soragae.jipge.domain.auth.service.AuthSessionService;
import com.soragae.jipge.domain.auth.token.DeviceSessionStore;
import com.soragae.jipge.domain.member.dto.LoginMember;
import com.soragae.jipge.domain.member.dto.SocialAccount;
import com.soragae.jipge.domain.member.dto.TermsResponse;
import com.soragae.jipge.domain.member.entity.AuthProvider;
import com.soragae.jipge.domain.member.entity.Member;
import com.soragae.jipge.domain.member.entity.MemberStatus;
import com.soragae.jipge.domain.member.entity.TermsType;
import com.soragae.jipge.domain.member.repository.MemberRepository;
import com.soragae.jipge.domain.member.service.ConsentService;
import com.soragae.jipge.domain.member.service.MemberRegistrationService;

import jakarta.servlet.http.Cookie;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 주거 프로필 저장·민감정보 동의·암호화와, 프로필이 새 대화와 턴 접수에 쓰이는 흐름을 실제 필터 체인과 DB로 검증한다
 * (jipge-infra DB·Valkey 필요). 값은 모두 합성 데이터다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class HousingProfileFlowTest {

	private static final String PROFILE = "/api/v1/me/profile";

	private static final long INCOME = 2_512_345L;

	private static final long ASSETS = 31_234_567L;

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

	@Autowired
	private ConsentService consentService;

	private final List<Long> createdMemberIds = new ArrayList<>();

	@AfterEach
	void cleanUp() {
		createdMemberIds.forEach(deviceSessionStore::deleteAll);
		memberRepository.deleteAllById(createdMemberIds);
	}

	@Test
	void 저장한_적이_없으면_모든_항목이_비어_있고_버전이_0이다() throws Exception {
		Cookie session = loginActiveMember();

		JsonNode profile = read(session);

		assertThat(profile.propertyNames()).containsExactlyInAnyOrder("version", "regionCode", "regionName",
				"depositMax", "monthlyRentMax", "maintenanceFeeMax", "birthYear", "residenceCode", "residenceName",
				"householdSize", "income", "assets", "ownsHouse", "isHouseholdHead", "maritalStatus", "carValue",
				"sensitiveConsent");
		assertThat(profile.get("version").asInt()).isZero();
		assertThat(profile.get("sensitiveConsent").asBoolean()).isFalse();
		assertThat(profile.properties()).filteredOn((field) -> field.getValue().isNull()).hasSize(15);
	}

	@Test
	void 보낸_항목만_바뀌고_null로_보낸_항목은_지워진다() throws Exception {
		// given
		Cookie session = loginActiveMember();
		save(session, """
				{"regionCode":"11680","regionName":"강남구","depositMax":20000000,"monthlyRentMax":600000,"maintenanceFeeMax":0,
				 "birthYear":2000,"residenceCode":"11110","residenceName":"종로구","householdSize":1,"ownsHouse":false,"isHouseholdHead":true,
				 "maritalStatus":"PREVIOUSLY_MARRIED","carValue":0,"expectedVersion":0}""")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.version").value(1));

		// when: 일부만 보낸다
		save(session, "{\"monthlyRentMax\":500000,\"residenceCode\":null,\"birthYear\":null,\"expectedVersion\":1}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.version").value(2));

		// then
		mockMvc.perform(get(PROFILE).cookie(session))
			.andExpect(jsonPath("$.version").value(2))
			.andExpect(jsonPath("$.regionCode").value("11680"))
			.andExpect(jsonPath("$.regionName").value("강남구"))
			.andExpect(jsonPath("$.depositMax").value(20000000))
			.andExpect(jsonPath("$.monthlyRentMax").value(500000))
			.andExpect(jsonPath("$.maintenanceFeeMax").value(0))
			.andExpect(jsonPath("$.birthYear").isEmpty())
			.andExpect(jsonPath("$.residenceCode").isEmpty())
			.andExpect(jsonPath("$.residenceName").isEmpty())
			.andExpect(jsonPath("$.householdSize").value(1))
			.andExpect(jsonPath("$.ownsHouse").value(false))
			.andExpect(jsonPath("$.isHouseholdHead").value(true))
			.andExpect(jsonPath("$.maritalStatus").value("PREVIOUSLY_MARRIED"))
			.andExpect(jsonPath("$.carValue").value(0));
	}

	@Test
	void 조회한_뒤에_프로필이_바뀌었으면_저장하지_않는다() throws Exception {
		// given
		Cookie session = loginActiveMember();
		save(session, "{\"depositMax\":1,\"expectedVersion\":0}").andExpect(status().isOk());

		// when & then: 옛 버전으로 저장
		save(session, "{\"depositMax\":2,\"expectedVersion\":0}").andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("PROFILE_VERSION_CONFLICT"));
		assertThat(read(session).get("depositMax").asLong()).isEqualTo(1);
	}

	@Test
	void 잘못된_값은_거부하고_어느_항목인지_알려_준다() throws Exception {
		Cookie session = loginActiveMember();

		save(session, "{\"depositMax\":-1,\"expectedVersion\":0}").andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.errors[0].field").value("depositMax"));
		save(session, "{\"birthYear\":1899,\"expectedVersion\":0}").andExpect(status().isUnprocessableContent());
		save(session, "{\"householdSize\":0,\"expectedVersion\":0}").andExpect(status().isUnprocessableContent());
		save(session, "{\"maritalStatus\":\"OTHER\",\"expectedVersion\":0}")
			.andExpect(status().isUnprocessableContent());
		save(session, "{\"regionCode\":\"12345678901\",\"expectedVersion\":0}")
			.andExpect(status().isUnprocessableContent());
		save(session, "{\"householdSize\":32768,\"expectedVersion\":0}").andExpect(status().isUnprocessableContent());
		save(session, "{\"depositMax\":1}").andExpect(status().isUnprocessableContent());
		assertThat(read(session).get("version").asInt()).isZero();
	}

	@Test
	void 민감정보에_동의해야_소득과_자산을_저장할_수_있고_DB에는_암호문만_남는다() throws Exception {
		// given
		Cookie session = loginActiveMember();
		save(session, financial(0)).andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("SENSITIVE_CONSENT_REQUIRED"));
		assertThat(read(session).get("version").asInt()).isZero();

		// when
		agreeSensitive(session);
		save(session, financial(0)).andExpect(status().isOk());

		// then
		mockMvc.perform(get(PROFILE).cookie(session))
			.andExpect(jsonPath("$.sensitiveConsent").value(true))
			.andExpect(jsonPath("$.income").value(INCOME))
			.andExpect(jsonPath("$.assets").value(ASSETS));
		Map<String, Object> row = jdbcTemplate
			.queryForMap("select income_enc, assets_enc from housing_profiles where member_id = ?", memberId());
		assertThat(text(row.get("income_enc"))).doesNotContain(Long.toString(INCOME));
		assertThat(text(row.get("assets_enc"))).doesNotContain(Long.toString(ASSETS));
	}

	@Test
	void 소득과_자산만_삭제하면_동의와_다른_항목은_남는다() throws Exception {
		// given
		Cookie session = loginActiveMember();
		mockMvc.perform(delete(PROFILE + "/financial").cookie(session)).andExpect(status().isNoContent());
		agreeSensitive(session);
		save(session, financial(0)).andExpect(status().isOk());
		save(session, "{\"depositMax\":1000,\"expectedVersion\":1}").andExpect(status().isOk());

		// when: 두 번 보내도 같다
		mockMvc.perform(delete(PROFILE + "/financial").cookie(session)).andExpect(status().isNoContent());
		mockMvc.perform(delete(PROFILE + "/financial").cookie(session)).andExpect(status().isNoContent());

		// then
		mockMvc.perform(get(PROFILE).cookie(session))
			.andExpect(jsonPath("$.version").value(3))
			.andExpect(jsonPath("$.income").isEmpty())
			.andExpect(jsonPath("$.assets").isEmpty())
			.andExpect(jsonPath("$.depositMax").value(1000))
			.andExpect(jsonPath("$.sensitiveConsent").value(true));
	}

	@Test
	void 민감정보_동의를_철회하면_소득과_자산이_지워지고_다시_동의하면_저장할_수_있다() throws Exception {
		// given
		Cookie session = loginActiveMember();
		agreeSensitive(session);
		save(session, financial(0)).andExpect(status().isOk());

		// when
		mockMvc.perform(delete("/api/v1/me/consents/{id}", termsId(TermsType.SENSITIVE)).cookie(session))
			.andExpect(status().isNoContent());

		// then: 철회 시각이 남고, 동의 없이는 저장할 수 없다
		mockMvc.perform(get(PROFILE).cookie(session))
			.andExpect(jsonPath("$.sensitiveConsent").value(false))
			.andExpect(jsonPath("$.income").isEmpty())
			.andExpect(jsonPath("$.assets").isEmpty());
		assertThat(jdbcTemplate.queryForObject(
				"select revoked_at is not null from member_consents where member_id = ? and terms_id = ?", Boolean.class,
				memberId(), termsId(TermsType.SENSITIVE)))
			.isTrue();
		save(session, financial(2)).andExpect(status().isForbidden());

		// 다시 동의하면 저장할 수 있다
		agreeSensitive(session);
		save(session, financial(2)).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(3));
	}

	@Test
	void 필수_약관이나_없는_약관은_철회할_수_없다() throws Exception {
		Cookie session = loginActiveMember();

		mockMvc.perform(delete("/api/v1/me/consents/{id}", termsId(TermsType.SERVICE)).cookie(session))
			.andExpect(status().isUnprocessableContent());
		mockMvc.perform(delete("/api/v1/me/consents/{id}", Long.MAX_VALUE).cookie(session))
			.andExpect(status().isNotFound());
	}

	@Test
	void 로그인하지_않았거나_약관_동의_전이면_프로필을_쓸_수_없다() throws Exception {
		mockMvc.perform(get(PROFILE)).andExpect(status().isUnauthorized());
		mockMvc.perform(get(PROFILE).cookie(login(MemberStatus.PENDING)))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("TERMS_REQUIRED"));
	}

	@Test
	void 새_대화는_프로필로_조건을_채우고_소득과_자산은_암호화해_저장한다() throws Exception {
		// given
		Cookie session = loginActiveMember();
		agreeSensitive(session);
		save(session, """
				{"regionCode":"11680","monthlyRentMax":600000,"birthYear":2000,"householdSize":1,"income":%d,"assets":%d,
				 "ownsHouse":false,"maritalStatus":"MARRIED","expectedVersion":0}""".formatted(INCOME, ASSETS))
			.andExpect(status().isOk());

		// when
		JsonNode created = json(mockMvc.perform(post("/api/v1/conversations").cookie(session))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.stateVersion").value(0)));

		// then: 의미가 같은 항목만 채운다. 출생연도·총자산은 조건의 의미와 달라 넣지 않는다
		JsonNode expected = jsonMapper.readTree("""
				{"region":{"sigunguCodes":["11680"]},"budget":{"monthlyRentMaxKrw":600000},"household":{"size":1},
				 "income":{"householdMonthlyKrw":%d},"asset":{"ownsHome":false},"person":{"maritalStatus":"MARRIED"}}"""
			.formatted(INCOME));
		assertThat(created.get("state").get("conditions")).isEqualTo(expected);
		String conversationId = created.get("conversationId").asString();
		assertThat(storedState(conversationId)).doesNotContain(Long.toString(INCOME), "ownsHome").contains("600000");

		// 턴을 접수하면 FastAPI는 원래 값의 조건과 판정용 프로필을 받는다
		JsonNode turn = json(accept(session, conversationId).andExpect(status().isCreated()));
		assertThat(turn.get("state").get("conditions")).isEqualTo(expected);
		assertThat(turn.get("profile").get("income").asLong()).isEqualTo(INCOME);
		assertThat(turn.get("profile").get("assets").asLong()).isEqualTo(ASSETS);
		assertThat(turn.get("profile").get("birthYear").asInt()).isEqualTo(2000);
		assertThat(turn.get("profile").get("version").asInt()).isEqualTo(1);
	}

	@Test
	void 완료_보고의_소득은_암호화해_저장하고_조건이_같으면_버전을_올리지_않는다() throws Exception {
		// given
		Cookie session = loginActiveMember();
		String conversationId = json(mockMvc.perform(post("/api/v1/conversations").cookie(session)))
			.get("conversationId")
			.asString();
		String state = """
				{"conditions":{"income":{"householdMonthlyKrw":%d},"asset":{"generalKrw":%d}},"shownResults":[],
				 "pendingQuestion":null,"summary":null,"profileSaveAsked":[]}""".formatted(INCOME, ASSETS);

		// when: 대화에서 소득·자산을 처음 받았다
		JsonNode first = json(accept(session, conversationId));
		complete(first, state, 0).andExpect(status().isOk()).andExpect(jsonPath("$.stateVersion").value(1));
		String firstStored = storedState(conversationId);

		// then: 같은 조건을 다시 저장하면 암호문은 달라져도 버전은 그대로다
		JsonNode second = json(accept(session, conversationId));
		assertThat(second.get("state")).isEqualTo(jsonMapper.readTree(state));
		assertThat(second.get("profile").isNull()).isTrue();
		complete(second, state, 1).andExpect(status().isOk()).andExpect(jsonPath("$.stateVersion").value(1));
		assertThat(firstStored).doesNotContain(Long.toString(INCOME), Long.toString(ASSETS));
		assertThat(storedState(conversationId)).isNotEqualTo(firstStored)
			.doesNotContain(Long.toString(INCOME), Long.toString(ASSETS));

		// 소득이 바뀌면 버전이 오른다
		JsonNode third = json(accept(session, conversationId));
		complete(third, state.replace(Long.toString(INCOME), "3000000"), 1)
			.andExpect(jsonPath("$.stateVersion").value(2));
	}

	@Test
	void FastAPI는_회원의_판정용_프로필을_조회한다() throws Exception {
		// given
		Cookie session = loginActiveMember();
		String path = "/internal/v1/members/{id}/profile";
		mockMvc.perform(get(path, memberId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.version").value(0))
			.andExpect(jsonPath("$.income").isEmpty());
		agreeSensitive(session);
		save(session, financial(0)).andExpect(status().isOk());

		// when & then
		mockMvc.perform(get(path, memberId()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.version").value(1))
			.andExpect(jsonPath("$.income").value(INCOME))
			.andExpect(jsonPath("$.assets").value(ASSETS));
		mockMvc.perform(get(path, Long.MAX_VALUE)).andExpect(status().isNotFound());
	}

	private static String financial(int expectedVersion) {
		return "{\"income\":%d,\"assets\":%d,\"expectedVersion\":%d}".formatted(INCOME, ASSETS, expectedVersion);
	}

	private JsonNode read(Cookie session) throws Exception {
		return json(mockMvc.perform(get(PROFILE).cookie(session)).andExpect(status().isOk()));
	}

	private ResultActions save(Cookie session, String body) throws Exception {
		return mockMvc
			.perform(put(PROFILE).cookie(session).contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private void agreeSensitive(Cookie session) throws Exception {
		mockMvc
			.perform(post("/api/v1/me/consents").cookie(session)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"agreements\":[{\"termsId\":%d,\"agreed\":true}]}"
					.formatted(termsId(TermsType.SENSITIVE))))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.memberStatus").value("ACTIVE"));
	}

	private ResultActions accept(Cookie session, String conversationId) throws Exception {
		return mockMvc.perform(post("/internal/v1/conversations/{id}/turns", conversationId)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + session.getValue())
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"clientMessageId\":\"%s\",\"input\":{\"type\":\"message\",\"text\":\"안녕\"}}"
				.formatted(UUID.randomUUID())));
	}

	private ResultActions complete(JsonNode turn, String state, int baseStateVersion) throws Exception {
		return mockMvc.perform(post("/internal/v1/turns/{id}/complete", turn.get("turnId").asString())
			.contentType(MediaType.APPLICATION_JSON)
			.content("""
					{"assistantMessage":"답변","components":[],"results":[],"supersedes":[],"baseStateVersion":%d,
					 "state":%s,"trace":{},"timings":{}}""".formatted(baseStateVersion, state)));
	}

	private String storedState(String conversationId) {
		return Objects.requireNonNull(jdbcTemplate
			.queryForObject("select state::text from conversations where id = ?", String.class, conversationId));
	}

	private long termsId(TermsType type) {
		return consentService.getTerms()
			.stream()
			.filter((terms) -> terms.type() == type)
			.mapToLong(TermsResponse::id)
			.findFirst()
			.orElseThrow();
	}

	private JsonNode json(ResultActions actions) throws Exception {
		return jsonMapper.readTree(actions.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
	}

	private static String text(Object bytes) {
		return new String((byte[]) bytes, StandardCharsets.ISO_8859_1);
	}

	/** 마지막에 로그인한 회원. */
	private long memberId() {
		return createdMemberIds.getLast();
	}

	private Cookie loginActiveMember() {
		return login(MemberStatus.ACTIVE);
	}

	/** 합성 계정으로 회원을 가입시키고 로그인 상태를 만든다. */
	private Cookie login(MemberStatus status) {
		LoginMember registered = memberRegistrationService.register(new SocialAccount(AuthProvider.GOOGLE,
				"housing-profile-test-" + UUID.randomUUID(), "집게 테스트", null, null));
		createdMemberIds.add(registered.memberId());
		if (status == MemberStatus.ACTIVE) {
			Member member = memberRepository.findById(registered.memberId()).orElseThrow();
			member.activate();
			memberRepository.save(member);
		}
		MockHttpServletResponse response = new MockHttpServletResponse();
		authSessionService.start(new MockHttpServletRequest(), response, registered.memberId(), registered.role(),
				status);
		return Objects.requireNonNull(response.getCookie("__Host-session"));
	}

}
