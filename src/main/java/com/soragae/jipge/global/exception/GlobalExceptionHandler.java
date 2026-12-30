package com.soragae.jipge.global.exception;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import com.soragae.jipge.global.logging.RequestIds;
import com.soragae.jipge.global.response.ErrorResponse;
import com.soragae.jipge.global.response.ErrorResponse.FieldErrorDetail;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Path;

/**
 * 컨트롤러 처리 중 발생한 예외를 공통 오류 응답({@link ErrorResponse})으로 바꾼다.
 * 필터 단계의 오류는 {@link GlobalErrorController}가 처리한다.
 *
 * <ul>
 *   <li>{@link ResponseEntityExceptionHandler}를 상속해 Spring MVC 표준 예외(잘못된 JSON, 없는 경로, 405 등)의
 *       상태와 헤더({@code Allow} 등)는 그대로 쓰고 본문만 바꾼다. 표준 예외를 하나씩 처리하면 빠뜨리기 쉽다.</li>
 *   <li>입력 형식 오류(Spring MVC의 400)와 검증 실패는 명세에 따라 422 {@code VALIDATION_FAILED}로 응답한다.</li>
 *   <li>Content-Type을 직접 지정한다. 지정하지 않으면 {@code Accept}가 JSON이 아닌 요청에서 응답을 쓰지 못해
 *       본문 없는 406으로 바뀐다.</li>
 *   <li>예외 메시지와 스택 트레이스는 클래스 이름·SQL·입력값이 섞일 수 있어 응답에 넣지 않고 로그에만 남긴다.</li>
 *   <li>DB·Valkey에 연결할 수 없거나 응답이 시간 안에 오지 않으면 503 {@code UPSTREAM_UNAVAILABLE}로 응답한다. 잠시 뒤
 *       다시 시도하면 성공할 수 있는 일시 장애이므로, 프론트엔드가 로그아웃이 아니라 재시도로 처리하게 한다.</li>
 *   <li>로그: 5xx는 ERROR(스택 포함), {@link BusinessException}의 4xx는 WARN, 그 밖의 4xx는 요청 로그로 충분해 남기지 않는다.
 *       단, 401(로그인 필요·세션 만료)은 세션 JWT가 만료될 때마다 정상적으로 생기므로 INFO로 남긴다.</li>
 * </ul>
 *
 * <p>Spring Security를 추가할 때 주의: 아래의 {@code Exception} 처리기가 권한·인증 예외까지 잡아 500으로 응답하므로,
 * {@code AccessDeniedException}·{@code AuthenticationException}을 따로 처리해야 한다.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

	@ExceptionHandler(BusinessException.class)
	public ResponseEntity<ErrorResponse> handleBusinessException(BusinessException exception,
			HttpServletRequest request) {
		ErrorCode errorCode = exception.getErrorCode();
		if (errorCode.status().is5xxServerError()) {
			log.error("{}: {}", errorCode.code(), exception.getMessage(), exception);
		}
		else if (errorCode.status() == HttpStatus.UNAUTHORIZED) {
			log.info("{}: {}", errorCode.code(), exception.getMessage());
		}
		else {
			log.warn("{}: {}", errorCode.code(), exception.getMessage());
		}
		ErrorResponse body = ErrorResponse.of(errorCode, exception.getMessage(), RequestIds.current(request));
		Duration retryAfter = exception.getRetryAfter();
		if (retryAfter == null) {
			return toResponse(body);
		}
		// 초 단위로 올림한다. 버리면 안내한 시각에 다시 보내도 아직 막혀 있을 수 있다.
		long seconds = retryAfter.plusNanos(999_999_999).toSeconds();
		return ResponseEntity.status(body.status())
			.contentType(ErrorResponse.MEDIA_TYPE)
			.header(HttpHeaders.RETRY_AFTER, Long.toString(seconds))
			.body(body);
	}

	/**
	 * {@code @Validated} 클래스의 검증 실패. 컨트롤러 파라미터 검증과 달리 AOP로 검증되어 이 예외가 발생하며,
	 * 처리하지 않으면 500이 된다.
	 */
	@ExceptionHandler(ConstraintViolationException.class)
	public ResponseEntity<ErrorResponse> handleConstraintViolation(ConstraintViolationException exception,
			HttpServletRequest request) {
		List<FieldErrorDetail> details = exception.getConstraintViolations()
			.stream()
			.map(violation -> new FieldErrorDetail(lastNodeName(violation), violation.getMessage()))
			.toList();
		return toResponse(ErrorResponse.validationFailed(details, RequestIds.current(request)));
	}

	/**
	 * 저장소(DB, Valkey) 연결 실패와 응답 시간 초과. SQL 오류나 스크립트 오류처럼 다시 시도해도 실패할 오류는 여기에
	 * 해당하지 않아 500으로 남는다.
	 *
	 * <ul>
	 *   <li>Lettuce는 연결 거부를 {@code RedisConnectionFailureException}(이 예외의 하위 타입)으로, 명령 시간 초과를
	 *       {@link QueryTimeoutException}으로 바꿔 던진다.</li>
	 *   <li>DB는 트랜잭션을 시작할 때 연결을 얻으므로, DB가 꺼져 있으면 {@link CannotCreateTransactionException}이 난다.
	 *       이 예외는 {@code DataAccessException}이 아니어서 따로 잡는다.</li>
	 * </ul>
	 */
	@ExceptionHandler({ DataAccessResourceFailureException.class, QueryTimeoutException.class,
			CannotCreateTransactionException.class })
	public ResponseEntity<ErrorResponse> handleStoreUnavailable(Exception exception, HttpServletRequest request) {
		log.error("Data store unavailable", exception);
		return toResponse(ErrorResponse.of(CommonErrorCode.UPSTREAM_UNAVAILABLE, RequestIds.current(request)));
	}

	@ExceptionHandler(Exception.class)
	public ResponseEntity<ErrorResponse> handleUnexpectedException(Exception exception, HttpServletRequest request) {
		log.error("Unhandled exception", exception);
		return toResponse(ErrorResponse.of(CommonErrorCode.INTERNAL_ERROR, RequestIds.current(request)));
	}

	/** {@code @Valid @RequestBody} 검증 실패. */
	@Override
	protected @Nullable ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException exception,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		List<FieldErrorDetail> details = new ArrayList<>();
		exception.getBindingResult()
			.getFieldErrors()
			.forEach(error -> details.add(new FieldErrorDetail(error.getField(), error.getDefaultMessage())));
		// 클래스 수준 제약(객체 전체 검증)이 실패하면 특정 필드가 없으므로 field는 null이다.
		exception.getBindingResult()
			.getGlobalErrors()
			.forEach(error -> details.add(new FieldErrorDetail(null, error.getDefaultMessage())));
		return handleExceptionInternal(exception, ErrorResponse.validationFailed(details, requestId(request)), headers,
				CommonErrorCode.VALIDATION_FAILED.status(), request);
	}

	/** 컨트롤러 파라미터 검증 실패({@code @RequestParam @Min(1) int page} 등). */
	@Override
	protected @Nullable ResponseEntity<Object> handleHandlerMethodValidationException(
			HandlerMethodValidationException exception, HttpHeaders headers, HttpStatusCode status,
			WebRequest request) {
		List<FieldErrorDetail> details = new ArrayList<>();
		exception.getParameterValidationResults().forEach(result -> {
			String parameterName = result.getMethodParameter().getParameterName();
			for (MessageSourceResolvable error : result.getResolvableErrors()) {
				// 객체 파라미터면 객체 안의 필드 이름, 단순 값이면 파라미터 이름을 쓴다.
				String field = error instanceof FieldError fieldError ? fieldError.getField() : parameterName;
				details.add(new FieldErrorDetail(field, error.getDefaultMessage()));
			}
		});
		return handleExceptionInternal(exception, ErrorResponse.validationFailed(details, requestId(request)), headers,
				CommonErrorCode.VALIDATION_FAILED.status(), request);
	}

	/**
	 * 모든 표준 예외 처리가 마지막에 거치는 메서드. 이미 만든 {@link ErrorResponse}(검증 실패)는 그대로 쓰고,
	 * 그 밖에는 상태에 맞는 공통 오류 응답으로 본문을 바꾼다.
	 */
	@Override
	protected @Nullable ResponseEntity<Object> handleExceptionInternal(Exception exception, @Nullable Object body,
			HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
		// 응답 전송이 이미 시작됐으면 본문을 쓸 수 없다. (부모 클래스와 같은 동작)
		HttpServletResponse servletResponse = request instanceof ServletWebRequest servletWebRequest
				? servletWebRequest.getResponse()
				: null;
		if (servletResponse != null && servletResponse.isCommitted()) {
			log.warn("Response already committed. Ignoring: {}", exception.toString());
			return null;
		}
		if (statusCode.is5xxServerError()) {
			log.error("Request failed with {}", statusCode.value(), exception);
		}
		ErrorResponse errorBody = body instanceof ErrorResponse errorResponse ? errorResponse
				: frameworkError(statusCode, requestId(request));

		HttpHeaders responseHeaders = new HttpHeaders();
		responseHeaders.putAll(headers);
		responseHeaders.setContentType(ErrorResponse.MEDIA_TYPE);
		return new ResponseEntity<>(errorBody, responseHeaders, errorBody.status());
	}

	/** Spring MVC의 400은 모두 입력 형식 오류(잘못된 JSON, 필수 파라미터 누락, 타입 불일치)이므로 명세의 422로 바꾼다. */
	private static ErrorResponse frameworkError(HttpStatusCode statusCode, String requestId) {
		if (statusCode.value() == HttpStatus.BAD_REQUEST.value()) {
			return ErrorResponse.of(CommonErrorCode.VALIDATION_FAILED, requestId);
		}
		return ErrorResponse.fromStatus(statusCode, requestId);
	}

	private static ResponseEntity<ErrorResponse> toResponse(ErrorResponse body) {
		return ResponseEntity.status(body.status()).contentType(ErrorResponse.MEDIA_TYPE).body(body);
	}

	private static String requestId(WebRequest request) {
		return RequestIds.current(
				request instanceof ServletWebRequest servletWebRequest ? servletWebRequest.getRequest() : null);
	}

	/** 위반 경로({@code create.request.name})에서 앞쪽의 메서드·파라미터 이름을 빼고 필드 이름만 꺼낸다. */
	private static @Nullable String lastNodeName(ConstraintViolation<?> violation) {
		String name = null;
		for (Path.Node node : violation.getPropertyPath()) {
			name = node.getName();
		}
		return name;
	}

}
