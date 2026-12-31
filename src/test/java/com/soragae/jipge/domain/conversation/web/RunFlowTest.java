package com.soragae.jipge.domain.conversation.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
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

import jakarta.servlet.http.Cookie;

/**
 * 탭 실행·위험분석의 실행 완료 보고와 결과 조회(공개·내부)를 실제 필터 체인과 DB로 검증한다(jipge-infra DB·Valkey 필요).
 *
 * <p>FastAPI 작업자가 하는 실행 완료 보고는 테스트가 내부 API를 직접 호출해 대신한다. 값은 모두 합성 데이터이며, 만든
 * 회원을 지우면 결과와 위험분석 이력이 함께 지워진다(ON DELETE CASCADE).
 */
@SpringBootTest(properties = "jipge.guest.enabled=true")
@AutoConfigureMockMvc
class RunFlowTest {

	private static final String SESSION_COOKIE = "__Host-session";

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

	private final List<Long> createdMemberIds = new ArrayList<>();

	@AfterEach
	void cleanUp() {
		createdMemberIds.forEach(deviceSessionStore::deleteAll);
		memberRepository.deleteAllById(createdMemberIds);
	}

	@Test
	void 탭_실행_결과를_저장하면_결과_조회로_입력과_출력을_그대로_받는다() throws Exception {
		// given
		long memberId = registerActiveMember();
		String resultId = newId();

		// when
		complete(memberId, result(resultId, "recommend_regions"), null).andExpect(status().isCreated())
			.andExpect(jsonPath("$.resultIds[0]").value(resultId));

		// then: 탭 실행은 대화가 없으므로 조건 버전이 없다
		mockMvc.perform(get("/api/v1/results/{id}", resultId).cookie(login(memberId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(resultId))
			.andExpect(jsonPath("$.tool").value("recommend_regions"))
			.andExpect(jsonPath("$.input.maxRent").value(600000))
			.andExpect(jsonPath("$.output.regions[0].name").value("역삼동"))
			.andExpect(jsonPath("$.isWhatIf").value(false))
			.andExpect(jsonPath("$.stateVersion").isEmpty())
			.andExpect(jsonPath("$.ruleVersion").value("NOT_APPLICABLE"))
			.andExpect(jsonPath("$.dataVersion").value("2026-11"))
			.andExpect(jsonPath("$.createdAt").isNotEmpty());
	}

	@Test
	void 위험분석_결과는_이력과_함께_저장하고_다시_보내도_한_번만_저장한다() throws Exception {
		// given
		long memberId = registerActiveMember();
		String resultId = newId();
		String riskAnalysis = """
				{"resultId":"%s","addressMasked":"서울 마포구 월드컵로 999, ○○아파트 101동 ****호","deposit":30000000,
				 "issuedDate":"2026-12-15","overallLevel":"CHECK_NEEDED","signalCount":0,"checkCount":2,
				 "unknownCount":1,"confirmedData":{"owners":[{"nameMasked":"홍*동"}],"editedKeys":[]}}"""
			.formatted(resultId);

		// when: 작업자가 응답을 받지 못해 같은 보고를 다시 보낸다
		complete(memberId, result(resultId, "analyze_risk"), riskAnalysis).andExpect(status().isCreated());
		complete(memberId, result(resultId, "analyze_risk"), riskAnalysis).andExpect(status().isCreated())
			.andExpect(jsonPath("$.resultIds.length()").value(1));

		// then
		assertThat(riskAnalysisRepository.existsByResultId(resultId)).isTrue();
		assertThat(riskAnalysisRepository.findAll().stream().filter((risk) -> risk.getResultId().equals(resultId)))
			.hasSize(1);
		mockMvc.perform(get("/api/v1/results/{id}", resultId).cookie(login(memberId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.tool").value("analyze_risk"));
	}

	@Test
	void 다른_회원의_결과는_조회할_수_없다() throws Exception {
		// given
		long owner = registerActiveMember();
		String resultId = newId();
		complete(owner, result(resultId, "judge_eligibility"), null).andExpect(status().isCreated());
		Cookie other = login(registerActiveMember());

		// when & then
		mockMvc.perform(get("/api/v1/results/{id}", resultId).cookie(other))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("FORBIDDEN_RESOURCE"));
		mockMvc.perform(get("/api/v1/results/{id}", "res_NOTEXISTS").cookie(other))
			.andExpect(status().isNotFound());
		mockMvc.perform(get("/api/v1/results/{id}", resultId))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("LOGIN_REQUIRED"));
	}

	@Test
	void 작업자는_회원_ID로_결과_출력만_조회한다() throws Exception {
		// given
		long memberId = registerActiveMember();
		String resultId = newId();
		complete(memberId, result(resultId, "analyze_risk"), null).andExpect(status().isCreated());

		// when & then: 입력·기준 같은 다른 항목 없이 저장한 출력 그대로다
		mockMvc.perform(get("/internal/v1/results/{id}", resultId).param("memberId", Long.toString(memberId)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.regions[0].name").value("역삼동"))
			.andExpect(jsonPath("$.output").doesNotExist())
			.andExpect(jsonPath("$.input").doesNotExist());
	}

	@Test
	void 결과_출력_조회는_없는_결과와_다른_회원의_결과를_똑같이_404로_응답한다() throws Exception {
		// given
		long owner = registerActiveMember();
		long other = registerActiveMember();
		String resultId = newId();
		complete(owner, result(resultId, "analyze_risk"), null).andExpect(status().isCreated());

		// when & then
		mockMvc.perform(get("/internal/v1/results/{id}", resultId).param("memberId", Long.toString(other)))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
		mockMvc.perform(get("/internal/v1/results/{id}", "res_NOTEXISTS").param("memberId", Long.toString(owner)))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
	}

	@Test
	void 결과_출력_조회는_위험분석이_아닌_결과를_없는_결과로_응답한다() throws Exception {
		long memberId = registerActiveMember();
		String resultId = newId();
		complete(memberId, result(resultId, "judge_eligibility"), null).andExpect(status().isCreated());

		mockMvc.perform(get("/internal/v1/results/{id}", resultId).param("memberId", Long.toString(memberId)))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
	}

	@Test
	void 결과_출력_조회는_회원_ID가_없거나_숫자가_아니면_거부한다() throws Exception {
		// given
		long memberId = registerActiveMember();
		String resultId = newId();
		complete(memberId, result(resultId, "analyze_risk"), null).andExpect(status().isCreated());

		// when & then
		mockMvc.perform(get("/internal/v1/results/{id}", resultId))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		mockMvc.perform(get("/internal/v1/results/{id}", resultId).param("memberId", "g_01ABC"))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
	}

	@Test
	void 다른_회원의_결과와_같은_ID로는_저장할_수_없다() throws Exception {
		// given
		String resultId = newId();
		complete(registerActiveMember(), result(resultId, "judge_eligibility"), null)
			.andExpect(status().isCreated());

		// when & then
		complete(registerActiveMember(), result(resultId, "judge_eligibility"), null)
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
	}

	@Test
	void 형식이_맞지_않는_실행_완료_보고는_저장하지_않는다() throws Exception {
		// given
		long memberId = registerActiveMember();
		String resultId = newId();

		// when & then: 결과가 없음
		post("{\"subject\":{\"type\":\"MEMBER\",\"id\":\"%d\"},\"results\":[]}".formatted(memberId))
			.andExpect(status().isUnprocessableContent());
		// 알 수 없는 사용자 종류, 세션이 없는 비회원
		String unknown = "{\"subject\":{\"type\":\"%s\",\"id\":\"g_01JEXAMPLE\"},\"results\":[%s]}";
		post(unknown.formatted("ADMIN", result(resultId, "recommend_regions")))
			.andExpect(status().isUnprocessableContent());
		post(unknown.formatted("GUEST", result(resultId, "recommend_regions"))).andExpect(status().isGone());
		// 없는 회원
		complete(Long.MAX_VALUE, result(resultId, "recommend_regions"), null).andExpect(status().isNotFound());
		// 위험분석 이력이 보고에 없는 결과를 가리킴
		complete(memberId, result(resultId, "analyze_risk"), """
				{"resultId":"res_OTHER","addressMasked":"서울 마포구 월드컵로 999","deposit":30000000,
				 "issuedDate":"2026-12-15","overallLevel":"NO_SIGNAL","confirmedData":{}}""")
			.andExpect(status().isUnprocessableContent());
		mockMvc.perform(get("/api/v1/results/{id}", resultId).cookie(login(memberId)))
			.andExpect(status().isNotFound());
	}

	/** 합성 계정으로 약관 동의를 마친 회원을 만든다. */
	private long registerActiveMember() {
		LoginMember registered = memberRegistrationService.register(
				new SocialAccount(AuthProvider.GOOGLE, "run-test-" + UUID.randomUUID(), "집게 테스트", null, null));
		createdMemberIds.add(registered.memberId());
		Member member = memberRepository.findById(registered.memberId()).orElseThrow();
		member.activate();
		memberRepository.save(member);
		return registered.memberId();
	}

	private Cookie login(long memberId) {
		Member member = memberRepository.findById(memberId).orElseThrow();
		MockHttpServletResponse response = new MockHttpServletResponse();
		authSessionService.start(new MockHttpServletRequest(), response, memberId, member.getRole(),
				MemberStatus.ACTIVE);
		return Objects.requireNonNull(response.getCookie(SESSION_COOKIE));
	}

	private ResultActions complete(long memberId, String result, String riskAnalysis) throws Exception {
		return post("""
				{"subject":{"type":"MEMBER","id":"%d"},"results":[%s],"riskAnalysis":%s,"conversationId":null,
				 "components":[]}"""
			.formatted(memberId, result, (riskAnalysis != null) ? riskAnalysis : "null"));
	}

	private ResultActions post(String body) throws Exception {
		return mockMvc.perform(MockMvcRequestBuilders.post("/internal/v1/runs/complete")
			.contentType(MediaType.APPLICATION_JSON)
			.content(body));
	}

	private static String result(String resultId, String tool) {
		return """
				{"resultId":"%s","tool":"%s","schemaVersion":1,"input":{"maxRent":600000},
				 "output":{"regions":[{"name":"역삼동"}]},"isWhatIf":false,"ruleVersion":null,
				 "dataVersion":"2026-11"}"""
			.formatted(resultId, tool);
	}

	private static String newId() {
		return "res_" + UUID.randomUUID().toString().replace("-", "").substring(0, 26).toUpperCase();
	}

}
