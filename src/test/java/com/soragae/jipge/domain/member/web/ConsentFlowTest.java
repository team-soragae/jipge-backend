package com.soragae.jipge.domain.member.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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
import com.soragae.jipge.domain.member.repository.MemberConsentRepository;
import com.soragae.jipge.domain.member.repository.MemberRepository;
import com.soragae.jipge.domain.member.service.ConsentService;
import com.soragae.jipge.domain.member.service.MemberRegistrationService;

import jakarta.servlet.http.Cookie;

/**
 * 약관 목록과 약관 동의를 실제 필터 체인과 DB로 검증한다(jipge-infra DB·Valkey 필요).
 *
 * <p>약관은 마이그레이션(V3)이 넣은 행을 쓴다. 회원은 합성 계정이며, 테스트가 끝나면 회원과 기기 세션을 지운다(동의 기록은
 * ON DELETE CASCADE로 함께 지워진다).
 */
@SpringBootTest
@AutoConfigureMockMvc
class ConsentFlowTest {

	private static final String SESSION_COOKIE = "__Host-session";

	private static final String REFRESH_COOKIE = "__Secure-refresh";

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
	private MemberConsentRepository memberConsentRepository;

	@Autowired
	private ConsentService consentService;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private final List<Long> createdMemberIds = new ArrayList<>();

	private Map<TermsType, Long> termsIds = new EnumMap<>(TermsType.class);

	@BeforeEach
	void loadTerms() {
		termsIds = consentService.getTerms().stream().collect(Collectors.toMap(TermsResponse::type, TermsResponse::id));
	}

	@AfterEach
	void cleanUp() {
		createdMemberIds.forEach(deviceSessionStore::deleteAll);
		memberRepository.deleteAllById(createdMemberIds.stream().filter(memberRepository::existsById).toList());
	}

	@Test
	void 약관_목록은_로그인하지_않아도_필수_3종과_선택_1종을_순서대로_준다() throws Exception {
		mockMvc.perform(get("/api/v1/terms"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(4))
			.andExpect(jsonPath("$[0].type").value("SERVICE"))
			.andExpect(jsonPath("$[0].required").value(true))
			.andExpect(jsonPath("$[0].id").isNumber())
			.andExpect(jsonPath("$[0].version").isNotEmpty())
			.andExpect(jsonPath("$[0].contentUrl").isNotEmpty())
			.andExpect(jsonPath("$[1].type").value("PRIVACY"))
			.andExpect(jsonPath("$[2].type").value("AGE_14"))
			.andExpect(jsonPath("$[2].contentUrl").isEmpty())
			.andExpect(jsonPath("$[3].type").value("SENSITIVE"))
			.andExpect(jsonPath("$[3].required").value(false))
			.andExpect(jsonPath("$[3].contentUrl").value("/terms/sensitive"));
	}

	@Test
	void 필수_약관에_모두_동의하면_가입이_완료되고_새_세션_쿠키로_회원_기능을_쓸_수_있다() throws Exception {
		// given: 가입 전 회원은 회원 기능을 쓸 수 없다
		long memberId = registerPendingMember();
		Cookie pending = login(memberId);
		mockMvc.perform(post("/api/v1/conversations").cookie(pending))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("TERMS_REQUIRED"));

		// when
		MvcResult result = agree(pending, answers(true, true, true)).andExpect(status().isOk())
			.andExpect(jsonPath("$.memberStatus").value("ACTIVE"))
			.andExpect(cookie().exists(SESSION_COOKIE))
			.andExpect(cookie().httpOnly(SESSION_COOKIE, true))
			.andExpect(cookie().doesNotExist(REFRESH_COOKIE))
			.andReturn();

		// then: 다시 로그인하지 않아도 새 쿠키로 대화를 만들 수 있다
		Cookie active = Objects.requireNonNull(result.getResponse().getCookie(SESSION_COOKIE));
		assertThat(active.getValue()).isNotEqualTo(pending.getValue());
		mockMvc.perform(post("/api/v1/conversations").cookie(active)).andExpect(status().isCreated());
		mockMvc.perform(get("/api/v1/me").cookie(active))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("ACTIVE"));
		assertThat(memberConsentRepository.findTermsIdsByMemberId(memberId))
			.containsExactlyInAnyOrder(termsIds.get(TermsType.SERVICE), termsIds.get(TermsType.PRIVACY),
					termsIds.get(TermsType.AGE_14));
	}

	@Test
	void 일부만_동의하면_가입_전으로_남고_나머지에_동의하면_완료된다() throws Exception {
		// given
		long memberId = registerPendingMember();
		Cookie pending = login(memberId);

		// when: 만 14세 이상 확인은 아직 답하지 않음
		agree(pending, """
				{"agreements":[{"termsId":%d,"agreed":true},{"termsId":%d,"agreed":true}]}"""
			.formatted(termsIds.get(TermsType.SERVICE), termsIds.get(TermsType.PRIVACY)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.memberStatus").value("PENDING"))
			.andExpect(cookie().doesNotExist(SESSION_COOKIE));

		// then: 회원은 남아 있고, 남은 약관에 동의하면 앞서 동의한 것과 합쳐 가입이 완료된다
		assertThat(memberRepository.findById(memberId).orElseThrow().getStatus()).isEqualTo(MemberStatus.PENDING);
		agree(pending, """
				{"agreements":[{"termsId":%d,"agreed":true}]}""".formatted(termsIds.get(TermsType.AGE_14)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.memberStatus").value("ACTIVE"))
			.andExpect(cookie().exists(SESSION_COOKIE));
		assertThat(memberConsentRepository.findTermsIdsByMemberId(memberId)).hasSize(3);
	}

	@Test
	void 만_14세_이상_확인에_동의하지_않으면_가입을_취소하고_회원을_삭제한다() throws Exception {
		// given
		long memberId = registerPendingMember();
		Cookie pending = login(memberId);

		// when
		agree(pending, answers(true, true, false)).andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("UNDER_14"))
			.andExpect(jsonPath("$.detail").value("만 14세 이상만 가입할 수 있어요."))
			.andExpect(cookie().maxAge(SESSION_COOKIE, 0))
			.andExpect(cookie().maxAge(REFRESH_COOKIE, 0));

		// then: 회원과 동의 기록이 없고, 이전 쿠키는 더 쓸 수 없다
		assertThat(memberRepository.existsById(memberId)).isFalse();
		assertThat(memberConsentRepository.findTermsIdsByMemberId(memberId)).isEmpty();
		mockMvc.perform(get("/api/v1/me").cookie(pending))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
	}

	@Test
	void 가입을_마친_회원은_다시_보내도_그대로이고_동의하지_않음을_보내도_삭제되지_않는다() throws Exception {
		// given
		long memberId = registerPendingMember();
		Cookie pending = login(memberId);
		MvcResult first = agree(pending, answers(true, true, true)).andExpect(status().isOk()).andReturn();
		Cookie active = Objects.requireNonNull(first.getResponse().getCookie(SESSION_COOKIE));

		// when & then: 같은 동의를 다시 보내도 기록이 늘지 않고 쿠키도 다시 발급하지 않는다
		agree(active, answers(true, true, true)).andExpect(status().isOk())
			.andExpect(jsonPath("$.memberStatus").value("ACTIVE"))
			.andExpect(cookie().doesNotExist(SESSION_COOKIE));
		agree(active, answers(true, true, false)).andExpect(status().isOk())
			.andExpect(jsonPath("$.memberStatus").value("ACTIVE"));
		assertThat(memberRepository.findById(memberId).orElseThrow().getStatus()).isEqualTo(MemberStatus.ACTIVE);
		assertThat(memberConsentRepository.findTermsIdsByMemberId(memberId)).hasSize(3);
	}

	@Test
	void 필수_약관이_개정되면_가입한_회원에게_다시_동의받을_약관을_알려_준다() throws Exception {
		// given: 가입을 마친 회원과, 그 뒤에 시행된 이용약관 새 버전
		long memberId = registerPendingMember();
		Cookie active = Objects.requireNonNull(agree(login(memberId), answers(true, true, true)).andReturn()
			.getResponse()
			.getCookie(SESSION_COOKIE));
		mockMvc.perform(get("/api/v1/me").cookie(active)).andExpect(jsonPath("$.reconsentTermsIds").isEmpty());
		String version = "test-" + UUID.randomUUID().toString().substring(0, 8);
		long revisedId = Objects.requireNonNull(jdbcTemplate.queryForObject("""
				INSERT INTO terms (type, version, required, content_url, effective_at)
				VALUES ('SERVICE', ?, true, '/terms/service', now() - interval '1 second') RETURNING id""", Long.class,
				version));
		try {
			// when & then: 개정된 약관만 알려 주고, 가입 단계와 다른 기능은 그대로다
			mockMvc.perform(get("/api/v1/me").cookie(active))
				.andExpect(jsonPath("$.status").value("ACTIVE"))
				.andExpect(jsonPath("$.reconsentTermsIds.length()").value(1))
				.andExpect(jsonPath("$.reconsentTermsIds[0]").value(revisedId));
			mockMvc.perform(post("/api/v1/conversations").cookie(active)).andExpect(status().isCreated());

			// 다시 동의하면 더 묻지 않고, 이전 버전의 동의 기록도 남는다
			agree(active, "{\"agreements\":[{\"termsId\":%d,\"agreed\":true}]}".formatted(revisedId))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.memberStatus").value("ACTIVE"));
			mockMvc.perform(get("/api/v1/me").cookie(active)).andExpect(jsonPath("$.reconsentTermsIds").isEmpty());
			assertThat(memberConsentRepository.findTermsIdsByMemberId(memberId)).hasSize(4)
				.contains(termsIds.get(TermsType.SERVICE), revisedId);
		}
		finally {
			jdbcTemplate.update("DELETE FROM member_consents WHERE terms_id = ?", revisedId);
			jdbcTemplate.update("DELETE FROM terms WHERE id = ?", revisedId);
		}
	}

	@Test
	void 형식이_맞지_않거나_로그인하지_않은_동의_요청은_거부한다() throws Exception {
		// given
		long memberId = registerPendingMember();
		Cookie pending = login(memberId);
		long serviceId = termsIds.get(TermsType.SERVICE);

		// when & then
		agree(pending, "{\"agreements\":[]}").andExpect(status().isUnprocessableContent());
		agree(pending, "{\"agreements\":[{\"termsId\":%d}]}".formatted(serviceId))
			.andExpect(status().isUnprocessableContent());
		// 시행 중인 약관이 아닌 ID
		agree(pending, "{\"agreements\":[{\"termsId\":%d,\"agreed\":true}]}".formatted(Long.MAX_VALUE))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		// 같은 약관을 두 번 보냄
		agree(pending, "{\"agreements\":[{\"termsId\":%d,\"agreed\":true},{\"termsId\":%d,\"agreed\":false}]}"
			.formatted(serviceId, serviceId))
			.andExpect(status().isUnprocessableContent());
		mockMvc
			.perform(post("/api/v1/me/consents").contentType(MediaType.APPLICATION_JSON)
				.content(answers(true, true, true)))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("LOGIN_REQUIRED"));
		assertThat(memberConsentRepository.findTermsIdsByMemberId(memberId)).isEmpty();
	}

	@Test
	void 가입을_마치지_않은_회원은_동의를_철회할_수_없다() throws Exception {
		Cookie pending = login(registerPendingMember());

		mockMvc.perform(delete("/api/v1/me/consents/{termsId}", termsIds.get(TermsType.SENSITIVE)).cookie(pending))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("TERMS_REQUIRED"));
	}

	/** 합성 계정으로 가입 전(PENDING) 회원을 만든다. */
	private long registerPendingMember() {
		LoginMember registered = memberRegistrationService.register(new SocialAccount(AuthProvider.GOOGLE,
				"consent-test-" + UUID.randomUUID(), "집게 테스트", null, null));
		createdMemberIds.add(registered.memberId());
		return registered.memberId();
	}

	/** 소셜 로그인 직후와 같이, 회원의 현재 가입 단계로 세션 쿠키를 발급한다. */
	private Cookie login(long memberId) {
		Member member = memberRepository.findById(memberId).orElseThrow();
		MockHttpServletResponse response = new MockHttpServletResponse();
		authSessionService.start(new MockHttpServletRequest(), response, memberId, member.getRole(),
				member.getStatus());
		return Objects.requireNonNull(response.getCookie(SESSION_COOKIE));
	}

	private ResultActions agree(Cookie session, String body) throws Exception {
		return mockMvc
			.perform(post("/api/v1/me/consents").cookie(session).contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private String answers(boolean service, boolean privacy, boolean age14) {
		return """
				{"agreements":[{"termsId":%d,"agreed":%s},{"termsId":%d,"agreed":%s},{"termsId":%d,"agreed":%s}]}"""
			.formatted(termsIds.get(TermsType.SERVICE), service, termsIds.get(TermsType.PRIVACY), privacy,
					termsIds.get(TermsType.AGE_14), age14);
	}

}
