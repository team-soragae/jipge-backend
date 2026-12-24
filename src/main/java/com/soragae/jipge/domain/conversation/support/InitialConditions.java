package com.soragae.jipge.domain.conversation.support;

import java.util.regex.Pattern;

import com.soragae.jipge.domain.member.dto.HousingProfileSnapshot;
import com.soragae.jipge.domain.member.entity.MaritalStatus;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * 주거 프로필로 새 대화의 초기 조건({@code state.conditions})을 채운다(REQ-015, 상태 설계서 2절).
 *
 * <p>경로와 의미는 상태 설계서 3.1절(희망 지역, 예산)과 jipge-ai의 지원정책 판정 명세 4절(가구, 소득, 자산, 혼인 상태)을
 * 따른다. 입력하지 않은 항목은 넣지 않는다. 없는 값은 "모름"이므로 0이나 {@code false}로 채우면 안 된다.
 *
 * <p>프로필 값만으로 조건의 의미를 정확히 채울 수 없는 항목은 넣지 않는다. 틀린 값으로 판정하는 것보다 다시 묻는 편이
 * 안전하고, FastAPI는 턴 접수 응답의 {@code profile}로 원래 값을 받는다.
 *
 * <ul>
 *   <li>희망 지역이 시군구 코드(5자리)가 아닌 경우: 프로필에는 법정동 코드도 저장할 수 있지만 조건은 시군구 코드
 *       ({@code region.sigunguCodes})다.</li>
 *   <li>출생연도: 조건은 생년월일({@code person.birthDate})이다.</li>
 *   <li>총자산: 조건은 자동차를 빼고 부채를 빼지 않은 일반재산({@code asset.generalKrw})이다.</li>
 *   <li>혼인 상태 {@link MaritalStatus#SINGLE}: 조건은 미혼과 이혼·사별을 구분한다.</li>
 *   <li>현재 거주지: 조건은 임차 주택의 위치({@code lease.sigunguCode})다.</li>
 *   <li>세대주 여부: 정해진 조건 경로가 없다.</li>
 * </ul>
 */
public final class InitialConditions {

	private static final Pattern SIGUNGU_CODE = Pattern.compile("[0-9]{5}");

	private InitialConditions() {
	}

	public static ObjectNode from(HousingProfileSnapshot profile) {
		ObjectNode conditions = JsonNodeFactory.instance.objectNode();
		if (profile.regionCode() != null && SIGUNGU_CODE.matcher(profile.regionCode()).matches()) {
			conditions.putObject("region").putArray("sigunguCodes").add(profile.regionCode());
		}
		if (profile.depositMax() != null) {
			group(conditions, "budget").put("depositMaxKrw", profile.depositMax());
		}
		if (profile.monthlyRentMax() != null) {
			group(conditions, "budget").put("monthlyRentMaxKrw", profile.monthlyRentMax());
		}
		if (profile.maintenanceFeeMax() != null) {
			group(conditions, "budget").put("maintenanceFeeMaxKrw", profile.maintenanceFeeMax());
		}
		if (profile.householdSize() != null) {
			group(conditions, "household").put("size", profile.householdSize());
		}
		if (profile.income() != null) {
			group(conditions, "income").put("householdMonthlyKrw", profile.income());
		}
		if (profile.ownsHouse() != null) {
			group(conditions, "asset").put("ownsHome", profile.ownsHouse());
		}
		if (profile.carValue() != null) {
			group(conditions, "asset").put("carValueKrw", profile.carValue());
		}
		if (profile.maritalStatus() == MaritalStatus.MARRIED) {
			group(conditions, "person").put("maritalStatus", "MARRIED");
		}
		return conditions;
	}

	/** 조건 묶음을 찾고, 없으면 만든다. */
	private static ObjectNode group(ObjectNode conditions, String name) {
		JsonNode group = conditions.get(name);
		return (group instanceof ObjectNode existing) ? existing : conditions.putObject(name);
	}

}
