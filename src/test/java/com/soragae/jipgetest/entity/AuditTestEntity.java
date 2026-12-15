package com.soragae.jipgetest.entity;

import com.soragae.jipge.global.entity.BaseTimeEntity;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * {@link BaseTimeEntity} 검증용 테스트 엔티티.
 *
 * <p>애플리케이션 패키지 안에 두면 {@code JipgeApplicationTests}({@code ddl-auto: validate})에서도 등록되어
 * 테이블이 없다는 이유로 실패하므로, 패키지를 밖에 두고 필요한 테스트에서만 {@code @EntityScan}으로 등록한다.
 */
@Entity
@Table(name = "audit_test_entity")
public class AuditTestEntity extends BaseTimeEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	private String name;

	/** JPA가 객체를 만들 때 사용하는 기본 생성자. */
	protected AuditTestEntity() {
	}

	public AuditTestEntity(String name) {
		this.name = name;
	}

	public Long getId() {
		return id;
	}

	/** 수정 시각 갱신을 확인하기 위해 이름을 바꾼다. */
	public void rename(String name) {
		this.name = name;
	}

}
