package com.soragae.jipge.domain.member.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.soragae.jipge.domain.member.entity.HousingProfile;

/**
 * 주거 프로필 저장소. 주 키가 회원 ID다.
 */
public interface HousingProfileRepository extends JpaRepository<HousingProfile, Long> {

}
