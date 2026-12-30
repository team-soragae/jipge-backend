package com.soragae.jipge.domain.auth.history;

import java.time.Instant;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

/** 로그인 기록({@link LoginHistory}) 저장소. */
public interface LoginHistoryRepository extends JpaRepository<LoginHistory, Long> {

	/**
	 * {@code cutoff}까지 만든 기록을 한 번에 지운다.
	 *
	 * @return 지운 기록 수
	 */
	@Transactional
	@Modifying
	@Query("delete from LoginHistory h where h.createdAt <= :cutoff")
	int deleteCreatedUntil(@Param("cutoff") Instant cutoff);

}
