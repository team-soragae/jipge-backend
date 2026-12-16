package com.soragae.jipge.global.config;

import java.util.Map;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.soragae.jipge.global.logging.RequestIds;
import com.soragae.jipge.global.response.ErrorResponse;

import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;

/**
 * API 문서(Swagger UI: {@code /swagger-ui/index.html})의 공통 정보. 운영({@code prod})에서는 문서를 끈다.
 *
 * <p>프론트엔드가 문서만 보고 오류 형식과 요청 추적 방법을 알 수 있도록 {@link ErrorResponse} 스키마, 모든 API의 기본 오류 응답,
 * 모든 응답의 {@code X-Request-ID} 헤더를 문서에 넣는다. 인증 방식은 소셜 로그인 작업에서 보안 스키마로 추가한다.
 *
 * <p>springdoc은 기본적으로 어떤 API도 참조하지 않는 스키마를 문서에서 지우므로, {@code application.yaml}에서
 * {@code springdoc.remove-broken-reference-definitions}를 끈다. 끄지 않으면 API가 없을 때 오류 형식이 문서에서 사라진다.
 */
@Configuration(proxyBeanMethods = false)
public class OpenApiConfig {

	static final String API_VERSION = "v1";

	@Bean
	public OpenAPI jipgeOpenApi() {
		Info info = new Info().title("집게(Jipge) Backend API")
			.description("주거 AI 에이전트 '집게'의 백엔드 API 문서. "
					+ "모든 오류는 ErrorResponse(Problem Details) 형식으로 응답하며, 응답 헤더의 X-Request-ID로 요청을 추적할 수 있다.")
			.version(API_VERSION);

		// readAll: 검증 실패 항목(FieldErrorDetail)처럼 ErrorResponse가 참조하는 스키마까지 함께 등록한다.
		Map<String, Schema> errorSchemas = ModelConverters.getInstance().readAll(ErrorResponse.class);
		Components components = new Components();
		errorSchemas.forEach(components::addSchemas);

		return new OpenAPI().info(info).components(components);
	}

	/**
	 * 모든 API에 공통으로 해당하는 내용을 API마다 적지 않고 여기서 한 번에 추가한다.
	 * 오류 응답은 OpenAPI의 {@code default} 응답(정의하지 않은 모든 상태)으로 넣는다.
	 */
	@Bean
	public OpenApiCustomizer commonResponseCustomizer() {
		Header requestIdHeader = new Header()
			.description("요청 추적 ID. 장애 문의 시 이 값을 전달하면 서버 로그에서 요청을 찾을 수 있다.")
			.schema(new StringSchema().example("3f9a1c0e8b2d4f6a9e7c5b1d2a3f4e5c"));
		ApiResponse errorResponse = new ApiResponse().description("오류 응답 (Problem Details)")
			.content(new Content().addMediaType(ErrorResponse.MEDIA_TYPE.toString(),
					new MediaType().schema(new Schema<>().$ref("#/components/schemas/ErrorResponse"))));

		return openApi -> {
			if (openApi.getPaths() == null) {
				return;
			}
			openApi.getPaths()
				.values()
				.forEach(pathItem -> pathItem.readOperations().forEach(operation -> {
					if (operation.getResponses() == null) {
						return;
					}
					operation.getResponses().putIfAbsent("default", errorResponse);
					operation.getResponses()
						.values()
						.forEach(response -> response.addHeaderObject(RequestIds.HEADER, requestIdHeader));
				}));
		};
	}

}
