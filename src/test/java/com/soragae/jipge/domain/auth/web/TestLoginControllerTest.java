package com.soragae.jipge.domain.auth.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import com.soragae.jipge.domain.auth.history.LoginHistory;
import com.soragae.jipge.domain.auth.history.LoginHistoryRepository;
import com.soragae.jipge.domain.auth.history.LoginResult;
import com.soragae.jipge.domain.auth.token.DeviceSessionStore;
import com.soragae.jipge.domain.auth.token.SessionTokenService;
import com.soragae.jipge.domain.member.repository.MemberRepository;

import jakarta.servlet.http.Cookie;

/**
 * 점검용 테스트 로그인을 local 프로필에서 검증한다(jipge-infra DB·Valkey 필요).
 *
 * <p>local 프로필의 쿠키 이름은 접두어가 없는 {@code session}, {@code refresh}다. 개발자가 로컬에서 쓰는 테스트 회원(낮은
 * 번호)과 겹치지 않도록 가장 큰 번호를 쓰고, 만든 회원과 기기 세션은 테스트가 끝나면 지운다. 다른 프로필에서 이 경로가
 * 없는지는 {@code MeControllerTest}가 확인한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
class TestLoginControllerTest {

	private static final String SESSION_COOKIE = "session";

	private static final String TEST_LOGIN = "/api/v1/auth/test-login?account=99";

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private SessionTokenService sessionTokenService;

	@Autowired
	private DeviceSessionStore deviceSessionStore;

	@Autowired
	private MemberRepository memberRepository;

	@Autowired
	private LoginHistoryRepository loginHistoryRepository;

	private final Set<Long> createdMemberIds = new HashSet<>();

	@AfterEach
	void cleanUp() {
		createdMemberIds.forEach((memberId) -> {
			deviceSessionStore.deleteAll(memberId);
			loginHistoryRepository.deleteAll(historiesOf(memberId));
		});
		memberRepository.deleteAllById(createdMemberIds);
	}

	@Test
	void 테스트_회원으로_로그인하고_프론트엔드_메인_화면으로_보낸다() throws Exception {
		// when
		MockHttpServletResponse response = login(TEST_LOGIN);

		// then: 약관 동의 없이 바로 이용할 수 있는 회원으로 로그인된다
		assertThat(response.getHeader(HttpHeaders.LOCATION)).endsWith("/");
		assertThat(response.getCookie("refresh")).isNotNull();
		mockMvc.perform(get("/api/v1/me").cookie(response.getCookie(SESSION_COOKIE)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.nickname").value("테스트 회원 99"))
			.andExpect(jsonPath("$.status").value("ACTIVE"));
	}

	@Test
	void 같은_번호로_다시_로그인하면_같은_회원이다() throws Exception {
		// when
		long first = memberIdOf(login(TEST_LOGIN));
		long second = memberIdOf(login(TEST_LOGIN));

		// then: 로그인할 때마다 기록이 하나씩 남는다
		assertThat(second).isEqualTo(first);
		assertThat(historiesOf(first)).hasSize(2)
			.allSatisfy((history) -> assertThat(history.getResult()).isEqualTo(LoginResult.SUCCESS));
	}

	@Test
	void 번호가_범위를_벗어나면_VALIDATION_FAILED로_응답한다() throws Exception {
		mockMvc.perform(get("/api/v1/auth/test-login?account=0"))
			.andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
	}

	private MockHttpServletResponse login(String url) throws Exception {
		MockHttpServletResponse response = mockMvc.perform(get(url))
			.andExpect(status().isFound())
			.andReturn()
			.getResponse();
		createdMemberIds.add(memberIdOf(response));
		return response;
	}

	private List<LoginHistory> historiesOf(long memberId) {
		return loginHistoryRepository.findAll()
			.stream()
			.filter((history) -> Objects.equals(history.getMemberId(), memberId))
			.toList();
	}

	private long memberIdOf(MockHttpServletResponse response) {
		Cookie session = Objects.requireNonNull(response.getCookie(SESSION_COOKIE));
		return sessionTokenService.verify(session.getValue()).orElseThrow().memberId();
	}

}
