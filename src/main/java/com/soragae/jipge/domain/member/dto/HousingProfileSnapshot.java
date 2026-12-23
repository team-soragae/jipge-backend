package com.soragae.jipge.domain.member.dto;

import org.jspecify.annotations.Nullable;

import com.soragae.jipge.domain.member.entity.HousingProfile;
import com.soragae.jipge.domain.member.entity.MaritalStatus;

/**
 * 판정용 주거 프로필. FastAPI에 주는 값이며(턴 접수 응답의 {@code profile}, 내부 프로필 조회) 새 대화의 초기 조건을 채울
 * 때도 쓴다. 소득·자산 원값이 들어 있으므로 규칙 엔진에만 쓴다(NFR-031).
 *
 * @param version 프로필 버전. 저장한 적이 없으면 0이다. FastAPI는 결과의 {@code profileVersion}으로 돌려준다.
 */
public record HousingProfileSnapshot(int version, @Nullable String regionCode, @Nullable String regionName,
		@Nullable Long depositMax, @Nullable Long monthlyRentMax, @Nullable Long maintenanceFeeMax,
		@Nullable Integer birthYear, @Nullable String residenceCode, @Nullable String residenceName,
		@Nullable Integer householdSize, @Nullable Long income, @Nullable Long assets, @Nullable Boolean ownsHouse,
		@Nullable Boolean isHouseholdHead, @Nullable MaritalStatus maritalStatus, @Nullable Long carValue) {

	public static HousingProfileSnapshot from(HousingProfile profile) {
		return new HousingProfileSnapshot(profile.getVersion(), profile.getRegionCode(), profile.getRegionName(),
				profile.getDepositMax(), profile.getMonthlyRentMax(), profile.getMaintenanceFeeMax(),
				profile.getBirthYear(), profile.getResidenceCode(), profile.getResidenceName(),
				profile.getHouseholdSize(), profile.getIncome(), profile.getAssets(), profile.getOwnsHouse(),
				profile.getHouseholdHead(), profile.getMaritalStatus(), profile.getCarValue());
	}

	/** 소득·자산이 로그에 남지 않도록 값을 뺀다. */
	@Override
	public String toString() {
		return "HousingProfileSnapshot[version=" + this.version + "]";
	}

}
