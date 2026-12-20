package com.soragae.jipge.domain.member.repository;

import java.time.Instant;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.soragae.jipge.domain.member.entity.Terms;

/**
 * 약관 버전 저장소.
 */
public interface TermsRepository extends JpaRepository<Terms, Long> {

	/**
	 * 유형별로 시행 시각이 지난 가장 최근 버전을 찾는다. 시행 시각이 같은 버전이 둘이면 둘 다 나오므로, 호출하는 쪽이
	 * 나중에 추가된 행(ID가 큰 행)을 고른다.
	 */
	@Query("""
			select t from Terms t
			where t.effectiveAt = (select max(t2.effectiveAt) from Terms t2
			                       where t2.type = t.type and t2.effectiveAt <= :now)
			order by t.id""")
	List<Terms> findInEffect(@Param("now") Instant now);

}
