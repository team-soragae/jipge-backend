package com.soragae.jipge.domain.auth.history;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

import com.soragae.jipge.domain.member.entity.AuthProvider;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 로그인 기록({@code login_histories}). 보안 감사용이며 만든 뒤에는 바꾸지 않는다(NFR-002).
 *
 * <p>회원이 탈퇴하면 DB가 {@code member_id}를 비우고 기록은 남긴다(ON DELETE SET NULL).
 */
@Entity
@Table(name = "login_histories")
public class LoginHistory {

	/** {@code user_agent} 컬럼 길이. */
	static final int USER_AGENT_MAX_LENGTH = 200;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private @Nullable Long id;

	/** 회원을 알아내지 못한 실패·취소는 {@code null}이다. */
	@Column(name = "member_id", updatable = false)
	private @Nullable Long memberId;

	@Enumerated(EnumType.STRING)
	@Column(name = "provider", nullable = false, updatable = false, length = 20)
	private AuthProvider provider;

	@Enumerated(EnumType.STRING)
	@Column(name = "result", nullable = false, updatable = false, length = 10)
	private LoginResult result;

	@Column(name = "ip_hash", nullable = false, updatable = false, length = 64)
	private String ipHash;

	@Column(name = "user_agent", updatable = false, length = USER_AGENT_MAX_LENGTH)
	private @Nullable String userAgent;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	/** JPA가 객체를 만들 때 사용하는 기본 생성자. */
	protected LoginHistory() {
	}

	/** @param userAgent 길면 앞 {@value #USER_AGENT_MAX_LENGTH}자만 저장하고, 비어 있으면 {@code null}로 저장한다. */
	public LoginHistory(@Nullable Long memberId, AuthProvider provider, LoginResult result, String ipHash,
			@Nullable String userAgent, Instant createdAt) {
		this.memberId = memberId;
		this.provider = provider;
		this.result = result;
		this.ipHash = ipHash;
		this.userAgent = shorten(userAgent);
		this.createdAt = createdAt;
	}

	private static @Nullable String shorten(@Nullable String userAgent) {
		if (userAgent == null || userAgent.isBlank()) {
			return null;
		}
		return (userAgent.codePointCount(0, userAgent.length()) <= USER_AGENT_MAX_LENGTH) ? userAgent
				: userAgent.substring(0, userAgent.offsetByCodePoints(0, USER_AGENT_MAX_LENGTH));
	}

	public @Nullable Long getId() {
		return id;
	}

	public @Nullable Long getMemberId() {
		return memberId;
	}

	public AuthProvider getProvider() {
		return provider;
	}

	public LoginResult getResult() {
		return result;
	}

	public String getIpHash() {
		return ipHash;
	}

	public @Nullable String getUserAgent() {
		return userAgent;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

}
