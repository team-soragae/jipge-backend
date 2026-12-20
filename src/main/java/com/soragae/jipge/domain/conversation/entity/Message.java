package com.soragae.jipge.domain.conversation.entity;

import java.time.Instant;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 사용자·AI 메시지({@code messages}). {@code seq}는 대화 안에서의 순서이며 1부터 시작한다.
 */
@Entity
@Table(name = "messages")
public class Message extends AssignedIdEntity {

	@Id
	@Column(name = "id", length = 30)
	private String id;

	@Column(name = "conversation_id", nullable = false, updatable = false, length = 30)
	private String conversationId;

	@Column(name = "turn_id", nullable = false, updatable = false, length = 30)
	private String turnId;

	@Column(name = "seq", nullable = false, updatable = false)
	private int seq;

	@Enumerated(EnumType.STRING)
	@Column(name = "role", nullable = false, updatable = false, length = 10)
	private MessageRole role;

	@Column(name = "content", nullable = false, updatable = false, columnDefinition = "text")
	private String content;

	/** 온보딩·카드 제출값(JSON 문자열). 일반 질문은 {@code null}이다. */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "input_payload", updatable = false)
	private @Nullable String inputPayload;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, updatable = false, length = 10)
	private MessageStatus status;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	/** JPA가 객체를 만들 때 사용하는 기본 생성자. */
	protected Message() {
	}

	public Message(String id, String conversationId, String turnId, int seq, MessageRole role, String content,
			@Nullable String inputPayload, MessageStatus status, Instant now) {
		this.id = id;
		this.conversationId = conversationId;
		this.turnId = turnId;
		this.seq = seq;
		this.role = role;
		this.content = content;
		this.inputPayload = inputPayload;
		this.status = status;
		this.createdAt = now;
	}

	@Override
	public String getId() {
		return this.id;
	}

	public String getTurnId() {
		return this.turnId;
	}

	public int getSeq() {
		return this.seq;
	}

	public MessageRole getRole() {
		return this.role;
	}

	public String getContent() {
		return this.content;
	}

	public MessageStatus getStatus() {
		return this.status;
	}

}
