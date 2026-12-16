package com.soragae.jipge.global.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 실제로 제공되는 API 문서({@code /v3/api-docs})에 오류 응답 스키마가 남아 있는지 검증한다.
 *
 * <p>{@link OpenApiConfigTest}는 설정 빈이 만든 문서만 보므로, springdoc이 최종 문서를 만들며 참조되지 않는 스키마를
 * 지우는 단계는 이 테스트로만 확인할 수 있다. 전체 애플리케이션을 띄우므로 jipge-infra의 DB가 필요하다.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class OpenApiDocsIntegrationTest {

	@LocalServerPort
	private int port;

	@Test
	void 제공되는_API_문서에_오류_응답_스키마가_있다() throws IOException, InterruptedException {
		// when
		HttpResponse<String> response = HttpClient.newHttpClient()
			.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v3/api-docs")).build(),
					HttpResponse.BodyHandlers.ofString());

		// then
		assertThat(response.statusCode()).isEqualTo(200);
		JsonNode schemas = JsonMapper.builder().build().readTree(response.body()).path("components").path("schemas");
		assertThat(schemas.has("ErrorResponse")).as("ErrorResponse 스키마").isTrue();
		assertThat(schemas.path("ErrorResponse").path("properties").has("requestId")).isTrue();
		assertThat(schemas.has("FieldErrorDetail")).as("FieldErrorDetail 스키마").isTrue();
	}

}
