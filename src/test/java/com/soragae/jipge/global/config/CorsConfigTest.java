package com.soragae.jipge.global.config;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.soragae.jipge.global.logging.RequestIds;

/**
 * {@link CorsConfig}가 허용한 출처의 브라우저 요청만 통과시키는지 검증한다.
 * {@code @WebMvcTest}는 일반 {@code @Configuration}을 불러오지 않으므로 {@link CorsConfig}를 직접 등록한다.
 */
@WebMvcTest(controllers = CorsConfigTest.TestController.class,
		properties = "jipge.cors.allowed-origins=" + CorsConfigTest.ALLOWED_ORIGIN + ",http://second.test")
@Import({ CorsConfig.class, SecurityConfig.class, CorsConfigTest.TestController.class })
class CorsConfigTest {

	static final String ALLOWED_ORIGIN = "http://allowed.test";

	private static final String PATH = "/test/cors";

	@Autowired
	private MockMvc mockMvc;

	@Test
	void 허용된_출처의_사전_요청에_허용_헤더로_응답한다() throws Exception {
		// when: 브라우저가 POST 요청 전에 보내는 OPTIONS 사전 요청
		mockMvc.perform(options(PATH).header(HttpHeaders.ORIGIN, ALLOWED_ORIGIN)
			.header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
			.header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization, Content-Type, X-Request-ID, X-CSRF-Token"))
			// then
			.andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, ALLOWED_ORIGIN))
			.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true"))
			.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_METHODS, containsString("POST")))
			.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, containsString("X-CSRF-Token")))
			.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_MAX_AGE, "3600"));
	}

	@Test
	void 여러_출처를_설정하면_두_번째_출처도_허용한다() throws Exception {
		// when
		mockMvc.perform(get(PATH).header(HttpHeaders.ORIGIN, "http://second.test"))
			// then: 쉼표로 구분한 설정값이 목록으로 읽혔다
			.andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://second.test"));
	}

	@Test
	void 허용된_출처의_요청에는_X_Request_ID를_노출_헤더로_알린다() throws Exception {
		// when
		mockMvc.perform(get(PATH).header(HttpHeaders.ORIGIN, ALLOWED_ORIGIN))
			// then: 브라우저 스크립트가 응답의 X-Request-ID를 읽을 수 있다
			.andExpect(status().isOk())
			.andExpect(header().exists(RequestIds.HEADER))
			.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, containsString("X-Request-ID")));
	}

	@Test
	void 허용되지_않은_출처의_요청은_403으로_거부한다() throws Exception {
		// when
		mockMvc.perform(get(PATH).header(HttpHeaders.ORIGIN, "http://evil.test"))
			// then: 허용 헤더가 없으므로 브라우저는 응답을 스크립트에 넘기지 않는다
			.andExpect(status().isForbidden())
			.andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
	}

	@Test
	void 허용하지_않은_메서드의_사전_요청은_403으로_거부한다() throws Exception {
		// when: 허용 목록에 없는 TRACE 메서드
		mockMvc.perform(options(PATH).header(HttpHeaders.ORIGIN, ALLOWED_ORIGIN)
			.header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "TRACE"))
			// then
			.andExpect(status().isForbidden());
	}

	@Test
	void Origin_헤더가_없는_요청은_CORS_검사_없이_처리한다() throws Exception {
		// when: 서버 간 호출이나 curl처럼 브라우저가 아닌 요청
		mockMvc.perform(get(PATH))
			// then
			.andExpect(status().isOk())
			.andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
	}

	/** CORS 검사 대상이 될 테스트 전용 컨트롤러. */
	@RestController
	static class TestController {

		@GetMapping(PATH)
		String ok() {
			return "ok";
		}

	}

}
