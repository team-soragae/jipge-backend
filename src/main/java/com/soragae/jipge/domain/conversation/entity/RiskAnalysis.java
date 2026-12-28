package com.soragae.jipge.domain.conversation.entity;

import java.time.Instant;
import java.time.LocalDate;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 위험분석 이력({@code risk_analyses}). 분석이 끝난 경우에만 만들며, 보고서 본문은 {@link AnalysisResult}에 있다.
 *
 * <p>원본 서류와 확인 전 추출값은 저장하지 않는다(D-19). 주소는 호수 일부를 가린 값, 이름은 마스킹한 값만 받는다.
 */
@Entity
@Table(name = "risk_analyses")
public class RiskAnalysis {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private @Nullable Long id;

	@Column(name = "member_id", nullable = false, updatable = false)
	private long memberId;

	@Column(name = "result_id", nullable = false, updatable = false, length = 30)
	private String resultId;

	@Column(name = "address_masked", nullable = false, updatable = false, length = 200)
	private String addressMasked;

	/** 보증금(원) */
	@Column(name = "deposit", nullable = false, updatable = false)
	private long deposit;

	/** 등기부 발급일 */
	@Column(name = "issued_date", nullable = false, updatable = false)
	private LocalDate issuedDate;

	@Enumerated(EnumType.STRING)
	@Column(name = "overall_level", nullable = false, updatable = false, length = 15)
	private RiskLevel overallLevel;

	@Column(name = "signal_count", nullable = false, updatable = false)
	private int signalCount;

	@Column(name = "check_count", nullable = false, updatable = false)
	private int checkCount;

	@Column(name = "unknown_count", nullable = false, updatable = false)
	private int unknownCount;

	/** 사용자가 확인한 추출값(JSON 문자열). 개인 이름은 마스킹되어 있고 주민번호는 없다. */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "confirmed_data", nullable = false, updatable = false)
	private String confirmedData;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	/** JPA가 객체를 만들 때 사용하는 기본 생성자. */
	protected RiskAnalysis() {
	}

	public RiskAnalysis(long memberId, String resultId, String addressMasked, long deposit, LocalDate issuedDate,
			RiskLevel overallLevel, int signalCount, int checkCount, int unknownCount, String confirmedData,
			Instant now) {
		this.memberId = memberId;
		this.resultId = resultId;
		this.addressMasked = addressMasked;
		this.deposit = deposit;
		this.issuedDate = issuedDate;
		this.overallLevel = overallLevel;
		this.signalCount = signalCount;
		this.checkCount = checkCount;
		this.unknownCount = unknownCount;
		this.confirmedData = confirmedData;
		this.createdAt = now;
	}

	public @Nullable Long getId() {
		return this.id;
	}

	public long getMemberId() {
		return this.memberId;
	}

	public String getResultId() {
		return this.resultId;
	}

	public String getAddressMasked() {
		return this.addressMasked;
	}

	public long getDeposit() {
		return this.deposit;
	}

	public LocalDate getIssuedDate() {
		return this.issuedDate;
	}

	public RiskLevel getOverallLevel() {
		return this.overallLevel;
	}

	public int getSignalCount() {
		return this.signalCount;
	}

	public int getCheckCount() {
		return this.checkCount;
	}

	public int getUnknownCount() {
		return this.unknownCount;
	}

	public String getConfirmedData() {
		return this.confirmedData;
	}

	public Instant getCreatedAt() {
		return this.createdAt;
	}

}
