package com.soragae.jipge.domain.auth.service;

import java.time.Duration;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.soragae.jipge.domain.auth.token.RefreshTokenService;
import com.soragae.jipge.domain.auth.token.RefreshTokenService.RefreshToken;
import com.soragae.jipge.domain.auth.token.RefreshTokenStore.RefreshTokenUse;
import com.soragae.jipge.domain.auth.token.SessionClaims;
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
 * 로그인 상태(세션 JWT + 리프레시 토큰)를 시작·연장·종료한다(API 명세 "인증·회원", REQ-004, D-08).
 *
 * <pre>
 * 로그인 콜백  → 세션 JWT(30분) + 리프레시(14일) 쿠키 발급
 * 재발급       → 리프레시 회전 + 새 세션 JWT. 리프레시가 없거나 만료되면 401 SESSION_EXPIRED와 쿠키 삭제
 * 로그아웃     → 세션 JWT 차단, 리프레시 폐기, 쿠키 삭제
 * </pre>
 */
@Service
public class AuthSessionService {

	private static final Logger log = LoggerFactory.getLogger(AuthSessionService.class);

	private final SessionTokenService sessionTokenService;

	private final RefreshTokenService refreshTokenService;

	private final MemberRepository memberRepository;

	private final AuthCookies authCookies;

	public AuthSessionService(SessionTokenService sessionTokenService, RefreshTokenService refreshTokenService,
			MemberRepository memberRepository, AuthCookies authCookies) {
		this.sessionTokenService = sessionTokenService;
		this.refreshTokenService = refreshTokenService;
		this.memberRepository = memberRepository;
		this.authCookies = authCookies;
	}

	/** 로그인한 회원에게 세션 JWT와 리프레시 토큰을 쿠키로 발급한다. */
	public void start(HttpServletResponse response, long memberId, MemberRole role, MemberStatus status) {
		writeSession(response, memberId, role, status);
		writeRefresh(response, this.refreshTokenService.issue(memberId));
	}

	/**
	 * 리프레시 토큰으로 세션 JWT를 다시 발급하고 리프레시 토큰을 회전한다. 새 세션 JWT에는 회원의 현재 권한과 가입
	 * 단계를 담는다(예: 약관 동의 후 ACTIVE).
	 *
	 * @throws BusinessException {@link CommonErrorCode#SESSION_EXPIRED}: 리프레시 쿠키가 없거나, 만료·폐기·재사용된
	 *         토큰이거나, 탈퇴한 회원. 이때 인증 쿠키를 모두 지운다.
	 */
	public void refresh(HttpServletRequest request, HttpServletResponse response) {
		Optional<RefreshTokenUse> use = this.authCookies.readRefresh(request)
			.flatMap(this.refreshTokenService::consume);
		if (use.isEmpty()) {
			throw sessionExpired(response);
		}
		long memberId = use.get().memberId();
		Optional<Member> member = this.memberRepository.findById(memberId);
		if (member.isEmpty()) {
			log.info("Session refresh rejected: member not found, memberId={}", memberId);
			throw sessionExpired(response);
		}
		writeSession(response, memberId, member.get().getRole(), member.get().getStatus());
		if (use.get().graceReuse()) {
			// 동시에 들어온 다른 재발급 요청이 새 리프레시 쿠키를 이미 받았다. 여기서 또 발급하면 그 쿠키를 덮어쓰고
			// 주인 없는 토큰이 남으므로 세션 JWT만 발급한다.
			log.info("Session refreshed with recently rotated token: memberId={}", memberId);
			return;
		}
		writeRefresh(response, this.refreshTokenService.issue(memberId));
	}

	/**
	 * 로그아웃한다. 세션 JWT는 만료 전까지 차단 목록에 올리고, 리프레시 토큰은 폐기하고, 인증 쿠키를 지운다.
	 *
	 * <p>쿠키가 없거나 이미 만료되었어도 성공으로 끝낸다. 실패로 응답하면 브라우저에 쿠키가 남을 수 있고, 여러 번
	 * 호출해도 결과가 같아야 하기 때문이다.
	 */
	public void logout(HttpServletRequest request, HttpServletResponse response) {
		Optional<SessionClaims> session = this.authCookies.readSession(request)
			.flatMap(this.sessionTokenService::verify);
		session.ifPresent(this.sessionTokenService::revoke);
		this.authCookies.readRefresh(request).ifPresent(this.refreshTokenService::revoke);
		this.authCookies.clear(response);
		session.ifPresent((claims) -> log.info("Logged out: memberId={}", claims.memberId()));
	}

	private void writeSession(HttpServletResponse response, long memberId, MemberRole role, MemberStatus status) {
		SessionToken session = this.sessionTokenService.issue(memberId, role, status);
		this.authCookies.writeSession(response, session.value(),
				Duration.between(session.issuedAt(), session.expiresAt()));
	}

	private void writeRefresh(HttpServletResponse response, RefreshToken refresh) {
		this.authCookies.writeRefresh(response, refresh.value(),
				Duration.between(refresh.issuedAt(), refresh.expiresAt()));
	}

	private BusinessException sessionExpired(HttpServletResponse response) {
		this.authCookies.clear(response);
		return new BusinessException(CommonErrorCode.SESSION_EXPIRED);
	}

}
