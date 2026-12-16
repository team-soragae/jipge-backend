package com.soragae.jipge.global.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;

import com.soragae.jipge.global.config.SecurityConfig;

/**
 * {@link RequestIdFilter}의 요청 ID 결정·전달·정리와 요청 로그를 검증한다. (DB 불필요)
 */
@WebMvcTest(RequestIdFilterTest.TestController.class)
@Import({ SecurityConfig.class, RequestIdFilterTest.TestController.class })
@ExtendWith(OutputCaptureExtension.class)
class RequestIdFilterTest {

	/** 테스트 전용 컨트롤러의 경로. 실제 API와 겹치지 않도록 {@code /test} 아래에 둔다. */
	private static final String PATH = "/test/request-id";

	/** 새로 생성된 요청 ID의 형식: 하이픈을 뺀 UUID(소문자 16진수 32자). */
	private static final String GENERATED_ID_PATTERN = "^[0-9a-f]{32}$";

	@Autowired
	private MockMvc mockMvc;

	@Test
	void 헤더가_없으면_새_요청_ID를_생성해_응답_헤더에_넣는다() throws Exception {
		// when: X-Request-ID 헤더 없이 요청
		MvcResult result = mockMvc.perform(get(PATH))
			.andExpect(status().isOk())
			.andReturn();

		// then: 서버가 만든 ID가 응답 헤더에 담긴다
		String requestId = result.getResponse().getHeader(RequestIds.HEADER);
		assertThat(requestId).matches(GENERATED_ID_PATTERN);
	}

	@Test
	void 허용_형식의_헤더는_그대로_이어받는다() throws Exception {
		// given: 허용 문자(영문, 숫자, . _ -)만으로 된 ID
		String requestId = "front-123_abc.DEF";

		// when & then: 같은 값이 응답 헤더로 돌아온다
		mockMvc.perform(get(PATH).header(RequestIds.HEADER, requestId))
			.andExpect(status().isOk())
			.andExpect(header().string(RequestIds.HEADER, requestId));
	}

	@Test
	void 허용_문자가_아닌_헤더는_새_요청_ID로_바꾼다() throws Exception {
		// given: 따옴표와 공백으로 가짜 로그 줄을 흉내 낸 값 (로그 위조 시도)
		String forged = "abc\" 200 0.1ms fake-log";

		// when
		MvcResult result = mockMvc.perform(get(PATH).header(RequestIds.HEADER, forged))
			.andExpect(status().isOk())
			.andReturn();

		// then: 요청은 정상 처리되고, ID만 새 값으로 대체된다
		assertThat(result.getResponse().getHeader(RequestIds.HEADER))
			.isNotEqualTo(forged)
			.matches(GENERATED_ID_PATTERN);
	}

	@Test
	void 길이가_64자를_넘는_헤더는_새_요청_ID로_바꾼다() throws Exception {
		// given: 허용 문자이지만 최대 길이(64자)를 1자 넘는 값
		String tooLong = "a".repeat(65);

		// when
		MvcResult result = mockMvc.perform(get(PATH).header(RequestIds.HEADER, tooLong))
			.andExpect(status().isOk())
			.andReturn();

		// then
		assertThat(result.getResponse().getHeader(RequestIds.HEADER)).matches(GENERATED_ID_PATTERN);
	}

	@Test
	void 요청_처리_중에는_MDC와_요청_속성에서_같은_ID를_읽을_수_있다() throws Exception {
		// given
		String requestId = "trace-001";

		// when & then: 컨트롤러가 읽은 "MDC 값,요청 속성 값"이 모두 같은 ID다
		mockMvc.perform(get(PATH).header(RequestIds.HEADER, requestId))
			.andExpect(status().isOk())
			.andExpect(content().string(requestId + "," + requestId));
	}

	@Test
	void 요청이_끝나면_MDC에서_요청_ID를_지운다() throws Exception {
		// when: MockMvc는 테스트와 같은 스레드에서 요청을 처리한다
		mockMvc.perform(get(PATH).header(RequestIds.HEADER, "trace-002"))
			.andExpect(status().isOk());

		// then: 스레드가 재사용되어도 이전 요청의 ID가 남지 않는다
		assertThat(MDC.get(RequestIds.MDC_KEY)).isNull();
	}

	@Test
	void 요청_로그에_요청_ID와_메서드_경로_상태_코드를_남긴다(CapturedOutput output) throws Exception {
		// given: 개인정보(전화번호)가 담긴 쿼리 문자열
		String phoneNumber = "01012345678";

		// when
		mockMvc.perform(get(PATH).queryParam("phone", phoneNumber).header(RequestIds.HEADER, "trace-003"))
			.andExpect(status().isOk());

		// then: application.yaml의 로그 패턴과 필터의 로그 형식이 함께 적용되고, 쿼리 값은 남지 않는다
		assertThat(output.getOut())
			.containsPattern("\\[rid=trace-003\\] .*\"GET /test/request-id\" 200 \\d+\\.\\dms")
			.doesNotContain(phoneNumber);
	}

	/** 필터가 등록한 요청 ID를 컨트롤러에서 읽을 수 있는지 확인하는 테스트 전용 컨트롤러. */
	@RestController
	static class TestController {

		/** 컨트롤러 실행 시점의 {@code "MDC 값,요청 속성 값"}을 반환한다. */
		@GetMapping(PATH)
		String requestId(HttpServletRequest request) {
			return MDC.get(RequestIds.MDC_KEY) + "," + request.getAttribute(RequestIds.ATTRIBUTE);
		}

	}

}
