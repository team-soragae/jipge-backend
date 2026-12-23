package com.soragae.jipge.domain.member.dto;

import org.jspecify.annotations.Nullable;

import com.soragae.jipge.domain.member.entity.HousingProfile;
import com.soragae.jipge.domain.member.entity.MaritalStatus;

/**
 * 내 주거 프로필({@code GET /api/v1/me/profile}). 입력하지 않은 항목은 {@code null}이다.
 *
 * @param version 저장할 때마다 1 오르는 버전. 저장한 적이 없으면 0이다.
 * @param income 월 소득(원)
 * @param assets 총자산(원)
 * @param sensitiveConsent 민감정보(소득·자산) 동의가 유효한지
 */
public record HousingProfileResponse(int version, @Nullable String regionCode, @Nullable String regionName,
		@Nullable Long depositMax, @Nullable Long monthlyRentMax, @Nullable Long maintenanceFeeMax,
		@Nullable Integer birthYear, @Nullable String residenceCode, @Nullable String residenceName,
		@Nullable Integer householdSize, @Nullable Long income, @Nullable Long assets, @Nullable Boolean ownsHouse,
		@Nullable Boolean isHouseholdHead, @Nullable MaritalStatus maritalStatus, @Nullable Long carValue,
		boolean sensitiveConsent) {

	public static HousingProfileResponse of(HousingProfile profile, boolean sensitiveConsent) {
		return new HousingProfileResponse(profile.getVersion(), profile.getRegionCode(), profile.getRegionName(),
				profile.getDepositMax(), profile.getMonthlyRentMax(), profile.getMaintenanceFeeMax(),
				profile.getBirthYear(), profile.getResidenceCode(), profile.getResidenceName(),
				profile.getHouseholdSize(), profile.getIncome(), profile.getAssets(), profile.getOwnsHouse(),
				profile.getHouseholdHead(), profile.getMaritalStatus(), profile.getCarValue(), sensitiveConsent);
	}

	/** 소득·자산이 로그에 남지 않도록 값을 뺀다. */
	@Override
	public String toString() {
		return "HousingProfileResponse[version=" + this.version + "]";
	}

}
