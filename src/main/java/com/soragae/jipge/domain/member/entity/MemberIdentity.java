package com.soragae.jipge.domain.member.entity;

import java.time.Instant;

import org.jspecify.annotations.Nullable;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * 회원에 연결된 소셜 로그인 수단({@code member_identities}).
 *
 * <p>로그인 콜백은 {@code (provider, providerUid)}로 이 행을 찾아 회원을 알아내고, 없으면 자동 가입시킨다.
 * 같은 제공자 계정이 두 회원에 연결되지 않도록 DB가 {@code (provider, provider_uid)} 고유 제약으로 막는다.
 *
 * <p>연결 시각({@code linked_at})은 JPA Auditing이 {@link java.time.Clock} 빈 기준으로 채운다. DB에도
 * {@code DEFAULT now()}가 있지만 JPA는 INSERT에 필드 값({@code null})을 그대로 보내므로 기본값이 적용되지 않는다.
 */
@Entity
@Table(name = "member_identities")
@EntityListeners(AuditingEntityListener.class)
public class MemberIdentity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private @Nullable Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "member_id", nullable = false, updatable = false)
	private Member member;

	@Enumerated(EnumType.STRING)
	@Column(name = "provider", nullable = false, updatable = false, length = 20)
	private AuthProvider provider;

	/** 제공자가 발급한 계정 고유 ID. 구글은 ID 토큰의 {@code sub}이며, 숫자처럼 보여도 문자열로 다룬다. */
	@Column(name = "provider_uid", nullable = false, updatable = false, length = 255)
	private String providerUid;

	@CreatedDate
	@Column(name = "linked_at", nullable = false, updatable = false)
	private @Nullable Instant linkedAt;

	/** JPA가 객체를 만들 때 사용하는 기본 생성자. */
	protected MemberIdentity() {
	}

	/**
	 * 회원에 소셜 로그인 수단을 연결한다.
	 *
	 * @param member 연결할 회원. 같은 트랜잭션에서 먼저 저장되어 있어야 한다.
	 * @param provider 소셜 로그인 제공자
	 * @param providerUid 제공자가 발급한 계정 고유 ID(구글은 {@code sub})
	 */
	public MemberIdentity(Member member, AuthProvider provider, String providerUid) {
		this.member = member;
		this.provider = provider;
		this.providerUid = providerUid;
	}

	public @Nullable Long getId() {
		return id;
	}

	/** 지연 로딩 프록시를 돌려준다. 회원 ID만 필요하면 {@code getMember().getId()}는 추가 조회 없이 값을 돌려준다. */
	public Member getMember() {
		return member;
	}

	public AuthProvider getProvider() {
		return provider;
	}

	public String getProviderUid() {
		return providerUid;
	}

	/** 저장 전에는 Auditing이 값을 채우지 않았으므로 {@code null}이다. */
	public @Nullable Instant getLinkedAt() {
		return linkedAt;
	}

}
