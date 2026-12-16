package com.soragae.jipge.global.config;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;

import org.apache.catalina.Lifecycle;
import org.apache.catalina.Pipeline;
import org.apache.catalina.Valve;
import org.apache.catalina.connector.Request;
import org.apache.catalina.connector.Response;
import org.apache.catalina.valves.ErrorReportValve;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatusCode;

import com.soragae.jipge.global.logging.RequestIds;
import com.soragae.jipge.global.response.ErrorResponse;

import tools.jackson.databind.json.JsonMapper;

/**
 * Tomcat이 Spring에 넘기기 전에 거부한 요청(잘못된 URL, 너무 큰 헤더 등)도 공통 오류 형식으로 응답하게 한다.
 *
 * <p>Tomcat의 기본 오류 페이지({@link ErrorReportValve})는 HTML이고 스택 트레이스와 서버 버전을 보여 준다.
 * 이런 요청은 {@code RequestIdFilter}와 예외 처리기를 거치지 않으므로, 컨테이너 단계의 오류 페이지 자체를 바꾼다.
 */
@Configuration(proxyBeanMethods = false)
public class TomcatErrorReportConfig {

	@Bean
	public WebServerFactoryCustomizer<TomcatServletWebServerFactory> problemErrorReportValveCustomizer(
			JsonMapper jsonMapper) {
		// 기본 오류 페이지는 Host가 시작될 때 추가되므로, 그 뒤(Context 시작 직전)에 교체한다.
		return factory -> factory.addContextCustomizers(context -> context.addLifecycleListener(event -> {
			if (!Lifecycle.BEFORE_START_EVENT.equals(event.getType())) {
				return;
			}
			Pipeline pipeline = context.getParent().getPipeline();
			for (Valve valve : pipeline.getValves()) {
				if (valve instanceof ErrorReportValve && !(valve instanceof ProblemErrorReportValve)) {
					pipeline.removeValve(valve);
				}
			}
			pipeline.addValve(new ProblemErrorReportValve(jsonMapper));
		}));
	}

	/** 본문이 아직 없는 오류 응답에만 공통 오류 형식의 본문을 쓴다. Spring이 이미 본문을 쓴 응답은 건드리지 않는다. */
	static final class ProblemErrorReportValve extends ErrorReportValve {

		private static final Logger log = LoggerFactory.getLogger(ProblemErrorReportValve.class);

		private final JsonMapper jsonMapper;

		ProblemErrorReportValve(JsonMapper jsonMapper) {
			this.jsonMapper = jsonMapper;
		}

		@Override
		protected void report(Request request, Response response, Throwable throwable) {
			int status = response.getStatus();
			if (status < 400 || response.getContentWritten() > 0 || !response.setErrorReported()) {
				return;
			}
			String requestId = RequestIds.current(request);
			if (RequestIds.UNKNOWN.equals(requestId)) {
				requestId = RequestIds.newId();
			}
			logRejected(request, status, requestId, throwable);

			ErrorResponse body = ErrorResponse.fromStatus(HttpStatusCode.valueOf(status), requestId);
			try {
				response.setContentType(ErrorResponse.MEDIA_TYPE.toString());
				response.setCharacterEncoding(StandardCharsets.UTF_8.name());
				response.setHeader(RequestIds.HEADER, requestId);
				Writer writer = response.getReporter();
				if (writer != null) {
					writer.write(jsonMapper.writeValueAsString(body));
					response.finishResponse();
				}
			} catch (IOException | IllegalStateException ignored) {
				// 클라이언트 연결이 끊긴 경우 등. 더 할 수 있는 일이 없다.
			}
		}

		/** 요청 로그(RequestIdFilter)에 남지 않는 요청이므로 여기서 한 줄 남긴다. 잘못된 요청일 수 있어 URL은 남기지 않는다. */
		private static void logRejected(Request request, int status, String requestId, Throwable throwable) {
			MDC.put(RequestIds.MDC_KEY, requestId);
			try {
				if (status >= 500 && throwable != null) {
					log.error("\"{}\" {} rejected by container", request.getMethod(), status, throwable);
				} else {
					log.warn("\"{}\" {} rejected by container", request.getMethod(), status);
				}
			} finally {
				MDC.remove(RequestIds.MDC_KEY);
			}
		}

	}

}
