package com.soragae.jipge.global.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.soragae.jipge.global.config.SecurityConfig;
import com.soragae.jipge.global.logging.RequestIds;
import com.soragae.jipge.global.response.ErrorResponse;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

/**
 * {@link GlobalExceptionHandler}가 예외 종류별로 올바른 상태와 공통 오류 응답을 만드는지 검증한다.
 * 테스트 전용 컨트롤러가 던진 예외가 실제 흐름(필터 → 컨트롤러 → 예외 처리기)을 거친 응답을 확인한다. (DB 불필요)
 */
@WebMvcTest(GlobalExceptionHandlerTest.TestController.class)
@Import({ SecurityConfig.class, GlobalExceptionHandlerTest.TestController.class })
@ExtendWith(OutputCaptureExtension.class)
class GlobalExceptionHandlerTest {

	private static final String BASE = "/test/errors";

	/** 응답 본문의 requestId와 비교하기 위해 모든 요청에 같은 요청 ID를 넣는다. */
	private static final String REQUEST_ID = "trace-error";

	/** 응답과 로그에 노출되면 안 되는 내부 정보를 흉내 낸 값. */
	private static final String SECRET = "db-password-1234";

	@Autowired
	private MockMvc mockMvc;

	// ----- BusinessException -----

	@Test
	void BusinessException은_오류_코드의_상태와_기본_문구로_응답한다() throws Exception {
		// when
		ResultActions result = mockMvc.perform(get(BASE + "/not-found").header(RequestIds.HEADER, REQUEST_ID));

		// then: 검증 실패가 아니면 errors 필드는 생략된다
		assertErrorResponse(result, HttpStatus.NOT_FOUND, "NOT_FOUND")
			.andExpect(jsonPath("$.title").value("Not Found"))
			.andExpect(jsonPath("$.detail").value("요청한 정보를 찾을 수 없습니다."))
			.andExpect(jsonPath("$.retryable").value(false))
			.andExpect(jsonPath("$.errors").doesNotExist());
	}

	@Test
	void 도메인_오류_코드와_지정한_문구로_응답한다(CapturedOutput output) throws Exception {
		// when: 도메인 패키지에 정의된 오류 코드를 흉내 낸 TestErrorCode로 예외를 던진다
		ResultActions result = mockMvc.perform(get(BASE + "/domain").header(RequestIds.HEADER, REQUEST_ID));

		// then: global을 수정하지 않고 추가한 오류 코드도 같은 형식으로 응답된다
		assertErrorResponse(result, HttpStatus.CONFLICT, "DUPLICATE_MEMBER")
			.andExpect(jsonPath("$.detail").value("이미 같은 계정으로 가입했어요."));

		// then: 4xx는 WARN 레벨로 코드와 메시지만 남긴다
		assertThat(output.getOut()).contains("WARN").contains("DUPLICATE_MEMBER: 이미 같은 계정으로 가입했어요.");
	}

	@Test
	void 원인_예외를_감싼_5xx_BusinessException은_원인을_응답에_노출하지_않고_로그에만_남긴다(CapturedOutput output)
			throws Exception {
		// when
		ResultActions result = mockMvc.perform(get(BASE + "/external").header(RequestIds.HEADER, REQUEST_ID));

		// then
		assertErrorResponse(result, HttpStatus.SERVICE_UNAVAILABLE, "UPSTREAM_UNAVAILABLE")
			.andExpect(jsonPath("$.detail").value("지금은 이 정보를 가져올 수 없어요. 잠시 후 다시 시도해주세요."))
			.andExpect(jsonPath("$.retryable").value(true));
		assertThat(result.andReturn().getResponse().getContentAsString()).doesNotContain(SECRET);
		assertThat(output.getOut()).contains("ERROR").contains("[rid=" + REQUEST_ID + "]").contains(SECRET);
	}

	// ----- 검증 실패 (422) -----

	@Test
	void 요청_본문_검증에_실패하면_422와_실패한_필드_목록으로_응답한다() throws Exception {
		// given: name은 공백, age는 최솟값(1) 미만
		String body = """
				{ "name": " ", "age": 0 }
				""";

		// when
		ResultActions result = mockMvc.perform(post(BASE + "/body").header(RequestIds.HEADER, REQUEST_ID)
			.contentType(MediaType.APPLICATION_JSON)
			.content(body));

		// then: 두 필드가 모두 담기고, 사용자가 보낸 값(rejected value)은 담기지 않는다
		assertErrorResponse(result, HttpStatus.UNPROCESSABLE_CONTENT, "VALIDATION_FAILED")
			.andExpect(jsonPath("$.detail").value("입력 값을 확인해주세요."))
			.andExpect(jsonPath("$.errors.length()").value(2))
			.andExpect(jsonPath("$.errors[?(@.field == 'name')].message").isNotEmpty())
			.andExpect(jsonPath("$.errors[?(@.field == 'age')].message").isNotEmpty())
			.andExpect(jsonPath("$.errors[0].rejectedValue").doesNotExist());
	}

	@Test
	void 파라미터_검증에_실패하면_422와_파라미터_이름으로_응답한다() throws Exception {
		// when: page는 1 이상이어야 한다
		ResultActions result = mockMvc.perform(get(BASE + "/param").queryParam("page", "0")
			.header(RequestIds.HEADER, REQUEST_ID));

		// then
		assertErrorResponse(result, HttpStatus.UNPROCESSABLE_CONTENT, "VALIDATION_FAILED")
			.andExpect(jsonPath("$.errors[0].field").value("page"))
			.andExpect(jsonPath("$.errors[0].message").isNotEmpty());
	}

	@Test
	void ConstraintViolationException은_422와_마지막_경로_이름으로_응답한다() throws Exception {
		// when: @Validated 클래스에서 발생하는 예외를 컨트롤러가 직접 던진다
		ResultActions result = mockMvc.perform(get(BASE + "/constraint").header(RequestIds.HEADER, REQUEST_ID));

		// then: "name"처럼 필드 이름만 담기고, 앞쪽 경로(메서드·파라미터 이름)는 담기지 않는다
		assertErrorResponse(result, HttpStatus.UNPROCESSABLE_CONTENT, "VALIDATION_FAILED")
			.andExpect(jsonPath("$.errors[0].field").value("name"));
	}

	// ----- Spring MVC 표준 예외 -----

	@Test
	void 잘못된_JSON은_입력_형식_오류로_422_VALIDATION_FAILED로_응답한다() throws Exception {
		// when
		ResultActions result = mockMvc.perform(post(BASE + "/body").header(RequestIds.HEADER, REQUEST_ID)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{ \"name\": "));

		// then: 파싱 오류 메시지(내부 구현 정보)는 응답에 담기지 않는다
		assertErrorResponse(result, HttpStatus.UNPROCESSABLE_CONTENT, "VALIDATION_FAILED")
			.andExpect(jsonPath("$.detail").value("입력 값을 확인해주세요."));
	}

	@Test
	void 필수_파라미터가_없으면_422_VALIDATION_FAILED로_응답한다() throws Exception {
		// when: page 파라미터 없이 요청
		ResultActions result = mockMvc.perform(get(BASE + "/param").header(RequestIds.HEADER, REQUEST_ID));

		// then
		assertErrorResponse(result, HttpStatus.UNPROCESSABLE_CONTENT, "VALIDATION_FAILED");
	}

	@Test
	void 없는_경로는_404_NOT_FOUND로_응답한다() throws Exception {
		// when
		ResultActions result = mockMvc.perform(get(BASE + "/no-such-path").header(RequestIds.HEADER, REQUEST_ID));

		// then
		assertErrorResponse(result, HttpStatus.NOT_FOUND, "NOT_FOUND");
	}

	@Test
	void 지원하지_않는_메서드는_405와_Allow_헤더로_응답한다() throws Exception {
		// when: GET만 지원하는 경로에 DELETE 요청
		ResultActions result = mockMvc.perform(delete(BASE + "/not-found").header(RequestIds.HEADER, REQUEST_ID));

		// then: Spring이 정한 Allow 헤더가 그대로 유지된다
		assertErrorResponse(result, HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED")
			.andExpect(header().string("Allow", "GET"));
	}

	@Test
	void 공통_오류_코드가_없는_상태는_HTTP_ERROR로_응답한다() throws Exception {
		// when: JSON만 받는 경로에 text/plain 요청 (415)
		ResultActions result = mockMvc.perform(post(BASE + "/body").header(RequestIds.HEADER, REQUEST_ID)
			.contentType(MediaType.TEXT_PLAIN)
			.content("hello"));

		// then
		assertErrorResponse(result, HttpStatus.UNSUPPORTED_MEDIA_TYPE, CommonErrorCode.HTTP_ERROR_CODE)
			.andExpect(jsonPath("$.detail").value(CommonErrorCode.HTTP_ERROR_MESSAGE));
	}

	// ----- 예상하지 못한 예외 -----

	@Test
	void 예상하지_못한_예외는_500으로_응답하고_내부_정보를_노출하지_않는다(CapturedOutput output) throws Exception {
		// when
		ResultActions result = mockMvc.perform(get(BASE + "/unexpected").header(RequestIds.HEADER, REQUEST_ID));

		// then: 응답에는 정해 둔 메시지만 담긴다
		assertErrorResponse(result, HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR")
			.andExpect(jsonPath("$.detail").value("일시적인 오류가 발생했습니다. 잠시 후 다시 시도해주세요."))
			.andExpect(jsonPath("$.retryable").value(true));
		assertThat(result.andReturn().getResponse().getContentAsString())
			.doesNotContain(SECRET)
			.doesNotContain("IllegalStateException");

		// then: 원인은 요청 ID와 함께 ERROR 로그로 남는다
		assertThat(output.getOut()).contains("[rid=" + REQUEST_ID + "]").contains("Unhandled exception").contains(SECRET);
	}

	// ----- Accept 헤더 -----

	@Test
	void Accept가_JSON이_아니어도_원래_상태와_오류_본문으로_응답한다() throws Exception {
		// when: 이미지 태그처럼 JSON을 받겠다고 하지 않는 요청
		ResultActions result = mockMvc.perform(get(BASE + "/not-found").header(RequestIds.HEADER, REQUEST_ID)
			.accept(MediaType.TEXT_HTML));

		// then: 본문 없는 406으로 바뀌지 않는다
		assertErrorResponse(result, HttpStatus.NOT_FOUND, "NOT_FOUND");
	}

	@Test
	void Accept가_JSON이_아닌_요청의_405도_Allow_헤더를_한_번만_유지한다() throws Exception {
		// when
		ResultActions result = mockMvc.perform(delete(BASE + "/not-found").header(RequestIds.HEADER, REQUEST_ID)
			.accept(MediaType.IMAGE_PNG));

		// then
		assertErrorResponse(result, HttpStatus.METHOD_NOT_ALLOWED, "METHOD_NOT_ALLOWED");
		assertThat(result.andReturn().getResponse().getHeaders("Allow")).containsExactly("GET");
	}

	/** 공통 형식 검증: Problem Details Content-Type, 상태·코드, 필수 필드, camelCase {@code requestId} 일치. */
	private ResultActions assertErrorResponse(ResultActions result, HttpStatus expectedStatus, String expectedCode)
			throws Exception {
		return result.andExpect(status().is(expectedStatus.value()))
			.andExpect(header().string("Content-Type", ErrorResponse.MEDIA_TYPE.toString()))
			.andExpect(header().string(RequestIds.HEADER, REQUEST_ID))
			.andExpect(jsonPath("$.type").value("about:blank"))
			.andExpect(jsonPath("$.title").isNotEmpty())
			.andExpect(jsonPath("$.status").value(expectedStatus.value()))
			.andExpect(jsonPath("$.code").value(expectedCode))
			.andExpect(jsonPath("$.detail").isNotEmpty())
			.andExpect(jsonPath("$.retryable").isBoolean())
			.andExpect(jsonPath("$.requestId").value(REQUEST_ID))
			.andExpect(jsonPath("$.request_id").doesNotExist());
	}

	/** 도메인 패키지에서 {@link ErrorCode}를 구현하는 방식을 흉내 낸 테스트용 오류 코드. */
	enum TestErrorCode implements ErrorCode {

		DUPLICATE_MEMBER(HttpStatus.CONFLICT, "이미 가입한 회원이에요.");

		private final HttpStatus status;

		private final String message;

		TestErrorCode(HttpStatus status, String message) {
			this.status = status;
			this.message = message;
		}

		@Override
		public HttpStatus status() {
			return status;
		}

		@Override
		public String code() {
			return name();
		}

		@Override
		public String message() {
			return message;
		}

	}

	@Test
	void 저장소에_연결할_수_없거나_시간이_초과되면_재시도할_수_있는_503으로_응답한다() throws Exception {
		// when
		ResultActions refused = mockMvc.perform(get(BASE + "/store-down").header(RequestIds.HEADER, REQUEST_ID));
		ResultActions timeout = mockMvc.perform(get(BASE + "/store-timeout").header(RequestIds.HEADER, REQUEST_ID));
		ResultActions dbDown = mockMvc.perform(get(BASE + "/db-down").header(RequestIds.HEADER, REQUEST_ID));

		// then
		assertErrorResponse(refused, HttpStatus.SERVICE_UNAVAILABLE, "UPSTREAM_UNAVAILABLE")
			.andExpect(jsonPath("$.retryable").value(true));
		assertErrorResponse(timeout, HttpStatus.SERVICE_UNAVAILABLE, "UPSTREAM_UNAVAILABLE");
		assertErrorResponse(dbDown, HttpStatus.SERVICE_UNAVAILABLE, "UPSTREAM_UNAVAILABLE");
		assertThat(refused.andReturn().getResponse().getContentAsString()).doesNotContain(SECRET);
	}

	record TestRequest(@NotBlank String name, @Min(1) int age) {
	}

	/** 상황별 예외를 던지는 테스트 전용 컨트롤러. */
	@RestController
	static class TestController {

		private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

		@GetMapping(BASE + "/not-found")
		String notFound() {
			throw new BusinessException(CommonErrorCode.NOT_FOUND);
		}

		@GetMapping(BASE + "/domain")
		String domain() {
			throw new BusinessException(TestErrorCode.DUPLICATE_MEMBER, "이미 같은 계정으로 가입했어요.");
		}

		@GetMapping(BASE + "/external")
		String external() {
			throw new BusinessException(CommonErrorCode.UPSTREAM_UNAVAILABLE, new IllegalStateException(SECRET));
		}

		@GetMapping(BASE + "/store-down")
		String storeDown() {
			throw new RedisConnectionFailureException(SECRET);
		}

		@GetMapping(BASE + "/store-timeout")
		String storeTimeout() {
			throw new QueryTimeoutException(SECRET);
		}

		/** DB가 꺼져 트랜잭션을 시작할 때 연결을 얻지 못한 경우. */
		@GetMapping(BASE + "/db-down")
		String dbDown() {
			throw new CannotCreateTransactionException(SECRET);
		}

		@PostMapping(BASE + "/body")
		String body(@Valid @RequestBody TestRequest request) {
			return "ok";
		}

		@GetMapping(BASE + "/param")
		String param(@RequestParam @Min(1) int page) {
			return "ok";
		}

		@GetMapping(BASE + "/constraint")
		String constraint() {
			Set<ConstraintViolation<TestRequest>> violations = validator.validate(new TestRequest("", 1));
			throw new ConstraintViolationException(violations);
		}

		@GetMapping(BASE + "/unexpected")
		String unexpected() {
			throw new IllegalStateException(SECRET);
		}

	}

}
