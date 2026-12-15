package com.soragae.jipge.global.entity;

import java.time.Instant;

import org.jspecify.annotations.Nullable;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import jakarta.persistence.Column;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.MappedSuperclass;

/**
 * 생성 시각({@code created_at})과 수정 시각({@code updated_at})을 자동으로 기록하는 엔티티의 공통 부모.
 *
 * <p>{@code ddl-auto: validate}이므로 상속한 엔티티의 테이블에는 마이그레이션으로 두 컬럼을 만들어야 한다.
 * <pre>{@code
 * created_at timestamptz not null,
 * updated_at timestamptz not null
 * }</pre>
 *
 * <p>팀 규칙에 따라 시간대 정보가 없는 {@code LocalDateTime} 대신 {@link Instant}를 쓰고 DB에는 {@code timestamptz}로
 * 저장한다. 값은 JPA Auditing이 채우므로 setter를 두지 않으며, 저장 전({@code persist} 전)에는 {@code null}이다.
 */
@MappedSuperclass
@EntityListeners(AuditingEntityListener.class)
public abstract class BaseTimeEntity {

	@CreatedDate
	@Column(name = "created_at", nullable = false, updatable = false)
	private @Nullable Instant createdAt;

	@LastModifiedDate
	@Column(name = "updated_at", nullable = false)
	private @Nullable Instant updatedAt;

	public @Nullable Instant getCreatedAt() {
		return createdAt;
	}

	public @Nullable Instant getUpdatedAt() {
		return updatedAt;
	}

}
