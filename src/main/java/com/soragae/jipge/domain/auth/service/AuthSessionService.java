package com.soragae.jipge.domain.auth.service;

import java.time.Duration;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import com.soragae.jipge.domain.auth.token.AuthProperties;
import com.soragae.jipge.domain.auth.token.DeviceSessionService;
import com.soragae.jipge.domain.auth.token.DeviceSessionService.RefreshToken;
import com.soragae.jipge.domain.auth.token.DeviceSessionService.SessionOwner;
import com.soragae.jipge.domain.auth.token.SessionToken;
import com.soragae.jipge.domain.auth.token.SessionTokenService;
import com.soragae.jipge.domain.auth.web.AuthCookies;
import com.soragae.jipge.domain.member.entity.Member;
import com.soragae.jipge.domain.member.entity.MemberRole;
import com.soragae.jipge.domain.member.entity.MemberStatus;
import com.soragae.jipge.domain.member.repository.MemberRepository;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 로그인 상태(기기 세션, 세션 JWT, 리프레시 토큰)를 시작·연장·종료한다(API 명세 "인증·회원", REQ-004, D-08).
 *
 * <pre>
 * 로그인 콜백  → 같은 브라우저의 이전 세션 종료, 새 기기 세션 + 세션 JWT(30분) + 리프레시(14일) 쿠키 발급
 * 재발급       → 리프레시 회전 + 새 세션 JWT. 리프레시가 없거나 무효면 401 SESSION_EXPIRED와 쿠키 삭제
 * 로그아웃     → 쿠키 삭제 후 기기 세션 삭제(그 세션의 JWT·리프레시가 즉시 무효)
 * </pre>
 *
 * <p>두 쿠키의 유효 기간은 모두 기기 세션과 같은 14일이다. 세션 JWT가 30분 뒤 만료되어도 쿠키는 남아 요청에 실리므로,
 * 서버는 "쿠키 없는 비회원"이 아니라 "만료된 회원"으로 판단해 401로 응답하고, 프론트엔드는 재발급을 시도할 수 있다.
 */
@Service
public class AuthSessionService {

	private static final Logger log = LoggerFactory.getLogger(AuthSessionService.class);

	private final SessionTokenService sessionTokenService;

	private final DeviceSessionService deviceSessionService;

	private final MemberRepository memberRepository;

	private final AuthCookies authCookies;

	/** 기기 세션의 유효 기간. 세션 JWT만 다시 발급할 때 쿠키 유효 기간으로 쓴다. */
	private final Duration refreshTtl;

	public AuthSessionService(SessionTokenService sessionTokenService, DeviceSessionService deviceSessionService,
			MemberRepository memberRepository, AuthCookies authCookies, AuthProperties properties) {
		this.refreshTtl = properties.refresh().ttl();
		this.sessionTokenService = sessionTokenService;
		this.deviceSessionService = deviceSessionService;
		this.memberRepository = memberRepository;
		this.authCookies = authCookies;
	}

	/**
	 * 로그인한 회원의 기기 세션을 만들고 세션 JWT와 리프레시 토큰을 쿠키로 발급한다.
	 *
	 * <p>같은 브라우저에 이전 로그인의 쿠키가 있으면 그 세션을 먼저 지운다. 다시 로그인할 때마다 세션이 쌓이거나, 다른
	 * 계정으로 바꿔 로그인했을 때 이전 계정의 세션이 14일 동안 남는 것을 막는다.
	 */
	public void start(HttpServletRequest request, HttpServletResponse response, long memberId, MemberRole role,
			MemberStatus status) {
		endPreviousSession(request);
		writeCookies(response, memberId, role, status, this.deviceSessionService.start(memberId));
	}

	/**
	 * 리프레시 토큰으로 세션 JWT를 다시 발급하고 리프레시 토큰을 회전한다. 새 세션 JWT에는 회원의 현재 권한과 가입
	 * 단계를 담는다(예: 약관 동의 후 ACTIVE).
	 *
	 * <p>회원 확인(DB)은 회전보다 먼저 한다. 회전한 뒤에 실패하면 클라이언트는 이미 회전된 토큰을 들고 남기 때문이다.
	 *
	 * @throws BusinessException {@link CommonErrorCode#SESSION_EXPIRED}: 리프레시 쿠키가 없거나, 만료·폐기된 세션이거나,
	 *         재사용이 감지되었거나, 탈퇴한 회원. 이때 인증 쿠키를 모두 지운다.
	 */
	public void refresh(HttpServletRequest request, HttpServletResponse response) {
		Optional<String> refreshToken = this.authCookies.readRefresh(request);
		Optional<SessionOwner> owner = refreshToken.flatMap(this.deviceSessionService::findOwner);
		if (owner.isEmpty()) {
			throw sessionExpired(response);
		}
		Optional<Member> member = this.memberRepository.findById(owner.get().memberId());
		if (member.isEmpty()) {
			log.info("Session refresh rejected: member not found, memberId={}", owner.get().memberId());
			this.deviceSessionService.revokeSession(owner.get().sessionId());
			throw sessionExpired(response);
		}
		Optional<RefreshToken> next = this.deviceSessionService.rotate(refreshToken.get());
		if (next.isEmpty()) {
			throw sessionExpired(response);
		}
		writeCookies(response, owner.get().memberId(), member.get().getRole(), member.get().getStatus(), next.get());
	}

	/**
	 * 로그아웃한다. 인증 쿠키를 먼저 지우고, 기기 세션을 지운다.
	 *
	 * <p>쿠키가 없거나 이미 만료되었어도, Valkey 장애로 세션을 지우지 못해도 성공으로 끝낸다. 실패로 응답하면 브라우저에
	 * 쿠키가 남아 로그아웃되지 않고, 여러 번 호출해도 결과가 같아야 하기 때문이다. 지우지 못한 세션은 유효 기간이 지나면
	 * 사라진다.
	 */
	public void logout(HttpServletRequest request, HttpServletResponse response) {
		this.authCookies.clear(response);
		try {
			Optional<String> sessionId = this.authCookies.readSession(request)
				.flatMap(this.sessionTokenService::readSessionId);
			sessionId.ifPresent(this.deviceSessionService::revokeSession);
			Optional<SessionOwner> owner = this.authCookies.readRefresh(request)
				.flatMap(this.deviceSessionService::revoke);
			// 두 쿠키는 보통 같은 세션을 가리킨다. 로그는 한 줄로 남기고, 회원 ID는 리프레시로 지웠을 때만 알 수 있다.
			if (owner.isPresent()) {
				log.info("Logged out: memberId={}, sessionId={}", owner.get().memberId(), owner.get().sessionId());
			}
			else {
				sessionId.ifPresent((id) -> log.info("Logged out: sessionId={}", id));
			}
		}
		catch (DataAccessException ex) {
			log.warn("Logout could not revoke the device session; it will expire by its TTL", ex);
		}
	}

	/**
	 * 같은 기기 세션의 세션 JWT를 회원의 현재 권한과 가입 단계로 다시 발급한다. 약관 동의로 가입을 마친 직후처럼, 세션
	 * JWT에 담긴 값이 방금 옛 값이 되었을 때 쓴다. 리프레시 토큰은 그대로 둔다.
	 *
	 * @param sessionId 요청에서 검증한 기기 세션 ID
	 * @throws BusinessException {@link CommonErrorCode#SESSION_EXPIRED}: 회원이 없을 때(탈퇴). 인증 쿠키를 지운다.
	 */
	public void reissue(HttpServletResponse response, long memberId, String sessionId) {
		Member member = this.memberRepository.findById(memberId).orElseThrow(() -> sessionExpired(response));
		SessionToken session = this.sessionTokenService.issue(memberId, member.getRole(), member.getStatus(),
				sessionId);
		// 쿠키는 기기 세션보다 조금 오래 남을 수 있다. 세션이 끝나면 JWT 검증이 거부하므로 로그인 상태가 늘어나지는 않는다.
		this.authCookies.writeSession(response, session.value(), this.refreshTtl);
	}

	/**
	 * 회원의 로그인 상태를 모든 기기에서 끝낸다. 가입 취소·탈퇴처럼 회원이 삭제된 뒤에 쓴다. 인증 쿠키를 먼저 지우고
	 * 기기 세션을 지운다.
	 *
	 * <p>Valkey 장애로 세션을 지우지 못해도 성공으로 끝낸다. 회원이 이미 없으므로 남은 세션으로는 회원 기능을 쓸 수 없고,
	 * 유효 기간이 지나면 사라진다.
	 */
	public void endAll(HttpServletResponse response, long memberId) {
		this.authCookies.clear(response);
		try {
			int revoked = this.deviceSessionService.revokeAllSessions(memberId);
			log.info("All sessions ended: memberId={}, sessions={}", memberId, revoked);
		}
		catch (DataAccessException ex) {
			log.warn("Could not revoke the device sessions; they will expire by their TTL: memberId={}", memberId, ex);
		}
	}

	/** 같은 브라우저의 이전 로그인 세션을 지운다. 실패해도 새 로그인은 계속한다. */
	private void endPreviousSession(HttpServletRequest request) {
		try {
			this.authCookies.readRefresh(request)
				.flatMap(this.deviceSessionService::revoke)
				.ifPresent((owner) -> log.info("Previous session ended by new login: memberId={}, sessionId={}",
						owner.memberId(), owner.sessionId()));
			this.authCookies.readSession(request)
				.flatMap(this.sessionTokenService::readSessionId)
				.ifPresent(this.deviceSessionService::revokeSession);
		}
		catch (DataAccessException ex) {
			log.warn("Could not end the previous session on login; it will expire by its TTL", ex);
		}
	}

	/** 세션 JWT와 리프레시 토큰을 쿠키로 쓴다. 두 쿠키 모두 기기 세션의 유효 기간만큼 유지한다. */
	private void writeCookies(HttpServletResponse response, long memberId, MemberRole role, MemberStatus status,
			RefreshToken refresh) {
		SessionToken session = this.sessionTokenService.issue(memberId, role, status, refresh.sessionId());
		Duration cookieMaxAge = Duration.between(refresh.issuedAt(), refresh.expiresAt());
		this.authCookies.writeSession(response, session.value(), cookieMaxAge);
		this.authCookies.writeRefresh(response, refresh.value(), cookieMaxAge);
	}

	private BusinessException sessionExpired(HttpServletResponse response) {
		this.authCookies.clear(response);
		return new BusinessException(CommonErrorCode.SESSION_EXPIRED);
	}

}
