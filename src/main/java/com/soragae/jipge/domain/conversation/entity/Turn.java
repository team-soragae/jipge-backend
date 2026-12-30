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
 * 질문 한 번의 실행 기록({@code turns}). 턴 ID는 요청 ID 역할을 한다(NFR-017).
 *
 * <p>같은 대화에서는 턴을 하나씩만 실행한다. 실행 중({@link TurnStatus#RUNNING}) 턴은 완료·실패 보고를 받거나, 보고 없이
 * 제한 시간이 지나 다음 턴 접수 때 중단 처리되면 끝난다(상태 설계서 4.2절).
 */
@Entity
@Table(name = "turns")
public class Turn extends AssignedIdEntity {

	@Id
	@Column(name = "id", length = 30)
	private String id;

	@Column(name = "conversation_id", nullable = false, updatable = false, length = 30)
	private String conversationId;

	@Column(name = "client_message_id", nullable = false, updatable = false, length = 64)
	private String clientMessageId;

	@Enumerated(EnumType.STRING)
	@Column(name = "input_type", nullable = false, updatable = false, length = 12)
	private TurnInputType inputType;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 12)
	private TurnStatus status;

	@Column(name = "base_state_version", nullable = false, updatable = false)
	private int baseStateVersion;

	@Column(name = "result_state_version")
	private @Nullable Integer resultStateVersion;

	/** Tool 호출 기록(JSON 문자열). 민감정보는 넣지 않는다. */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "trace", nullable = false)
	private String trace;

	@Column(name = "first_event_ms")
	private @Nullable Integer firstEventMs;

	@Column(name = "total_ms")
	private @Nullable Integer totalMs;

	@Column(name = "error_code", length = 40)
	private @Nullable String errorCode;

	@Column(name = "started_at", nullable = false, updatable = false)
	private Instant startedAt;

	@Column(name = "completed_at")
	private @Nullable Instant completedAt;

	/** JPA가 객체를 만들 때 사용하는 기본 생성자. */
	protected Turn() {
	}

	/**
	 * 접수한 턴을 실행 중 상태로 만든다.
	 *
	 * @param baseStateVersion 턴을 시작할 때의 조건 버전
	 */
	public Turn(String id, String conversationId, String clientMessageId, TurnInputType inputType,
			int baseStateVersion, Instant now) {
		this.id = id;
		this.conversationId = conversationId;
		this.clientMessageId = clientMessageId;
		this.inputType = inputType;
		this.status = TurnStatus.RUNNING;
		this.baseStateVersion = baseStateVersion;
		this.trace = "[]";
		this.startedAt = now;
	}

	public void complete(int resultStateVersion, @Nullable String trace, @Nullable Integer firstEventMs,
			@Nullable Integer totalMs, Instant now) {
		this.status = TurnStatus.COMPLETED;
		this.resultStateVersion = resultStateVersion;
		finish(trace, now);
		this.firstEventMs = firstEventMs;
		this.totalMs = totalMs;
	}

	public void fail(String errorCode, @Nullable String trace, Instant now) {
		this.status = TurnStatus.FAILED;
		this.errorCode = errorCode;
		finish(trace, now);
	}

	/** 보고 없이 제한 시간이 지난 턴을 중단 처리한다. */
	public void interrupt(Instant now) {
		this.status = TurnStatus.INTERRUPTED;
		this.completedAt = now;
	}

	private void finish(@Nullable String trace, Instant now) {
		if (trace != null) {
			this.trace = trace;
		}
		this.completedAt = now;
	}

	public boolean isRunning() {
		return this.status == TurnStatus.RUNNING;
	}

	@Override
	public String getId() {
		return this.id;
	}

	public String getConversationId() {
		return this.conversationId;
	}

	public String getClientMessageId() {
		return this.clientMessageId;
	}

	public TurnInputType getInputType() {
		return this.inputType;
	}

	public TurnStatus getStatus() {
		return this.status;
	}

	public int getBaseStateVersion() {
		return this.baseStateVersion;
	}

	public @Nullable Integer getResultStateVersion() {
		return this.resultStateVersion;
	}

	public Instant getStartedAt() {
		return this.startedAt;
	}

}
