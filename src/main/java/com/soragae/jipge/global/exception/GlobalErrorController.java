package com.soragae.jipge.global.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.soragae.jipge.global.logging.RequestIds;
import com.soragae.jipge.global.response.ErrorResponse;

import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;

/**
 * 컨트롤러 밖(필터에서 전파된 예외, {@code sendError})의 오류를 공통 오류 응답으로 바꾼다.
 *
 * <p>이런 오류는 {@link GlobalExceptionHandler}에 도달하지 않고 서블릿 컨테이너가 {@code /error}로 다시 보낸다
 * (ERROR dispatch). 이 빈이 등록되면 다른 형식({@code timestamp}, {@code path})으로 응답하는 Spring Boot 기본 처리기는
 * 등록되지 않는다. 클라이언트가 호출하는 API가 아니므로 API 문서에서는 숨긴다.
 *
 * <p>ERROR dispatch에서는 {@code RequestIdFilter}가 다시 실행되지 않아 MDC가 비어 있으므로,
 * 요청 속성에 남은 원래 요청 ID를 사용한다.
 */
@Hidden
@RestController
public class GlobalErrorController implements ErrorController {

	private static final Logger log = LoggerFactory.getLogger(GlobalErrorController.class);

	/** 오류 상태가 없으면 클라이언트가 {@code /error}를 직접 호출한 것이므로 404로 응답한다. */
	@RequestMapping("${server.error.path:/error}")
	public ResponseEntity<ErrorResponse> handleError(HttpServletRequest request) {
		HttpStatusCode status = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE) instanceof Integer statusCode
				? HttpStatusCode.valueOf(statusCode)
				: HttpStatus.NOT_FOUND;
		String requestId = RequestIds.current(request);

		if (status.is5xxServerError()) {
			logServerError(request, status, requestId);
		}
		// Content-Type을 직접 지정해 Accept가 JSON이 아닌 요청에도 본문을 쓴다.
		return ResponseEntity.status(status)
			.contentType(ErrorResponse.MEDIA_TYPE)
			.body(ErrorResponse.fromStatus(status, requestId));
	}

	/** 로그에 요청 ID가 찍히도록 잠시 MDC에 등록했다가 지운다. */
	private void logServerError(HttpServletRequest request, HttpStatusCode status, String requestId) {
		MDC.put(RequestIds.MDC_KEY, requestId);
		try {
			Object path = request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI);
			if (request.getAttribute(RequestDispatcher.ERROR_EXCEPTION) instanceof Throwable throwable) {
				log.error("Request to {} failed with {}", path, status.value(), throwable);
			} else {
				log.error("Request to {} failed with {}", path, status.value());
			}
		} finally {
			MDC.remove(RequestIds.MDC_KEY);
		}
	}

}
