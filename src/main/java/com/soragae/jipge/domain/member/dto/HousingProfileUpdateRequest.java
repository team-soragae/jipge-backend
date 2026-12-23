package com.soragae.jipge.domain.member.dto;

import java.util.Optional;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.soragae.jipge.domain.member.entity.MaritalStatus;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/**
 * 주거 프로필 저장 요청({@code PUT /api/v1/me/profile}).
 *
 * <p>마이페이지는 기본 정보와 소득·자산을 따로 저장하므로 일부 항목만 온다. 그래서 두 경우를 구분한다.
 *
 * <pre>
 * 항목을 보내지 않음  → 필드가 null            → 저장된 값을 그대로 둔다
 * 항목을 null로 보냄  → 필드가 Optional.empty() → 저장된 값을 지운다
 * </pre>
 *
 * <p>값의 범위와 길이는 테이블 정의서 {@code housing_profiles}의 제약과 같다.
 *
 * <p>record로 만들면 보내지 않은 항목도 {@code Optional.empty()}로 채워져 두 경우를 구분할 수 없다. 그래서 받은 항목만
 * 필드에 넣는 일반 클래스로 둔다.
 */
public class HousingProfileUpdateRequest {

	/** 프로필을 조회할 때 받은 버전. 저장한 적이 없으면 0이다. */
	@NotNull
	@JsonProperty
	private @Nullable Integer expectedVersion;

	@JsonProperty
	private @Nullable Optional<@Size(max = 10) String> regionCode;

	@JsonProperty
	private @Nullable Optional<@Size(max = 50) String> regionName;

	@JsonProperty
	private @Nullable Optional<@PositiveOrZero Long> depositMax;

	@JsonProperty
	private @Nullable Optional<@PositiveOrZero Long> monthlyRentMax;

	@JsonProperty
	private @Nullable Optional<@PositiveOrZero Long> maintenanceFeeMax;

	@JsonProperty
	private @Nullable Optional<@Min(1900) @Max(2100) Integer> birthYear;

	@JsonProperty
	private @Nullable Optional<@Size(max = 10) String> residenceCode;

	@JsonProperty
	private @Nullable Optional<@Size(max = 50) String> residenceName;

	@JsonProperty
	private @Nullable Optional<@Min(1) @Max(Short.MAX_VALUE) Integer> householdSize;

	@JsonProperty
	private @Nullable Optional<@PositiveOrZero Long> income;

	@JsonProperty
	private @Nullable Optional<@PositiveOrZero Long> assets;

	@JsonProperty
	private @Nullable Optional<Boolean> ownsHouse;

	@JsonProperty
	private @Nullable Optional<Boolean> isHouseholdHead;

	@JsonProperty
	private @Nullable Optional<MaritalStatus> maritalStatus;

	@JsonProperty
	private @Nullable Optional<@PositiveOrZero Long> carValue;

	/** 소득이나 자산에 값을 넣는 요청인지. 값을 지우는 것({@code null})은 해당하지 않는다. */
	public boolean savesFinancial() {
		return (this.income != null && this.income.isPresent()) || (this.assets != null && this.assets.isPresent());
	}

	/** 검증을 통과한 요청에서는 {@code null}이 아니다. */
	public @Nullable Integer getExpectedVersion() {
		return this.expectedVersion;
	}

	public @Nullable Optional<String> getRegionCode() {
		return this.regionCode;
	}

	public @Nullable Optional<String> getRegionName() {
		return this.regionName;
	}

	public @Nullable Optional<Long> getDepositMax() {
		return this.depositMax;
	}

	public @Nullable Optional<Long> getMonthlyRentMax() {
		return this.monthlyRentMax;
	}

	public @Nullable Optional<Long> getMaintenanceFeeMax() {
		return this.maintenanceFeeMax;
	}

	public @Nullable Optional<Integer> getBirthYear() {
		return this.birthYear;
	}

	public @Nullable Optional<String> getResidenceCode() {
		return this.residenceCode;
	}

	public @Nullable Optional<String> getResidenceName() {
		return this.residenceName;
	}

	public @Nullable Optional<Integer> getHouseholdSize() {
		return this.householdSize;
	}

	public @Nullable Optional<Long> getIncome() {
		return this.income;
	}

	public @Nullable Optional<Long> getAssets() {
		return this.assets;
	}

	public @Nullable Optional<Boolean> getOwnsHouse() {
		return this.ownsHouse;
	}

	public @Nullable Optional<Boolean> getIsHouseholdHead() {
		return this.isHouseholdHead;
	}

	public @Nullable Optional<MaritalStatus> getMaritalStatus() {
		return this.maritalStatus;
	}

	public @Nullable Optional<Long> getCarValue() {
		return this.carValue;
	}

	/** 소득·자산이 로그에 남지 않도록 값을 뺀다. */
	@Override
	public String toString() {
		return "HousingProfileUpdateRequest[expectedVersion=" + this.expectedVersion + "]";
	}

}
