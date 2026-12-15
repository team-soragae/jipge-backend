package com.soragae.jipge.global.response;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.soragae.jipge.global.exception.CommonErrorCode;
import com.soragae.jipge.global.logging.RequestIds;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@link ErrorResponseWriter}가 필터 단계에서 공통 오류 응답을 올바르게 쓰는지 검증한다.
 */
class ErrorResponseWriterTest {

	private static final String REQUEST_ID = "trace-writer";

	private final JsonMapper jsonMapper = JsonMapper.builder().build();

	private final ErrorResponseWriter writer = new ErrorResponseWriter(jsonMapper);

	private final MockHttpServletRequest request = new MockHttpServletRequest();

	private final MockHttpServletResponse response = new MockHttpServletResponse();

	@Test
	void 오류_코드의_상태와_공통_형식의_JSON을_쓴다() throws Exception {
		// given: RequestIdFilter가 요청 속성에 요청 ID를 등록한 상태
		request.setAttribute(RequestIds.ATTRIBUTE, REQUEST_ID);

		// when
		writer.write(request, response, CommonErrorCode.UNAUTHORIZED);

		// then
		assertThat(response.getStatus()).isEqualTo(401);
		assertThat(response.getContentType()).startsWith("application/json");
		assertThat(response.getCharacterEncoding()).isEqualTo("UTF-8");

		JsonNode body = jsonMapper.readTree(response.getContentAsString());
		assertThat(body.get("code").asString()).isEqualTo("UNAUTHORIZED");
		assertThat(body.get("message").asString()).isEqualTo("인증이 필요합니다.");
		assertThat(body.has("detail")).as("detail은 값이 없어도 null로 존재한다").isTrue();
		assertThat(body.get("detail").isNull()).isTrue();
		assertThat(body.get("request_id").asString()).isEqualTo(REQUEST_ID);
	}

	@Test
	void 추가_정보를_detail에_담는다() throws Exception {
		// when
		writer.write(request, response, CommonErrorCode.FORBIDDEN, Map.of("required_role", "ADMIN"));

		// then
		JsonNode body = jsonMapper.readTree(response.getContentAsString());
		assertThat(body.get("detail").get("required_role").asString()).isEqualTo("ADMIN");
	}

	@Test
	void 요청_ID를_찾을_수_없으면_하이픈으로_쓴다() throws Exception {
		// when: 요청 속성과 MDC 모두에 요청 ID가 없는 상태
		writer.write(request, response, CommonErrorCode.UNAUTHORIZED);

		// then
		JsonNode body = jsonMapper.readTree(response.getContentAsString());
		assertThat(body.get("request_id").asString()).isEqualTo("-");
	}

	@Test
	void 버퍼에_먼저_쓰인_내용은_지우고_오류_응답만_보낸다() throws Exception {
		// given: 오류 전에 출력 스트림으로 일부 본문이 버퍼에 쓰인 상태 (아직 전송 전)
		response.getOutputStream().write("partial-content".getBytes());

		// when
		writer.write(request, response, CommonErrorCode.FORBIDDEN);

		// then
		assertThat(response.getContentAsString()).doesNotContain("partial-content").startsWith("{");
	}

	@Test
	void getWriter가_이미_호출된_응답에도_한글이_깨지지_않는_JSON을_쓴다() throws Exception {
		// given: 앞선 코드가 getWriter()를 호출해 출력 스트림을 쓸 수 없고, 문자 인코딩도 바꿀 수 없는 상태
		response.getWriter().write("partial-content");

		// when
		writer.write(request, response, CommonErrorCode.FORBIDDEN);

		// then: 한글이 \\uXXXX로 이스케이프되어 인코딩과 관계없이 원래 메시지로 읽힌다
		String content = response.getContentAsString();
		assertThat(content).doesNotContain("partial-content").contains("\\u");
		JsonNode body = jsonMapper.readTree(content);
		assertThat(body.get("code").asString()).isEqualTo("FORBIDDEN");
		assertThat(body.get("message").asString()).isEqualTo("접근 권한이 없습니다.");
	}

	@Test
	void 이미_전송이_시작된_응답에는_아무것도_쓰지_않는다() throws Exception {
		// given
		response.setStatus(200);
		response.setCommitted(true);

		// when
		writer.write(request, response, CommonErrorCode.UNAUTHORIZED);

		// then: 상태와 본문이 바뀌지 않는다
		assertThat(response.getStatus()).isEqualTo(200);
		assertThat(response.getContentAsString()).isEmpty();
	}

}
