package com.soragae.jipge.domain.auth.history;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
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
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

import com.soragae.jipge.domain.member.dto.LoginMember;
import com.soragae.jipge.domain.member.dto.SocialAccount;
import com.soragae.jipge.domain.member.entity.AuthProvider;
import com.soragae.jipge.domain.member.repository.MemberRepository;
import com.soragae.jipge.domain.member.service.MemberRegistrationService;
import com.soragae.jipge.domain.member.service.MemberWithdrawalService;
import com.soragae.jipge.global.crypto.IpHasher;

/**
 * 로그인 기록의 저장과 90일 정리를 실제 DB로 검증한다(jipge-infra DB 필요). 값은 모두 합성 데이터다.
 *
 * <p>테스트마다 다른 IP를 써서 다른 테스트가 만든 기록과 섞이지 않게 한다. 로그인 성공 때 기록을 남기는지는
 * {@code OAuth2LoginSuccessHandlerTest}와 {@code TestLoginControllerTest}가 확인한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class LoginHistoryFlowTest {

	private static final String START_URI = "/api/v1/auth/oauth2/google";

	private static final String CALLBACK_URI = "/api/v1/auth/oauth2/callback/google";

	private final String ip = "test-" + UUID.randomUUID();

	private final List<Long> createdMemberIds = new ArrayList<>();

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private LoginHistoryService loginHistoryService;

	@Autowired
	private LoginHistoryRepository loginHistoryRepository;

	@Autowired
	private IpHasher ipHasher;

	@Autowired
	private MemberRegistrationService memberRegistrationService;

	@Autowired
	private MemberWithdrawalService memberWithdrawalService;

	@Autowired
	private MemberRepository memberRepository;

	@Autowired
	private ScheduledTaskHolder scheduledTaskHolder;

	@AfterEach
	void cleanUp() {
		loginHistoryRepository.deleteAll(histories());
		memberRepository.deleteAllById(createdMemberIds);
	}

	@Test
	void 구글_화면에서_취소한_로그인을_회원_없이_기록한다() throws Exception {
		// given
		MvcResult started = mockMvc.perform(get(START_URI)).andReturn();
		String location = Objects.requireNonNull(started.getResponse().getHeader(HttpHeaders.LOCATION));
		String state = Objects
			.requireNonNull(UriComponentsBuilder.fromUriString(location).build().getQueryParams().getFirst("state"));

		// when
		mockMvc
			.perform(callback().cookie(started.getResponse().getCookies())
				.param("error", "access_denied")
				.param("state", UriUtils.decode(state, StandardCharsets.UTF_8)))
			.andExpect(redirectedUrl("/login?error=OAUTH_CANCELED"));

		// then: 로그인을 시작한 것만으로는 기록하지 않는다
		assertThat(histories()).singleElement().satisfies((history) -> {
			assertThat(history.getResult()).isEqualTo(LoginResult.CANCELED);
			assertThat(history.getProvider()).isEqualTo(AuthProvider.GOOGLE);
			assertThat(history.getMemberId()).isNull();
			assertThat(history.getUserAgent()).isEqualTo("test-agent");
			assertThat(history.getCreatedAt()).isBetween(Instant.now().minusSeconds(60), Instant.now().plusSeconds(1));
		});
	}

	@Test
	void 실패한_로그인을_기록한다() throws Exception {
		// when
		mockMvc.perform(callback().param("code", "forged-code").param("state", "forged-state"))
			.andExpect(redirectedUrl("/login?error=OAUTH_FAILED"));

		// then
		assertThat(histories()).singleElement()
			.satisfies((history) -> assertThat(history.getResult()).isEqualTo(LoginResult.FAIL));
	}

	@Test
	void 지원하지_않는_제공자의_콜백은_기록하지_않는다() {
		// when
		loginHistoryService.record(request(null), "kakao", null, LoginResult.FAIL);

		// then
		assertThat(histories()).isEmpty();
	}

	@Test
	void User_Agent는_앞_200자만_저장하고_없으면_비운다() {
		// when
		loginHistoryService.record(request("a".repeat(200) + "b"), "google", null, LoginResult.FAIL);
		loginHistoryService.record(request(null), "google", null, LoginResult.FAIL);

		// then
		assertThat(histories()).extracting(LoginHistory::getUserAgent)
			.containsExactlyInAnyOrder("a".repeat(200), null);
	}

	@Test
	void 회원이_탈퇴하면_기록에서_회원만_지운다() {
		// given
		long memberId = registerMember();
		loginHistoryService.record(request("test-agent"), "google", memberId, LoginResult.SUCCESS);
		assertThat(histories()).singleElement()
			.satisfies((history) -> assertThat(history.getMemberId()).isEqualTo(memberId));

		// when
		memberWithdrawalService.withdraw(memberId);

		// then
		assertThat(histories()).singleElement().satisfies((history) -> {
			assertThat(history.getMemberId()).isNull();
			assertThat(history.getResult()).isEqualTo(LoginResult.SUCCESS);
		});
	}

	@Test
	void 저장하지_못해도_예외를_던지지_않는다() {
		// when: 없는 회원이라 외래 키 제약에 걸린다
		loginHistoryService.record(request("test-agent"), "google", Long.MAX_VALUE, LoginResult.SUCCESS);

		// then
		assertThat(histories()).isEmpty();
	}

	@Test
	void 만든_지_90일이_지난_기록만_지운다() {
		// given
		Instant now = Instant.now();
		save(now.minus(Duration.ofDays(90)).minusSeconds(60));
		LoginHistory recent = save(now.minus(Duration.ofDays(90)).plusSeconds(60));

		// when
		int purged = loginHistoryService.purgeExpired();

		// then
		assertThat(purged).isPositive();
		assertThat(histories()).extracting(LoginHistory::getId).containsExactly(recent.getId());
	}

	@Test
	void 정리_작업은_1시간마다_실행한다() {
		assertThat(scheduledTaskHolder.getScheduledTasks()).map(ScheduledTask::getTask)
			.filteredOn((task) -> task.toString().contains("LoginHistoryService.purgeExpired"))
			.singleElement()
			.isInstanceOfSatisfying(FixedDelayTask.class, (task) -> {
				assertThat(task.getIntervalDuration()).isEqualTo(Duration.ofHours(1));
				assertThat(task.getInitialDelayDuration()).isEqualTo(Duration.ofHours(1));
			});
	}

	private MockHttpServletRequestBuilder callback() {
		return get(CALLBACK_URI).header(HttpHeaders.USER_AGENT, "test-agent").with((request) -> {
			request.setRemoteAddr(ip);
			return request;
		});
	}

	private MockHttpServletRequest request(String userAgent) {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.setRemoteAddr(ip);
		if (userAgent != null) {
			request.addHeader(HttpHeaders.USER_AGENT, userAgent);
		}
		return request;
	}

	/** 이 테스트의 IP로 남긴 기록. IP 원문이 아니라 해시로만 찾을 수 있다. */
	private List<LoginHistory> histories() {
		String ipHash = ipHasher.hash(ip);
		return loginHistoryRepository.findAll().stream().filter((h) -> h.getIpHash().equals(ipHash)).toList();
	}

	private LoginHistory save(Instant createdAt) {
		return loginHistoryRepository.save(new LoginHistory(null, AuthProvider.GOOGLE, LoginResult.FAIL,
				ipHasher.hash(ip), null, createdAt));
	}

	private long registerMember() {
		LoginMember member = memberRegistrationService.register(new SocialAccount(AuthProvider.GOOGLE,
				"login-history-test-" + UUID.randomUUID(), "집게 테스트", null, null));
		createdMemberIds.add(member.memberId());
		return member.memberId();
	}

}
