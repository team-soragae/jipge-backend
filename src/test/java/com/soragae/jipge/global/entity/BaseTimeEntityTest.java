package com.soragae.jipge.global.entity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import java.time.Clock;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.soragae.jipge.global.config.JpaAuditingConfig;
import com.soragae.jipge.global.crypto.SensitiveDataConfig;
import com.soragae.jipgetest.entity.AuditTestEntity;

/**
 * {@link BaseTimeEntity}의 생성·수정 시각 기록을 검증한다.
 *
 * <p>{@code Instant}가 {@code timestamptz}로 시간대 변환 없이 저장·조회되는지는 실제 DB에서만 확인할 수 있어
 * PostgreSQL에 연결한다(jipge-infra DB 필요). 테스트 테이블은 {@code create-drop}으로 만들고 지운다.
 */
@DataJpaTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({ JpaAuditingConfig.class, SensitiveDataConfig.class, BaseTimeEntityTest.TestEntityScanConfig.class })
class BaseTimeEntityTest {

	/** PostgreSQL은 마이크로초까지 저장하므로, 비교가 정확하도록 나노초 단위가 없는 시각을 사용한다. */
	private static final Instant CREATED_TIME = Instant.parse("2026-01-01T00:00:00Z");

	private static final Instant UPDATED_TIME = Instant.parse("2026-01-01T09:30:00.123456Z");

	@MockitoBean
	private Clock clock;

	@Autowired
	private TestEntityManager entityManager;

	@Test
	void 처음_저장하면_생성_시각과_수정_시각을_같은_현재_시각으로_기록한다() {
		// given
		given(clock.instant()).willReturn(CREATED_TIME);

		// when
		AuditTestEntity entity = entityManager.persistFlushFind(new AuditTestEntity("집게"));

		// then
		assertThat(entity.getCreatedAt()).isEqualTo(CREATED_TIME);
		assertThat(entity.getUpdatedAt()).isEqualTo(CREATED_TIME);
	}

	@Test
	void 변경하면_수정_시각만_바뀌고_생성_시각은_유지된다() {
		// given: CREATED_TIME에 저장된 엔티티
		given(clock.instant()).willReturn(CREATED_TIME);
		AuditTestEntity entity = entityManager.persistAndFlush(new AuditTestEntity("집게"));

		// when: UPDATED_TIME에 이름을 바꾸고 DB에 반영
		given(clock.instant()).willReturn(UPDATED_TIME);
		entity.rename("소라게");
		entityManager.flush();
		entityManager.clear();

		// then: DB에서 다시 읽은 값 기준으로 확인한다
		AuditTestEntity found = entityManager.find(AuditTestEntity.class, entity.getId());
		assertThat(found.getCreatedAt()).isEqualTo(CREATED_TIME);
		assertThat(found.getUpdatedAt()).isEqualTo(UPDATED_TIME);
	}

	@Test
	void 시간_컬럼은_timestamptz로_만들어진다() {
		// when: Hibernate가 Instant 필드로 만든 컬럼 타입을 DB에서 조회
		Object createdAtType = entityManager.getEntityManager()
			.createNativeQuery("select data_type from information_schema.columns "
					+ "where table_name = 'audit_test_entity' and column_name = 'created_at'")
			.getSingleResult();

		// then: 마이그레이션에서도 같은 타입(timestamptz)을 써야 ddl-auto: validate를 통과한다
		assertThat(createdAtType).isEqualTo("timestamp with time zone");
	}

	/**
	 * 테스트 전용 엔티티({@link AuditTestEntity})만 등록한다.
	 *
	 * <ul>
	 *   <li>{@code @EntityScan}은 기본 검색 범위를 대체한다. 애플리케이션 패키지를 함께 지정하면 이 테스트의
	 *       {@code create-drop}이 Flyway가 만든 회원 테이블까지 지우고 다시 만든 뒤 테스트가 끝날 때 삭제한다. 그러면
	 *       Flyway 이력과 실제 테이블이 어긋나 이후 서버가 시작되지 않으므로, 애플리케이션 엔티티는 넣지 않는다.</li>
	 *   <li>{@code @DataJpaTest}는 애플리케이션의 Repository도 등록하는데, 엔티티를 등록하지 않았으므로 그대로 두면
	 *       컨텍스트를 만들 수 없다. {@code @EnableJpaRepositories}를 직접 선언하면 Repository 자동 등록이 꺼지므로,
	 *       Repository가 없는 테스트 엔티티 패키지만 지정한다.</li>
	 * </ul>
	 */
	@TestConfiguration(proxyBeanMethods = false)
	@EntityScan(basePackageClasses = AuditTestEntity.class)
	@EnableJpaRepositories(basePackageClasses = AuditTestEntity.class)
	static class TestEntityScanConfig {

	}

}
