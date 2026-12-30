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
 * Tool 실행 결과({@code analysis_results}). 저장한 뒤에는 고치지 않는다(NFR-014). 결과 ID는 FastAPI가 만든다.
 *
 * <p>채팅에서 만든 결과는 대화·턴 ID가 있고, 탭에서 실행한 결과는 둘 다 {@code null}이다.
 */
@Entity
@Table(name = "analysis_results")
public class AnalysisResult extends AssignedIdEntity {

	@Id
	@Column(name = "id", length = 30)
	private String id;

	@Column(name = "member_id", nullable = false, updatable = false)
	private long memberId;

	@Column(name = "conversation_id", updatable = false, length = 30)
	private @Nullable String conversationId;

	@Column(name = "turn_id", updatable = false, length = 30)
	private @Nullable String turnId;

	@Enumerated(EnumType.STRING)
	@Column(name = "source", nullable = false, updatable = false, length = 5)
	private ResultSource source;

	@Column(name = "tool", nullable = false, updatable = false, length = 50)
	private String tool;

	@Column(name = "schema_version", nullable = false, updatable = false)
	private int schemaVersion;

	/** 계산 입력 전체(JSON 문자열). 소득·자산은 구간값만 담긴다. */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "input", nullable = false, updatable = false)
	private String input;

	/** 계산 출력 전체(JSON 문자열). */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "output", nullable = false, updatable = false)
	private String output;

	@Column(name = "state_version", updatable = false)
	private @Nullable Integer stateVersion;

	@Column(name = "profile_version", updatable = false)
	private @Nullable Integer profileVersion;

	@Column(name = "is_what_if", nullable = false, updatable = false)
	private boolean whatIf;

	@Column(name = "rule_version", nullable = false, updatable = false, length = 30)
	private String ruleVersion;

	@Column(name = "data_version", nullable = false, updatable = false, length = 30)
	private String dataVersion;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	/** JPA가 객체를 만들 때 사용하는 기본 생성자. */
	protected AnalysisResult() {
	}

	public AnalysisResult(String id, long memberId, @Nullable String conversationId, @Nullable String turnId,
			ResultSource source, String tool, int schemaVersion, String input, String output,
			@Nullable Integer stateVersion, @Nullable Integer profileVersion, boolean whatIf, String ruleVersion,
			String dataVersion, Instant now) {
		this.id = id;
		this.memberId = memberId;
		this.conversationId = conversationId;
		this.turnId = turnId;
		this.source = source;
		this.tool = tool;
		this.schemaVersion = schemaVersion;
		this.input = input;
		this.output = output;
		this.stateVersion = stateVersion;
		this.profileVersion = profileVersion;
		this.whatIf = whatIf;
		this.ruleVersion = ruleVersion;
		this.dataVersion = dataVersion;
		this.createdAt = now;
	}

	/** 비회원 결과의 주인을 정한다. DB에 저장하기 전에만 부른다. */
	public void assignTo(long memberId) {
		this.memberId = memberId;
	}

	@Override
	public String getId() {
		return this.id;
	}

	public long getMemberId() {
		return this.memberId;
	}

	public String getTool() {
		return this.tool;
	}

	public String getInput() {
		return this.input;
	}

	public String getOutput() {
		return this.output;
	}

	public @Nullable Integer getStateVersion() {
		return this.stateVersion;
	}

	public boolean isWhatIf() {
		return this.whatIf;
	}

	public String getRuleVersion() {
		return this.ruleVersion;
	}

	public String getDataVersion() {
		return this.dataVersion;
	}

	public Instant getCreatedAt() {
		return this.createdAt;
	}

}
