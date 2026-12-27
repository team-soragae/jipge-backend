package com.soragae.jipge.domain.conversation.entity;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 회원이 고정한 카드({@code pins}). 회원만 쓴다(REQ-009, REQ-017).
 *
 * <p>카드 행이 지워지면 DB의 {@code ON DELETE CASCADE}로 함께 지워진다. 대화를 삭제할 때는 카드 행이 7일 동안 남으므로
 * 핀을 직접 지운다(D-15).
 */
@Entity
@Table(name = "pins")
public class Pin {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private @Nullable Long id;

	@Column(name = "member_id", nullable = false, updatable = false)
	private long memberId;

	@Column(name = "component_id", nullable = false, updatable = false, length = 30)
	private String componentId;

	@Column(name = "pinned_at", nullable = false, updatable = false)
	private Instant pinnedAt;

	/** JPA가 객체를 만들 때 사용하는 기본 생성자. */
	protected Pin() {
	}

	public Pin(long memberId, String componentId, Instant now) {
		this.memberId = memberId;
		this.componentId = componentId;
		this.pinnedAt = now;
	}

	/** 저장 전에는 DB가 번호를 매기지 않았으므로 {@code null}이다. */
	public @Nullable Long getId() {
		return this.id;
	}

	public long getMemberId() {
		return this.memberId;
	}

	public String getComponentId() {
		return this.componentId;
	}

	public Instant getPinnedAt() {
		return this.pinnedAt;
	}

}
