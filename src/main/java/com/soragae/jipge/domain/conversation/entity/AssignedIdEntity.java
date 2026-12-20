package com.soragae.jipge.domain.conversation.entity;

import org.springframework.data.domain.Persistable;

import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Transient;

/**
 * 서버가 만든 문자열 ID(ULID)를 주 키로 쓰는 엔티티의 공통 부모.
 *
 * <p>ID를 직접 넣는 엔티티는 Spring Data가 새 행인지 알 수 없어 저장 전에 조회(merge)를 한 번 더 한다. 새로 만든 객체는
 * 저장되거나 DB에서 읽히기 전까지 새 행으로 표시해 이 조회를 없앤다.
 */
@MappedSuperclass
public abstract class AssignedIdEntity implements Persistable<String> {

	@Transient
	private boolean isNew = true;

	@Override
	public boolean isNew() {
		return this.isNew;
	}

	@PostPersist
	@PostLoad
	void markNotNew() {
		this.isNew = false;
	}

}
