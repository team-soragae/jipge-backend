package com.soragae.jipge.domain.guest;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** 외부 테스트의 기본 설정에서 비회원 이용을 막는지 검증한다(jipge-infra DB·Valkey 필요). */
@SpringBootTest
@AutoConfigureMockMvc
class GuestDisabledFlowTest {

	private static final String GUEST_ID = "g_01ARZ3NDEKTSV4RRFFQ69G5FAV";

	@Autowired
	private MockMvc mockMvc;

	@Test
	void 비회원은_세션을_시작할_수_없다() throws Exception {
		mockMvc.perform(post("/api/v1/guest"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("LOGIN_REQUIRED"))
			.andExpect(cookie().doesNotExist("__Host-guest"));
	}

	@Test
	void 비회원의_질문과_탭_실행을_접수하지_않는다() throws Exception {
		mockMvc.perform(post("/internal/v1/conversations/{id}/turns", "c_01ARZ3NDEKTSV4RRFFQ69G5FAV")
			.header("X-Guest-Id", GUEST_ID)
			.header("X-Client-IP", "203.0.113.10")
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"clientMessageId\":\"cm-1\",\"input\":{\"type\":\"message\",\"text\":\"추천해줘\"}}"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("LOGIN_REQUIRED"));
		mockMvc.perform(post("/internal/v1/runs").header("X-Guest-Id", GUEST_ID))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("LOGIN_REQUIRED"));
	}

}
