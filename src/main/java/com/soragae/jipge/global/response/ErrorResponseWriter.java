package com.soragae.jipge.global.response;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import com.soragae.jipge.global.exception.ErrorCode;
import com.soragae.jipge.global.logging.RequestIds;

import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.core.json.JsonWriteFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * 컨트롤러 밖(필터, Spring Security 처리기)에서 공통 오류 응답을 쓴다.
 * 필터마다 JSON을 직접 만들면 형식이 어긋나기 쉬워 이 클래스로 통일한다.
 *
 * <pre>{@code
 * http.exceptionHandling(handler -> handler
 *     .authenticationEntryPoint((request, response, e) -> writer.write(request, response, CommonErrorCode.UNAUTHORIZED))
 *     .accessDeniedHandler((request, response, e) -> writer.write(request, response, CommonErrorCode.FORBIDDEN)));
 * }</pre>
 *
 * <p>컨트롤러 응답과 같은 JSON 설정이 적용되도록 Spring Boot가 만든 {@link JsonMapper}를 사용한다.
 */
@Component
public class ErrorResponseWriter {

	private static final Logger log = LoggerFactory.getLogger(ErrorResponseWriter.class);

	private final JsonMapper jsonMapper;

	public ErrorResponseWriter(JsonMapper jsonMapper) {
		this.jsonMapper = jsonMapper;
	}

	public void write(HttpServletRequest request, HttpServletResponse response, ErrorCode errorCode)
			throws IOException {
		write(request, response, errorCode, null);
	}

	/**
	 * 오류 응답을 쓴다. 전송이 이미 시작된 응답은 상태를 바꿀 수 없으므로 로그만 남기고,
	 * 아직 전송 전이면 버퍼에 먼저 쓰인 내용을 지우고 오류 응답만 보낸다.
	 */
	public void write(HttpServletRequest request, HttpServletResponse response, ErrorCode errorCode,
			@Nullable Object detail) throws IOException {
		if (response.isCommitted()) {
			log.warn("Response already committed. Cannot write error response: {}", errorCode.code());
			return;
		}
		ErrorResponse body = ErrorResponse.of(errorCode, errorCode.message(), detail, RequestIds.current(request));

		response.resetBuffer();
		response.setStatus(errorCode.status().value());
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());

		ServletOutputStream outputStream;
		try {
			outputStream = response.getOutputStream();
		} catch (IllegalStateException writerAlreadyUsed) {
			writeWithExistingWriter(response, body);
			return;
		}
		jsonMapper.writeValue(outputStream, body);
	}

	/**
	 * 앞선 코드가 {@code getWriter()}를 이미 호출한 경우. 이때는 문자 인코딩을 바꿀 수 없어 한글이 깨질 수 있으므로,
	 * ASCII가 아닌 문자를 {@code \\uXXXX}로 이스케이프해 어떤 인코딩에서도 같은 JSON이 되게 한다.
	 */
	private void writeWithExistingWriter(HttpServletResponse response, ErrorResponse body) throws IOException {
		String json = jsonMapper.writer().with(JsonWriteFeature.ESCAPE_NON_ASCII).writeValueAsString(body);
		response.getWriter().write(json);
		response.getWriter().flush();
	}

}
