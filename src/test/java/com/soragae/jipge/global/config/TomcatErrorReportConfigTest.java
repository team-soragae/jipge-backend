package com.soragae.jipge.global.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Tomcat이 Spring에 넘기기 전에 거부한 요청도 공통 오류 형식으로 응답하는지 실제 서버로 검증한다.
 *
 * <p>MockMvc는 Tomcat을 거치지 않으므로 실제 서버(임의 포트)를 띄운다. HTTP 클라이언트는 잘못된 URL을 보내기 전에
 * 막으므로 소켓으로 요청을 직접 쓴다. 전체 애플리케이션을 띄우므로 jipge-infra의 DB가 필요하다.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class TomcatErrorReportConfigTest {

	@LocalServerPort
	private int port;

	@Test
	void 잘못된_URL은_HTML이_아니라_공통_오류_형식으로_응답한다() throws IOException {
		// when: Tomcat이 거부하는 잘못된 퍼센트 인코딩
		String response = send("GET /api/%zz HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n");

		// then
		assertContainerError(response);
	}

	@Test
	void 너무_큰_헤더는_스택_트레이스_없이_공통_오류_형식으로_응답한다() throws IOException {
		// when: Tomcat 기본 상한(8KB)을 넘는 헤더
		String bigHeader = "X-Big: " + "a".repeat(10_000) + "\r\n";
		String response = send("GET /api/x HTTP/1.1\r\nHost: localhost\r\n" + bigHeader + "Connection: close\r\n\r\n");

		// then
		assertContainerError(response);
	}

	/** 400 + Problem Details + 요청 ID, 그리고 Tomcat 기본 페이지의 내부 정보(서버 버전, 스택 트레이스)가 없어야 한다. */
	private static void assertContainerError(String response) {
		assertThat(response).startsWith("HTTP/1.1 400")
			.containsIgnoringCase("Content-Type: application/problem+json")
			.containsIgnoringCase("X-Request-ID: ")
			.contains("\"code\":\"BAD_REQUEST\"")
			.contains("\"requestId\":\"")
			.doesNotContain("Apache Tomcat")
			.doesNotContain("<html")
			.doesNotContain("Exception");
	}

	private String send(String rawRequest) throws IOException {
		try (Socket socket = new Socket("localhost", port)) {
			OutputStream out = socket.getOutputStream();
			out.write(rawRequest.getBytes(StandardCharsets.ISO_8859_1));
			out.flush();
			InputStream in = socket.getInputStream();
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

}
