package com.soragae.jipge.domain.auth.history;

import java.time.Clock;
import java.time.Instant;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.soragae.jipge.domain.member.entity.AuthProvider;
import com.soragae.jipge.global.crypto.IpHasher;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 로그인 결과를 기록하고, 보관 기간이 지난 기록을 지운다(테이블 정의서 3절, NFR-002).
 *
 * <p>소셜 로그인 콜백의 결과만 기록한다. 토큰 재발급과 로그아웃은 로그인이 아니므로 기록하지 않는다.
 */
@Service
public class LoginHistoryService {

	private static final Logger log = LoggerFactory.getLogger(LoginHistoryService.class);

	private final LoginHistoryRepository loginHistoryRepository;

	private final IpHasher ipHasher;

	private final LoginHistoryProperties properties;

	private final Clock clock;

	public LoginHistoryService(LoginHistoryRepository loginHistoryRepository, IpHasher ipHasher,
			LoginHistoryProperties properties, Clock clock) {
		this.loginHistoryRepository = loginHistoryRepository;
		this.ipHasher = ipHasher;
		this.properties = properties;
		this.clock = clock;
	}

	/**
	 * 로그인 결과를 저장한다. 저장하지 못해도 로그인 결과는 바뀌지 않도록 예외를 던지지 않고 오류 로그만 남긴다.
	 *
	 * <p>IP는 {@code getRemoteAddr()}로 읽는다. 운영에서는 Tomcat이 내부망 프록시(Nginx)가 붙인 주소만 골라 넣으므로
	 * 사용자가 {@code X-Forwarded-For}를 꾸며도 바뀌지 않는다({@code server.forward-headers-strategy: native}).
	 *
	 * @param registrationId 콜백 주소의 제공자 이름({@code google}). 지원하지 않는 이름이면 기록하지 않는다.
	 * @param memberId 로그인하려던 회원. 알아내지 못했으면 {@code null}
	 */
	public void record(HttpServletRequest request, String registrationId, @Nullable Long memberId,
			LoginResult result) {
		AuthProvider provider = AuthProvider.fromRegistrationId(registrationId).orElse(null);
		if (provider == null) {
			return;
		}
		try {
			this.loginHistoryRepository.save(new LoginHistory(memberId, provider, result,
					this.ipHasher.hash(request.getRemoteAddr()), request.getHeader(HttpHeaders.USER_AGENT),
					Instant.now(this.clock)));
		}
		catch (RuntimeException ex) {
			log.error("Login history could not be saved: memberId={}, result={}", memberId, result, ex);
		}
	}

	/**
	 * 보관 기간이 지난 기록을 지운다. 서버가 켜지고 한 주기가 지난 뒤부터 주기마다 실행한다.
	 *
	 * @return 지운 기록 수
	 */
	@Scheduled(initialDelayString = "${jipge.login-history.purge-interval}",
			fixedDelayString = "${jipge.login-history.purge-interval}")
	public int purgeExpired() {
		int purged = this.loginHistoryRepository
			.deleteCreatedUntil(Instant.now(this.clock).minus(this.properties.retention()));
		if (purged > 0) {
			log.info("Login histories purged: purged={}", purged);
		}
		return purged;
	}

}
