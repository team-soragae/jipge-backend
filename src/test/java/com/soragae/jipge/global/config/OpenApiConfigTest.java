package com.soragae.jipge.global.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.soragae.jipge.global.logging.RequestIds;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;

/**
 * {@link OpenApiConfig}가 API 문서에 공통 정보를 올바르게 넣는지 검증한다.
 */
class OpenApiConfigTest {

	private final OpenApiConfig config = new OpenApiConfig();

	@Test
	void 문서_기본_정보를_설정한다() {
		// when
		OpenAPI openApi = config.jipgeOpenApi();

		// then
		assertThat(openApi.getInfo().getTitle()).isEqualTo("집게(Jipge) Backend API");
		assertThat(openApi.getInfo().getVersion()).isEqualTo(OpenApiConfig.API_VERSION);
	}

	@Test
	void 공통_오류_응답_스키마를_Problem_Details_필드로_등록한다() {
		// when
		var schemas = config.jipgeOpenApi().getComponents().getSchemas();
		Schema<?> errorSchema = schemas.get("ErrorResponse");

		// then: 문서의 필드 이름이 실제 응답(JSON)과 같아야 프론트엔드가 문서를 믿고 개발할 수 있다
		assertThat(errorSchema).isNotNull();
		assertThat(errorSchema.getProperties())
			.containsKeys("type", "title", "status", "code", "detail", "retryable", "requestId", "errors")
			.doesNotContainKey("request_id");
		assertThat(schemas).as("검증 실패 항목 스키마도 함께 등록된다").containsKey("FieldErrorDetail");
	}

	@Test
	void 모든_API에_기본_오류_응답과_X_Request_ID_헤더를_추가한다() {
		// given: GET(200, 404)과 POST(201) 응답이 있는 문서
		OpenAPI openApi = new OpenAPI().paths(new Paths()
			.addPathItem("/members", new PathItem()
				.get(operation("200", "404"))
				.post(operation("201"))));

		// when
		config.commonResponseCustomizer().customise(openApi);

		// then
		openApi.getPaths().values().forEach(pathItem -> pathItem.readOperations().forEach(operation -> {
			ApiResponse defaultResponse = operation.getResponses().get("default");
			assertThat(defaultResponse.getContent().get("application/problem+json").getSchema().get$ref())
				.isEqualTo("#/components/schemas/ErrorResponse");
			operation.getResponses()
				.values()
				.forEach(response -> assertThat(response.getHeaders()).containsKey(RequestIds.HEADER));
		}));
	}

	@Test
	void 경로가_없거나_응답이_없는_문서도_오류_없이_처리한다() {
		// given
		OpenAPI emptyDocument = new OpenAPI();
		OpenAPI noResponses = new OpenAPI().paths(new Paths().addPathItem("/health", new PathItem().get(new Operation())));

		// when & then: 예외가 발생하지 않는다
		config.commonResponseCustomizer().customise(emptyDocument);
		config.commonResponseCustomizer().customise(noResponses);
	}

	private static Operation operation(String... statusCodes) {
		ApiResponses responses = new ApiResponses();
		for (String statusCode : statusCodes) {
			responses.addApiResponse(statusCode, new ApiResponse().description(statusCode));
		}
		return new Operation().responses(responses);
	}

}
