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
 * 회원 대화와 대화 상태({@code conversations}). 대화 상태({@code state})는 채팅과 카드가 함께 쓰는 조건이다(D-35).
 *
 * <p>{@code state}는 저장 형식 그대로 보관한다. 소득·자산은 암호화되어 있으므로
 * {@link com.soragae.jipge.domain.conversation.support.ConversationStateCodec}으로 되돌려 읽는다. 형식은 상태 설계서 v1.0을 따르며 안쪽 필드는 FastAPI가 책임진다.
 * 조건({@code state.conditions})이 바뀔 때만 {@code stateVersion}을 올린다.
 */
@Entity
@Table(name = "conversations")
public class Conversation extends AssignedIdEntity {

	/** 제목 컬럼의 길이. {@code VARCHAR(100)}은 문자 수로 세므로 UTF-16 길이가 아니라 코드 포인트 수로 비교한다. */
	public static final int TITLE_MAX_LENGTH = 100;

	@Id
	@Column(name = "id", length = 30)
	private String id;

	@Column(name = "member_id", nullable = false, updatable = false)
	private long memberId;

	@Column(name = "title", length = TITLE_MAX_LENGTH)
	private @Nullable String title;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 10)
	private ConversationStatus status;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "state", nullable = false)
	private String state;

	@Column(name = "state_version", nullable = false)
	private int stateVersion;

	@Column(name = "state_schema_version", nullable = false)
	private int stateSchemaVersion;

	@Column(name = "last_message_at", nullable = false)
	private Instant lastMessageAt;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "deleted_at")
	private @Nullable Instant deletedAt;

	/** JPA가 객체를 만들 때 사용하는 기본 생성자. */
	protected Conversation() {
	}

	/**
	 * 새 대화를 만든다. 조건 버전은 0에서 시작한다.
	 *
	 * @param state 초기 대화 상태(저장 형식)
	 */
	public Conversation(String id, long memberId, String state, Instant now) {
		this.id = id;
		this.memberId = memberId;
		this.status = ConversationStatus.ACTIVE;
		this.state = state;
		this.stateVersion = 0;
		this.stateSchemaVersion = 1;
		this.lastMessageAt = now;
		this.createdAt = now;
	}

	/** Valkey에 둘 비회원 대화를 만든다. 회원 ID는 회원 계정으로 옮길 때 채우므로 여기서는 0이다. */
	public static Conversation forGuest(String id, String state, Instant now) {
		return new Conversation(id, 0, state, now);
	}

	/** 비회원 대화의 주인을 정한다. DB에 저장하기 전에만 부른다. */
	public void assignTo(long memberId) {
		this.memberId = memberId;
	}

	/**
	 * 턴 완료 보고의 대화 상태를 저장한다.
	 *
	 * @param state 새 대화 상태(저장 형식)
	 * @param conditionsChanged 조건이 실제로 바뀌었는지. 바뀌었을 때만 조건 버전을 1 올린다(상태 설계서 4.1절).
	 */
	public void updateState(String state, int stateSchemaVersion, boolean conditionsChanged) {
		this.state = state;
		this.stateSchemaVersion = stateSchemaVersion;
		if (conditionsChanged) {
			this.stateVersion++;
		}
	}

	/**
	 * 제목이 아직 없으면 첫 질문을 제목으로 쓴다. 이후 질문은 제목을 바꾸지 않는다(REQ-060).
	 *
	 * <p>질문이 컬럼 길이({@value #TITLE_MAX_LENGTH}자)보다 길면 저장할 수 있는 만큼만 앞에서부터 쓴다.
	 */
	public void assignTitleIfAbsent(String firstQuestion) {
		if (this.title != null) {
			return;
		}
		boolean fits = firstQuestion.codePointCount(0, firstQuestion.length()) <= TITLE_MAX_LENGTH;
		this.title = fits ? firstQuestion
				: firstQuestion.substring(0, firstQuestion.offsetByCodePoints(0, TITLE_MAX_LENGTH));
	}

	/**
	 * 대화를 삭제한 것으로 표시한다. 목록·조회·턴 접수에서 바로 빠지고, 행은 7일 뒤 배치가 지운다(테이블 정의서 7절).
	 */
	public void delete(Instant now) {
		this.status = ConversationStatus.DELETED;
		this.deletedAt = now;
	}

	/** 메시지가 추가된 시각을 기록한다. 대화 목록 정렬에 쓴다. */
	public void touch(Instant now) {
		this.lastMessageAt = now;
	}

	public boolean isOwnedBy(long memberId) {
		return this.memberId == memberId;
	}

	public boolean isActive() {
		return this.status == ConversationStatus.ACTIVE;
	}

	@Override
	public String getId() {
		return this.id;
	}

	public long getMemberId() {
		return this.memberId;
	}

	public @Nullable String getTitle() {
		return this.title;
	}

	public String getState() {
		return this.state;
	}

	public int getStateVersion() {
		return this.stateVersion;
	}

	public int getStateSchemaVersion() {
		return this.stateSchemaVersion;
	}

	public Instant getLastMessageAt() {
		return this.lastMessageAt;
	}

}
