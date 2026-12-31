package com.soragae.jipge.domain.conversation.service;

import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.soragae.jipge.domain.conversation.dto.RiskAnalysisDetailResponse;
import com.soragae.jipge.domain.conversation.dto.RiskAnalysisListResponse;
import com.soragae.jipge.domain.conversation.entity.AnalysisResult;
import com.soragae.jipge.domain.conversation.entity.RiskAnalysis;
import com.soragae.jipge.domain.conversation.repository.AnalysisResultRepository;
import com.soragae.jipge.domain.conversation.repository.RiskAnalysisRepository;
import com.soragae.jipge.domain.conversation.support.RiskAnalysisCursor;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

import tools.jackson.databind.json.JsonMapper;

/**
 * 위험분석 이력 조회(REQ-046). 이력은 실행 완료 보고({@link RunService#complete})가 만든다.
 *
 * <p>대화를 지워도 이력은 남으므로 대화 상태를 보지 않는다. 마스킹은 저장하기 전에 끝나 있어 저장된 값을 그대로 준다.
 */
@Service
public class RiskAnalysisService {

	/** 이력 목록의 기본 개수(API 명세 "마이페이지": {@code size=20}) */
	public static final int DEFAULT_LIST_SIZE = 20;

	/** 이력 목록을 한 번에 읽는 상한 */
	public static final int MAX_LIST_SIZE = 100;

	/** 상세에 함께 주는 안내(API 명세 "마이페이지", D-19) */
	private static final String NOTICE = "원본 서류는 보관하지 않습니다";

	private final RiskAnalysisRepository riskAnalysisRepository;

	private final AnalysisResultRepository analysisResultRepository;

	private final JsonMapper jsonMapper;

	public RiskAnalysisService(RiskAnalysisRepository riskAnalysisRepository,
			AnalysisResultRepository analysisResultRepository, JsonMapper jsonMapper) {
		this.riskAnalysisRepository = riskAnalysisRepository;
		this.analysisResultRepository = analysisResultRepository;
		this.jsonMapper = jsonMapper;
	}

	/**
	 * 회원의 이력을 최근에 분석한 순으로 조회한다.
	 *
	 * @param cursor 앞 쪽 응답의 {@code nextCursor}. {@code null}이면 첫 쪽이다.
	 * @param size 읽을 개수(1~{@value #MAX_LIST_SIZE})
	 * @throws BusinessException {@link CommonErrorCode#VALIDATION_FAILED}: 서버가 준 값이 아닌 {@code cursor}.
	 */
	@Transactional(readOnly = true)
	public RiskAnalysisListResponse list(long memberId, @Nullable String cursor, int size) {
		// 한 개 더 읽어 다음 쪽이 있는지 확인한다.
		PageRequest page = PageRequest.ofSize(size + 1);
		List<RiskAnalysis> found;
		if (cursor == null) {
			found = this.riskAnalysisRepository.findByMemberIdOrderByCreatedAtDescIdDesc(memberId, page);
		}
		else {
			RiskAnalysisCursor after = RiskAnalysisCursor.decode(cursor);
			found = this.riskAnalysisRepository.findPageAfter(memberId, after.createdAt(), after.id(), page);
		}
		boolean hasNext = found.size() > size;
		List<RiskAnalysis> analyses = hasNext ? found.subList(0, size) : found;
		String nextCursor = null;
		if (hasNext) {
			RiskAnalysis last = analyses.get(analyses.size() - 1);
			nextCursor = new RiskAnalysisCursor(last.getCreatedAt(), idOf(last)).encode();
		}
		return new RiskAnalysisListResponse(analyses.stream()
			.map((analysis) -> new RiskAnalysisListResponse.Item(idOf(analysis), analysis.getResultId(),
					analysis.getAddressMasked(), analysis.getDeposit(), analysis.getIssuedDate(),
					analysis.getOverallLevel(), analysis.getCreatedAt()))
			.toList(), nextCursor);
	}

	/**
	 * 이력 하나를 확인한 추출값, 보고서와 함께 조회한다. 본인의 이력만 볼 수 있다(NFR-003).
	 *
	 * @throws BusinessException {@link CommonErrorCode#NOT_FOUND}: 없는 이력.
	 *         {@link CommonErrorCode#FORBIDDEN_RESOURCE}: 다른 회원의 이력.
	 */
	@Transactional(readOnly = true)
	public RiskAnalysisDetailResponse get(long memberId, long id) {
		RiskAnalysis analysis = this.riskAnalysisRepository.findById(id)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));
		if (analysis.getMemberId() != memberId) {
			throw new BusinessException(CommonErrorCode.FORBIDDEN_RESOURCE);
		}
		// result_id는 외래 키라 결과가 항상 있다.
		AnalysisResult result = this.analysisResultRepository.findById(analysis.getResultId()).orElseThrow();
		return new RiskAnalysisDetailResponse(id, analysis.getAddressMasked(), analysis.getDeposit(),
				analysis.getIssuedDate(), analysis.getOverallLevel(),
				new RiskAnalysisDetailResponse.Counts(analysis.getSignalCount(), analysis.getCheckCount(),
						analysis.getUnknownCount()),
				this.jsonMapper.readTree(analysis.getConfirmedData()), this.jsonMapper.readTree(result.getOutput()),
				NOTICE);
	}

	/** DB에서 읽은 이력은 ID가 항상 있다. */
	private static long idOf(RiskAnalysis analysis) {
		return Objects.requireNonNull(analysis.getId());
	}

}
