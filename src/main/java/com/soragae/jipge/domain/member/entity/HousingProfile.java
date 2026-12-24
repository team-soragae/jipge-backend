package com.soragae.jipge.domain.member.entity;

import java.time.Instant;
import java.util.Objects;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 주거 프로필({@code housing_profiles}). 회원당 최대 1행이며 처음 저장할 때 만든다. 모든 항목이 선택 입력이다(D-11).
 *
 * <p>닉네임·이메일을 담는 {@link MemberProfile}과는 다른 테이블이다. 탈퇴하면 DB의 {@code ON DELETE CASCADE}로 함께
 * 삭제된다.
 *
 * <p>소득·자산은 이 객체 안에서만 원값이고 DB에는 암호문으로 저장된다. 원값이 로그에 남지 않도록 {@code toString()}을
 * 만들지 않는다. {@code version}은 저장할 때마다 1 오르며, 프론트엔드가 읽은 버전과 다르면 저장을 거절하는 데 쓴다.
 */
@Entity
@Table(name = "housing_profiles")
@EntityListeners(AuditingEntityListener.class)
public class HousingProfile {

	@Id
	@Column(name = "member_id")
	private long memberId;

	@Column(name = "version", nullable = false)
	private int version;

	@Column(name = "region_code", length = 10)
	private @Nullable String regionCode;

	@Column(name = "region_name", length = 50)
	private @Nullable String regionName;

	@Column(name = "deposit_max")
	private @Nullable Long depositMax;

	@Column(name = "monthly_rent_max")
	private @Nullable Long monthlyRentMax;

	@Column(name = "maintenance_fee_max")
	private @Nullable Long maintenanceFeeMax;

	@JdbcTypeCode(SqlTypes.SMALLINT)
	@Column(name = "birth_year")
	private @Nullable Integer birthYear;

	@Column(name = "residence_code", length = 10)
	private @Nullable String residenceCode;

	@Column(name = "residence_name", length = 50)
	private @Nullable String residenceName;

	@JdbcTypeCode(SqlTypes.SMALLINT)
	@Column(name = "household_size")
	private @Nullable Integer householdSize;

	/** 월 소득(원). */
	@Convert(converter = EncryptedAmountConverter.Income.class)
	@Column(name = "income_enc")
	private @Nullable Long income;

	/** 총자산(원). */
	@Convert(converter = EncryptedAmountConverter.Assets.class)
	@Column(name = "assets_enc")
	private @Nullable Long assets;

	@Column(name = "owns_house")
	private @Nullable Boolean ownsHouse;

	@Column(name = "is_household_head")
	private @Nullable Boolean householdHead;

	@Enumerated(EnumType.STRING)
	@Column(name = "marital_status", length = 10)
	private @Nullable MaritalStatus maritalStatus;

	@Column(name = "car_value")
	private @Nullable Long carValue;

	@LastModifiedDate
	@Column(name = "updated_at", nullable = false)
	private @Nullable Instant updatedAt;

	/** JPA가 객체를 만들 때 사용하는 기본 생성자. */
	protected HousingProfile() {
	}

	/** 비어 있는 프로필을 만든다. 버전은 0이며 처음 저장할 때 {@link #increaseVersion()}으로 1이 된다. */
	public HousingProfile(long memberId) {
		this.memberId = memberId;
	}

	public void increaseVersion() {
		this.version++;
	}

	/** 희망 지역 코드를 바꾼다. 이전 지역의 이름이 남지 않도록 코드가 달라지면 이름을 비운다. */
	public void changeRegionCode(@Nullable String regionCode) {
		if (!Objects.equals(this.regionCode, regionCode)) {
			this.regionName = null;
		}
		this.regionCode = regionCode;
	}

	public void changeRegionName(@Nullable String regionName) {
		this.regionName = regionName;
	}

	/** 현재 거주지 코드를 바꾼다. 이전 거주지의 이름이 남지 않도록 코드가 달라지면 이름을 비운다. */
	public void changeResidenceCode(@Nullable String residenceCode) {
		if (!Objects.equals(this.residenceCode, residenceCode)) {
			this.residenceName = null;
		}
		this.residenceCode = residenceCode;
	}

	public void changeResidenceName(@Nullable String residenceName) {
		this.residenceName = residenceName;
	}

	public void changeDepositMax(@Nullable Long depositMax) {
		this.depositMax = depositMax;
	}

	public void changeMonthlyRentMax(@Nullable Long monthlyRentMax) {
		this.monthlyRentMax = monthlyRentMax;
	}

	public void changeMaintenanceFeeMax(@Nullable Long maintenanceFeeMax) {
		this.maintenanceFeeMax = maintenanceFeeMax;
	}

	public void changeBirthYear(@Nullable Integer birthYear) {
		this.birthYear = birthYear;
	}

	public void changeHouseholdSize(@Nullable Integer householdSize) {
		this.householdSize = householdSize;
	}

	/** 월 소득을 바꾼다. 민감정보 동의는 호출하는 쪽이 먼저 확인한다. */
	public void changeIncome(@Nullable Long income) {
		this.income = income;
	}

	/** 총자산을 바꾼다. 민감정보 동의는 호출하는 쪽이 먼저 확인한다. */
	public void changeAssets(@Nullable Long assets) {
		this.assets = assets;
	}

	public void changeOwnsHouse(@Nullable Boolean ownsHouse) {
		this.ownsHouse = ownsHouse;
	}

	public void changeHouseholdHead(@Nullable Boolean householdHead) {
		this.householdHead = householdHead;
	}

	public void changeMaritalStatus(@Nullable MaritalStatus maritalStatus) {
		this.maritalStatus = maritalStatus;
	}

	public void changeCarValue(@Nullable Long carValue) {
		this.carValue = carValue;
	}

	public boolean hasFinancial() {
		return this.income != null || this.assets != null;
	}

	public long getMemberId() {
		return this.memberId;
	}

	public int getVersion() {
		return this.version;
	}

	public @Nullable String getRegionCode() {
		return this.regionCode;
	}

	public @Nullable String getRegionName() {
		return this.regionName;
	}

	public @Nullable Long getDepositMax() {
		return this.depositMax;
	}

	public @Nullable Long getMonthlyRentMax() {
		return this.monthlyRentMax;
	}

	public @Nullable Long getMaintenanceFeeMax() {
		return this.maintenanceFeeMax;
	}

	public @Nullable Integer getBirthYear() {
		return this.birthYear;
	}

	public @Nullable String getResidenceCode() {
		return this.residenceCode;
	}

	public @Nullable String getResidenceName() {
		return this.residenceName;
	}

	public @Nullable Integer getHouseholdSize() {
		return this.householdSize;
	}

	public @Nullable Long getIncome() {
		return this.income;
	}

	public @Nullable Long getAssets() {
		return this.assets;
	}

	public @Nullable Boolean getOwnsHouse() {
		return this.ownsHouse;
	}

	public @Nullable Boolean getHouseholdHead() {
		return this.householdHead;
	}

	public @Nullable MaritalStatus getMaritalStatus() {
		return this.maritalStatus;
	}

	public @Nullable Long getCarValue() {
		return this.carValue;
	}

}
