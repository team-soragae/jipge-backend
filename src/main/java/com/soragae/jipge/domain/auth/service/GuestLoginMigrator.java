package com.soragae.jipge.domain.auth.service;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.soragae.jipge.domain.auth.web.AuthCookies;
import com.soragae.jipge.domain.conversation.service.GuestMigrationService;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 로그인한 브라우저에 비회원 쿠키가 있으면 비회원 대화를 회원 계정으로 옮긴다(D-16). 약관 동의 전 회원도 옮긴다.
 *
 * <p>이때는 로그인이 이미 끝난 상태이므로 옮기지 못해도 로그인은 그대로 진행하고 오류 로그만 남긴다. 비회원 데이터는 만료될
 * 때까지 남는다.
 *
 * <p>비회원 쿠키는 지우지 않는다. 지우면 로그인과 로그아웃을 반복해 세션의 질문 수를 되돌릴 수 있다.
 */
@Component
public class GuestLoginMigrator {

	private static final Pattern CHAT_PATH = Pattern.compile("/chat/(c_[0-9A-Za-z]+)/?(?:[?#].*)?");

	private static final Logger log = LoggerFactory.getLogger(GuestLoginMigrator.class);

	private final AuthCookies authCookies;

	private final GuestMigrationService guestMigrationService;

	public GuestLoginMigrator(AuthCookies authCookies, GuestMigrationService guestMigrationService) {
		this.authCookies = authCookies;
		this.guestMigrationService = guestMigrationService;
	}

	/**
	 * 세션을 만든 뒤에 부른다. 예외를 던지지 않는다.
	 *
	 * @param returnTo 로그인 후 돌아갈 화면 경로. 대화 화면이면 그 대화를 옮긴다.
	 */
	public void moveConversation(HttpServletRequest request, long memberId, String returnTo) {
		try {
			this.authCookies.readGuest(request)
				.ifPresent((guestId) -> this.guestMigrationService.move(guestId, memberId,
						viewedConversationId(returnTo)));
		}
		catch (RuntimeException ex) {
			log.error("Guest conversation could not be moved: memberId={}", memberId, ex);
		}
	}

	/** 대화 화면(S03) 경로 {@code /chat/{대화 ID}}에서 대화 ID를 꺼낸다. 다른 화면이면 {@code null}이다. */
	static @Nullable String viewedConversationId(String returnTo) {
		Matcher matcher = CHAT_PATH.matcher(returnTo);
		return matcher.matches() ? matcher.group(1) : null;
	}

}
