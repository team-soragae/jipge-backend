package com.soragae.jipge.global.logging;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * {@link RequestIds#current}가 정해진 우선순위(요청 속성 → MDC → 하이픈)로 요청 ID를 찾는지 검증한다.
 */
class RequestIdsTest {

	private final MockHttpServletRequest request = new MockHttpServletRequest();

	@AfterEach
	void clearMdc() {
		// 같은 스레드에서 실행되는 다른 테스트에 MDC 값이 남지 않게 한다
		MDC.remove(RequestIds.MDC_KEY);
	}

	@Test
	void 요청_속성과_MDC가_모두_있으면_요청_속성을_사용한다() {
		// given
		request.setAttribute(RequestIds.ATTRIBUTE, "from-attribute");
		MDC.put(RequestIds.MDC_KEY, "from-mdc");

		// when & then
		assertThat(RequestIds.current(request)).isEqualTo("from-attribute");
	}

	@Test
	void 요청_속성이_없으면_MDC를_사용한다() {
		// given
		MDC.put(RequestIds.MDC_KEY, "from-mdc");

		// when & then
		assertThat(RequestIds.current(request)).isEqualTo("from-mdc");
	}

	@Test
	void 요청_객체가_없으면_MDC를_사용한다() {
		// given
		MDC.put(RequestIds.MDC_KEY, "from-mdc");

		// when & then
		assertThat(RequestIds.current(null)).isEqualTo("from-mdc");
	}

	@Test
	void 어디에도_없으면_하이픈을_반환한다() {
		// when & then
		assertThat(RequestIds.current(request)).isEqualTo(RequestIds.UNKNOWN);
	}

}
