package com.soragae.jipge.domain.member.entity;

import java.time.Instant;

import org.jspecify.annotations.Nullable;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * 회원의 약관 동의 기록({@code member_consents}).
 *
 * <p>동의한 약관 버전만 행으로 남긴다. 동의하지 않은 약관은 행이 없으며, 한 회원이 같은 약관 버전에 두 번 동의할 수
 * 없도록 DB가 {@code (member_id, terms_id)} 고유 제약으로 막는다. 동의 기록이 남은 약관 버전은 삭제할 수 없다.
 *
 * <p>선택 동의(민감정보)를 철회하면 행을 지우지 않고 철회 시각({@code revoked_at})을 남긴다. 다시 동의하면 같은 행의
 * 철회 시각을 비우고 동의 시각을 갱신한다.
 *
 * <p>처음 동의한 시각({@code agreed_at})은 JPA Auditing이 {@link java.time.Clock} 빈 기준으로 채운다.
 */
@Entity
@Table(name = "member_consents")
@EntityListeners(AuditingEntityListener.class)
public class MemberConsent {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private @Nullable Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "member_id", nullable = false, updatable = false)
	private Member member;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "terms_id", nullable = false, updatable = false)
	private Terms terms;

	@CreatedDate
	@Column(name = "agreed_at", nullable = false)
	private @Nullable Instant agreedAt;

	@Column(name = "revoked_at")
	private @Nullable Instant revokedAt;

	/** JPA가 객체를 만들 때 사용하는 기본 생성자. */
	protected MemberConsent() {
	}

	/**
	 * 회원이 약관 버전에 동의한 기록을 만든다.
	 *
	 * @param member 동의한 회원
	 * @param terms 동의한 약관 버전
	 */
	public MemberConsent(Member member, Terms terms) {
		this.member = member;
		this.terms = terms;
	}

	/** 동의를 철회한다. */
	public void revoke(Instant now) {
		this.revokedAt = now;
	}

	/** 철회한 약관에 다시 동의한다. */
	public void agreeAgain(Instant now) {
		this.agreedAt = now;
		this.revokedAt = null;
	}

	public @Nullable Long getId() {
		return id;
	}

	public Member getMember() {
		return member;
	}

	public Terms getTerms() {
		return terms;
	}

	/** 저장 전에는 Auditing이 값을 채우지 않았으므로 {@code null}이다. */
	public @Nullable Instant getAgreedAt() {
		return agreedAt;
	}

	/** 철회하지 않았으면 {@code null}이다. */
	public @Nullable Instant getRevokedAt() {
		return revokedAt;
	}

}
