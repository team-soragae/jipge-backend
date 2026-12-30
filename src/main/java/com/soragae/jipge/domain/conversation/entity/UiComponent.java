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
 * 대화에 표시하는 카드({@code ui_components}). 카드 ID와 내용은 FastAPI가 만들며 Spring은 그대로 저장한다(D-34).
 *
 * <p>조건이 바뀌어 같은 종류의 결과를 다시 계산하면 이전 카드는 {@link UiComponentStatus#SUPERSEDED}가 되고, 화면은
 * "이전 조건 기준"으로 표시한다.
 */
@Entity
@Table(name = "ui_components")
public class UiComponent extends AssignedIdEntity {

	/** 위험분석 입력 카드의 유형. 등기부 업로드와 확인에 쓴다(OCR·위험분석 설계서 9.1절). */
	public static final String RISK_REVIEW_CARD = "RiskReviewCard";

	/** 위험분석 결과 카드의 유형(OCR·위험분석 설계서 9.2절). */
	public static final String RISK_REPORT_CARD = "RiskReportCard";

	/** {@code fallback_text} 컬럼 길이. */
	public static final int FALLBACK_TEXT_MAX_LENGTH = 500;

	@Id
	@Column(name = "id", length = 30)
	private String id;

	@Column(name = "conversation_id", nullable = false, updatable = false, length = 30)
	private String conversationId;

	@Column(name = "message_id", nullable = false, updatable = false, length = 30)
	private String messageId;

	/** 결과 카드가 보여 주는 결과. 입력 카드는 {@code null}이다. */
	@Column(name = "result_id", updatable = false, length = 30)
	private @Nullable String resultId;

	@Column(name = "type", nullable = false, updatable = false, length = 50)
	private String type;

	@Column(name = "schema_version", nullable = false, updatable = false)
	private int schemaVersion;

	/** 카드 데이터(JSON 문자열). */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "props", nullable = false, updatable = false)
	private String props;

	@Column(name = "fallback_text", nullable = false, updatable = false, length = FALLBACK_TEXT_MAX_LENGTH)
	private String fallbackText;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 12)
	private UiComponentStatus status;

	@Column(name = "superseded_by", length = 30)
	private @Nullable String supersededBy;

	@Column(name = "seq", nullable = false, updatable = false)
	private int seq;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	/** JPA가 객체를 만들 때 사용하는 기본 생성자. */
	protected UiComponent() {
	}

	public UiComponent(String id, String conversationId, String messageId, @Nullable String resultId, String type,
			int schemaVersion, String props, String fallbackText, int seq, Instant now) {
		this.id = id;
		this.conversationId = conversationId;
		this.messageId = messageId;
		this.resultId = resultId;
		this.type = type;
		this.schemaVersion = schemaVersion;
		this.props = props;
		this.fallbackText = fallbackText;
		this.status = UiComponentStatus.ACTIVE;
		this.seq = seq;
		this.createdAt = now;
	}

	/**
	 * 이전 조건 카드로 바꾼다.
	 *
	 * @param supersededBy 이 카드를 대신하는 새 카드 ID. 알 수 없으면 {@code null}이다.
	 */
	public void supersede(@Nullable String supersededBy) {
		this.status = UiComponentStatus.SUPERSEDED;
		if (supersededBy != null) {
			this.supersededBy = supersededBy;
		}
	}

	/**
	 * 이 카드를 대신하는 카드의 연결을 잠시 떼어 낸다. 상태는 그대로다. 카드 여러 개를 한 번에 DB에 넣을 때, 아직 없는 카드를
	 * 가리키지 않게 하려고 쓴다.
	 *
	 * @return 떼어 낸 카드 ID. 없었으면 {@code null}이다.
	 */
	public @Nullable String detachSupersededBy() {
		String detached = this.supersededBy;
		this.supersededBy = null;
		return detached;
	}

	@Override
	public String getId() {
		return this.id;
	}

	public String getConversationId() {
		return this.conversationId;
	}

	public String getMessageId() {
		return this.messageId;
	}

	public @Nullable String getResultId() {
		return this.resultId;
	}

	public String getType() {
		return this.type;
	}

	public int getSchemaVersion() {
		return this.schemaVersion;
	}

	public String getProps() {
		return this.props;
	}

	public String getFallbackText() {
		return this.fallbackText;
	}

	public UiComponentStatus getStatus() {
		return this.status;
	}

	public int getSeq() {
		return this.seq;
	}

}
