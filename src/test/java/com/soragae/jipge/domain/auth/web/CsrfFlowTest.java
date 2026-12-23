package com.soragae.jipge.domain.auth.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Objects;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

import jakarta.servlet.http.Cookie;

/** CSRF 검사를 켠 상태에서 토큰 발급과 이중 제출 검사를 실제 필터 체인으로 검증한다(jipge-infra DB·Valkey 필요). */
@SpringBootTest(properties = "jipge.csrf.enforced=true")
@AutoConfigureMockMvc
class CsrfFlowTest {

	private static final String LOGOUT = "/api/v1/auth/logout";

	@Autowired
	private MockMvc mockMvc;

	@Test
	void 스크립트가_읽을_수_있는_쿠키로_토큰을_발급한다() throws Exception {
		MockHttpServletResponse response = mockMvc.perform(get("/api/v1/auth/csrf"))
			.andExpect(status().isNoContent())
			.andReturn()
			.getResponse();

		assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).startsWith("XSRF-TOKEN=")
			.contains("Path=/", "Secure")
			.doesNotContain("HttpOnly");
		// MockHttpServletResponse는 SameSite를 헤더에 쓰지 않아 쿠키 속성으로 확인한다.
		assertThat(Objects.requireNonNull(response.getCookie("XSRF-TOKEN")).getAttribute("SameSite")).isEqualTo("Lax");
	}

	@Test
	void 쿠키와_헤더가_같으면_통과한다() throws Exception {
		Cookie cookie = issue();

		mockMvc.perform(post(LOGOUT).cookie(cookie).header("X-CSRF-Token", cookie.getValue()))
			.andExpect(status().isNoContent());
	}

	@Test
	void 헤더나_쿠키가_없거나_값이_다르면_거부한다() throws Exception {
		Cookie cookie = issue();

		mockMvc.perform(post(LOGOUT).cookie(cookie))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("CSRF_INVALID"));
		mockMvc.perform(post(LOGOUT).header("X-CSRF-Token", cookie.getValue()))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("CSRF_INVALID"));
		mockMvc.perform(post(LOGOUT).cookie(cookie).header("X-CSRF-Token", "other"))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("CSRF_INVALID"));
	}

	@Test
	void 조회_요청과_내부_API는_검사하지_않는다() throws Exception {
		mockMvc.perform(get("/api/v1/terms")).andExpect(status().isOk());
		mockMvc.perform(post("/internal/v1/runs/complete").contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isUnprocessableContent());
	}

	private Cookie issue() throws Exception {
		return Objects.requireNonNull(
				mockMvc.perform(get("/api/v1/auth/csrf")).andReturn().getResponse().getCookie("XSRF-TOKEN"));
	}

}
