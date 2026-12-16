package com.soragae.jipge.global.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.soragae.jipge.global.config.SecurityConfig;
import com.soragae.jipge.global.logging.RequestIds;
import com.soragae.jipge.global.response.ErrorResponse;

import jakarta.servlet.RequestDispatcher;

/**
 * {@link GlobalErrorController}가 컨트롤러 밖의 오류를 공통 오류 형식으로 응답하는지 검증한다.
 *
 * <p>MockMvc는 ERROR dispatch를 재현하지 않으므로 {@link #errorDispatch}로 그 상태(오류 속성 + 원래 요청 ID 속성,
 * 비어 있는 MDC)를 직접 만든다.
 */
@WebMvcTest(GlobalErrorController.class)
@Import(SecurityConfig.class)
@ExtendWith(OutputCaptureExtension.class)
class GlobalErrorControllerTest {

	private static final String REQUEST_ID = "trace-error-page";

	private static final String ORIGINAL_PATH = "/api/members/me";

	@Autowired
	private MockMvc mockMvc;

	@Test
	void 필터에서_보낸_401_오류를_LOGIN_REQUIRED로_응답한다() throws Exception {
		// when: 필터가 response.sendError(401)을 호출해 /error로 넘어온 상황
		mockMvc.perform(errorDispatch(401))
			// then: Spring Boot 기본 형식(timestamp, path 등)이 아니라 공통 오류 형식이다
			.andExpect(status().isUnauthorized())
			.andExpect(content().contentType(ErrorResponse.MEDIA_TYPE))
			.andExpect(jsonPath("$.status").value(401))
			.andExpect(jsonPath("$.code").value("LOGIN_REQUIRED"))
			.andExpect(jsonPath("$.detail").value("로그인 후 이용할 수 있습니다."))
			.andExpect(jsonPath("$.requestId").value(REQUEST_ID))
			.andExpect(jsonPath("$.timestamp").doesNotExist())
			.andExpect(jsonPath("$.path").doesNotExist());
	}

	@Test
	void 필터에서_전파된_예외는_500으로_응답하고_원인은_로그에만_남긴다(CapturedOutput output) throws Exception {
		// given: 필터에서 처리되지 않은 예외
		String secret = "filter-secret-value";

		// when
		MvcResult result = mockMvc
			.perform(errorDispatch(500).requestAttr(RequestDispatcher.ERROR_EXCEPTION, new IllegalStateException(secret)))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
			.andExpect(jsonPath("$.requestId").value(REQUEST_ID))
			.andReturn();

		// then: 응답에는 원인이 담기지 않는다
		assertThat(result.getResponse().getContentAsString()).doesNotContain(secret);

		// then: MDC가 비어 있어도 요청 속성의 요청 ID로 원래 경로·원인과 함께 로그가 남는다
		assertThat(output.getOut()).contains("[rid=" + REQUEST_ID + "]")
			.contains("Request to " + ORIGINAL_PATH + " failed with 500")
			.contains(secret);
	}

	@Test
	void 공통_오류_코드가_없는_상태는_HTTP_ERROR로_응답한다() throws Exception {
		// when: 컨테이너가 413(요청 본문이 너무 큼)으로 넘겨준 상황
		mockMvc.perform(errorDispatch(413))
			// then
			.andExpect(status().isContentTooLarge())
			.andExpect(jsonPath("$.code").value(CommonErrorCode.HTTP_ERROR_CODE))
			.andExpect(jsonPath("$.title").value("Content Too Large"));
	}

	@Test
	void 오류_정보_없이_직접_호출하면_404로_응답한다() throws Exception {
		// when: 클라이언트가 /error를 직접 호출 (일반 요청이므로 RequestIdFilter가 실행된다)
		mockMvc.perform(get("/error").header(RequestIds.HEADER, REQUEST_ID))
			// then
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"))
			.andExpect(jsonPath("$.requestId").value(REQUEST_ID));
	}

	@Test
	void Accept가_JSON이_아니어도_오류_본문으로_응답한다() throws Exception {
		// when
		mockMvc.perform(errorDispatch(401).accept(MediaType.TEXT_HTML))
			// then: 본문 없는 406으로 바뀌지 않는다
			.andExpect(status().isUnauthorized())
			.andExpect(content().contentType(ErrorResponse.MEDIA_TYPE))
			.andExpect(jsonPath("$.code").value("LOGIN_REQUIRED"));
	}

	/** 서블릿 컨테이너가 오류를 {@code /error}로 넘겨줄 때의 요청을 만든다. */
	private MockHttpServletRequestBuilder errorDispatch(int statusCode) {
		return get("/error").requestAttr(RequestDispatcher.ERROR_STATUS_CODE, statusCode)
			.requestAttr(RequestDispatcher.ERROR_REQUEST_URI, ORIGINAL_PATH)
			.requestAttr(RequestIds.ATTRIBUTE, REQUEST_ID);
	}

}
