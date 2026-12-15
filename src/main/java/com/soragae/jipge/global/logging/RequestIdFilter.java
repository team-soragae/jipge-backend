package com.soragae.jipge.global.logging;

import java.io.IOException;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 모든 요청에 추적 ID를 부여하고(MDC·요청 속성·응답 헤더), 처리 결과를 한 줄의 로그로 남긴다.
 *
 * <ul>
 *   <li>Spring Security(-100)보다 먼저 실행해야 인증 실패(401/403) 응답과 로그에도 요청 ID가 남는다.</li>
 *   <li>쿼리 문자열에는 개인정보가 섞일 수 있어 로그에 경로만 남긴다.</li>
 *   <li>MDC는 현재 스레드에만 유효하므로, 비동기 처리(SSE 등)에서는 MDC 값을 따로 넘겨야 한다.</li>
 * </ul>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

	private static final Logger log = LoggerFactory.getLogger(RequestIdFilter.class);

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
			throws ServletException, IOException {
		String requestId = resolveRequestId(request.getHeader(RequestIds.HEADER));
		MDC.put(RequestIds.MDC_KEY, requestId);
		request.setAttribute(RequestIds.ATTRIBUTE, requestId);
		// 응답이 전송되기 시작하면 헤더를 추가할 수 없으므로 다음 필터 실행 전에 넣는다.
		response.setHeader(RequestIds.HEADER, requestId);

		long startNanos = System.nanoTime();
		// 예외가 여기까지 전파되면 response.getStatus()는 아직 200이므로 500을 직접 기록한다.
		boolean failed = true;
		try {
			filterChain.doFilter(request, response);
			failed = false;
		} finally {
			int status = failed ? HttpServletResponse.SC_INTERNAL_SERVER_ERROR : response.getStatus();
			double elapsedMillis = (System.nanoTime() - startNanos) / 1_000_000.0;
			log.info("\"{} {}\" {} {}ms", request.getMethod(), request.getRequestURI(), status,
					String.format("%.1f", elapsedMillis));
			// 컨테이너가 스레드를 재사용하므로 지우지 않으면 다음 요청 로그에 이전 ID가 섞인다.
			MDC.remove(RequestIds.MDC_KEY);
		}
	}

	/**
	 * 헤더 값이 허용 형식이면 이어받고, 아니면 새 ID(하이픈 없는 UUID, jipge-ai와 같은 모양)를 만든다.
	 * 잘못된 값을 거부하지 않고 대체하는 이유는 추적 ID 때문에 정상 요청이 실패하면 안 되기 때문이다.
	 */
	static String resolveRequestId(String candidate) {
		if (candidate != null && RequestIds.ALLOWED_PATTERN.matcher(candidate).matches()) {
			return candidate;
		}
		return UUID.randomUUID().toString().replace("-", "");
	}

}
