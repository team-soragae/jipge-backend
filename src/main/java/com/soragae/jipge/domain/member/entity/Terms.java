package com.soragae.jipge.domain.member.entity;

import java.time.Instant;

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
 * 약관 버전({@code terms}).
 *
 * <p>개정할 때 기존 행을 고치지 않고 새 버전 행을 추가한다. 회원이 어느 버전에 동의했는지 동의 기록이 이 행을 가리키므로,
 * 행을 고치면 과거 동의의 근거가 사라지기 때문이다. 그래서 값을 바꾸는 메서드를 두지 않으며 모든 컬럼을 수정 불가로
 * 매핑한다. {@code (type, version)}은 DB 고유 제약으로 중복을 막는다.
 */
@Entity
@Table(name = "terms")
public class Terms {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private @Nullable Long id;

	@Enumerated(EnumType.STRING)
	@Column(name = "type", nullable = false, updatable = false, length = 20)
	private TermsType type;

	@Column(name = "version", nullable = false, updatable = false, length = 20)
	private String version;

	@Column(name = "required", nullable = false, updatable = false)
	private boolean required;

	/** 약관 본문 위치. 만 14세 이상 확인({@link TermsType#AGE_14})은 본문이 없으므로 {@code null}이다. */
	@Column(name = "content_url", updatable = false, length = 500)
	private @Nullable String contentUrl;

	/** 시행 시각. 같은 유형에서 이 시각이 지난 최신 버전을 회원에게 보여 준다. */
	@Column(name = "effective_at", nullable = false, updatable = false)
	private Instant effectiveAt;

	/** JPA가 객체를 만들 때 사용하는 기본 생성자. */
	protected Terms() {
	}

	/**
	 * 새 약관 버전을 만든다. 운영 데이터는 마이그레이션이나 관리 기능으로 넣으며, 이 생성자는 그 경로와 테스트에서 쓴다.
	 *
	 * @param type 약관 유형
	 * @param version 버전 문자열. 같은 유형 안에서 고유해야 한다.
	 * @param required 필수 동의 여부
	 * @param contentUrl 약관 본문 위치. 본문이 없는 유형이면 {@code null}이다.
	 * @param effectiveAt 시행 시각
	 */
	public Terms(TermsType type, String version, boolean required, @Nullable String contentUrl, Instant effectiveAt) {
		this.type = type;
		this.version = version;
		this.required = required;
		this.contentUrl = contentUrl;
		this.effectiveAt = effectiveAt;
	}

	public @Nullable Long getId() {
		return id;
	}

	public TermsType getType() {
		return type;
	}

	public String getVersion() {
		return version;
	}

	public boolean isRequired() {
		return required;
	}

	public @Nullable String getContentUrl() {
		return contentUrl;
	}

	public Instant getEffectiveAt() {
		return effectiveAt;
	}

}
