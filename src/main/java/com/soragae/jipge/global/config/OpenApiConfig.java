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
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;

/**
 * API 문서(Swagger UI: {@code /swagger-ui/index.html})의 공통 정보. 운영({@code prod})에서는 문서를 끈다.
 *
 * <p>프론트엔드가 문서만 보고 오류 형식과 요청 추적 방법을 알 수 있도록 {@link ErrorResponse} 스키마와
 * 모든 응답의 {@code X-Request-ID} 헤더를 문서에 넣는다. 인증 방식은 소셜 로그인 작업에서 보안 스키마로 추가한다.
 */
@Configuration(proxyBeanMethods = false)
public class OpenApiConfig {

	static final String API_VERSION = "v1";

	@Bean
	public OpenAPI jipgeOpenApi() {
		Info info = new Info().title("집게(Jipge) Backend API")
			.description("주거 AI 에이전트 '집게'의 백엔드 API 문서. "
					+ "모든 오류는 ErrorResponse 형식으로 응답하며, 응답 헤더의 X-Request-ID로 요청을 추적할 수 있다.")
			.version(API_VERSION);

		Map<String, Schema> errorSchemas = ModelConverters.getInstance().read(ErrorResponse.class);
		Components components = new Components();
		errorSchemas.forEach(components::addSchemas);

		return new OpenAPI().info(info).components(components);
	}

	/** 모든 응답에 헤더가 붙으므로 API마다 적지 않고 여기서 한 번에 추가한다. */
	@Bean
	public OpenApiCustomizer requestIdHeaderCustomizer() {
		Header requestIdHeader = new Header()
			.description("요청 추적 ID. 장애 문의 시 이 값을 전달하면 서버 로그에서 요청을 찾을 수 있다.")
			.schema(new StringSchema().example("3f9a1c0e8b2d4f6a9e7c5b1d2a3f4e5c"));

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
					operation.getResponses()
						.values()
						.forEach(response -> response.addHeaderObject(RequestIds.HEADER, requestIdHeader));
				}));
		};
	}

}
