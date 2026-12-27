package com.soragae.jipge.domain.conversation.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.soragae.jipge.domain.conversation.dto.ResultPayload;
import com.soragae.jipge.domain.conversation.dto.ResultResponse;
import com.soragae.jipge.domain.conversation.dto.RunCompleteRequest;
import com.soragae.jipge.domain.conversation.dto.RunCompleteRequest.RiskAnalysisPayload;
import com.soragae.jipge.domain.conversation.dto.RunCompleteResponse;
import com.soragae.jipge.domain.conversation.entity.AnalysisResult;
import com.soragae.jipge.domain.conversation.entity.ResultSource;
import com.soragae.jipge.domain.conversation.entity.RiskAnalysis;
import com.soragae.jipge.domain.conversation.repository.AnalysisResultRepository;
import com.soragae.jipge.domain.conversation.repository.RiskAnalysisRepository;
import com.soragae.jipge.domain.member.service.MemberQueryService;
import com.soragae.jipge.global.exception.BusinessException;
import com.soragae.jipge.global.exception.CommonErrorCode;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 탭 실행·위험분석의 결과를 저장하고, 저장된 결과를 조회한다(API 명세 "탭 실행", "Spring 내부 API").
 *
 * <p>탭 실행은 대화와 턴이 없으므로 결과만 저장한다({@code source = TAB}). 위험분석이면 이력 목록용 요약도 같은
 * 트랜잭션으로 저장한다. 같은 보고가 다시 오면(재시도) 이미 저장한 것은 건너뛰고 같은 응답을 준다.
 *
 * <p>M1 범위에서 하지 않는 것: 비회원 결과 저장(#12).
 */
@Service
public class RunService {

	static final String MEMBER_SUBJECT = "MEMBER";

	private static final Logger log = LoggerFactory.getLogger(RunService.class);

	private final AnalysisResultRepository analysisResultRepository;

	private final RiskAnalysisRepository riskAnalysisRepository;

	private final MemberQueryService memberQueryService;

	private final JsonMapper jsonMapper;

	private final Clock clock;

	public RunService(AnalysisResultRepository analysisResultRepository,
			RiskAnalysisRepository riskAnalysisRepository, MemberQueryService memberQueryService,
			JsonMapper jsonMapper, Clock clock) {
		this.analysisResultRepository = analysisResultRepository;
		this.riskAnalysisRepository = riskAnalysisRepository;
		this.memberQueryService = memberQueryService;
		this.jsonMapper = jsonMapper;
		this.clock = clock;
	}

	/**
	 * 실행 완료 보고를 저장한다.
	 *
	 * <p>{@code subject}가 실행을 접수한 사용자인지는 호출하는 쪽이 실행 토큰으로 먼저 확인한다.
	 *
	 * <p>[확인] {@code components[]}는 저장하지 않는다. 카드({@code ui_components})는 대화와 메시지에 딸린 행이라 탭
	 * 실행에는 붙일 곳이 없고, 대화에서 시작한 위험분석({@code conversationId} 있음)의 카드를 어느 메시지·턴에 붙일지는
	 * 명세에 없다. 탭 화면은 결과 조회 API의 {@code output}으로 그린다.
	 *
	 * @throws BusinessException {@link CommonErrorCode#VALIDATION_FAILED}: 회원이 아닌 {@code subject}, 다른 회원의 결과와
	 *         같은 ID, {@code riskAnalysis}가 가리키는 결과가 보고에 없음. {@link CommonErrorCode#NOT_FOUND}: 없는 회원.
	 */
	@Transactional
	public RunCompleteResponse complete(RunCompleteRequest request) {
		long memberId = memberIdOf(request.subject());
		if (!this.memberQueryService.exists(memberId)) {
			throw new BusinessException(CommonErrorCode.NOT_FOUND);
		}
		Instant now = Instant.now(this.clock);
		List<String> resultIds = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		for (ResultPayload result : request.results()) {
			if (!seen.add(result.resultId())) {
				continue;
			}
			resultIds.add(result.resultId());
			AnalysisResult existing = this.analysisResultRepository.findById(result.resultId()).orElse(null);
			if (existing == null) {
				this.analysisResultRepository.save(new AnalysisResult(result.resultId(), memberId, null, null,
						ResultSource.TAB, result.tool(), Objects.requireNonNullElse(result.schemaVersion(), 1),
						this.jsonMapper.writeValueAsString(result.input()),
						this.jsonMapper.writeValueAsString(result.output()), result.stateVersion(),
						result.profileVersion(), Boolean.TRUE.equals(result.isWhatIf()),
						Objects.requireNonNullElse(result.ruleVersion(), TurnService.NOT_APPLICABLE),
						Objects.requireNonNullElse(result.dataVersion(), TurnService.NOT_APPLICABLE), now));
			}
			else if (existing.getMemberId() != memberId) {
				log.warn("Run completion rejected: result id belongs to another member, resultId={}",
						result.resultId());
				throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
			}
		}
		this.analysisResultRepository.flush();
		if (request.riskAnalysis() != null) {
			saveRiskAnalysis(memberId, request.riskAnalysis(), seen, now);
		}
		if (request.components() != null && !request.components().isEmpty()) {
			log.info("Run components not stored: count={}, hasConversation={}", request.components().size(),
					request.conversationId() != null);
		}
		log.info("Run completed: memberId={}, results={}, riskAnalysis={}", memberId, resultIds.size(),
				request.riskAnalysis() != null);
		return new RunCompleteResponse(resultIds);
	}

	/**
	 * 결과 상세를 조회한다. 본인의 결과만 볼 수 있다(NFR-003).
	 *
	 * @throws BusinessException {@link CommonErrorCode#NOT_FOUND}: 없는 결과.
	 *         {@link CommonErrorCode#FORBIDDEN_RESOURCE}: 다른 회원의 결과.
	 */
	@Transactional(readOnly = true)
	public ResultResponse getResult(long memberId, String resultId) {
		AnalysisResult result = this.analysisResultRepository.findById(resultId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));
		if (result.getMemberId() != memberId) {
			throw new BusinessException(CommonErrorCode.FORBIDDEN_RESOURCE);
		}
		return new ResultResponse(result.getId(), result.getTool(), this.jsonMapper.readTree(result.getInput()),
				this.jsonMapper.readTree(result.getOutput()), result.isWhatIf(), result.getStateVersion(),
				result.getRuleVersion(), result.getDataVersion(), result.getCreatedAt());
	}

	/**
	 * FastAPI 작업자가 보고서 질문에 답할 때 읽는 결과 출력({@code analysis_results.output})을 조회한다(API 명세 "Spring
	 * 내부 API"). 이름을 마스킹해 저장한 보고서를 그대로 돌려준다.
	 *
	 * <p>다른 회원의 결과도 없는 결과와 같이 404로 응답한다. 결과 ID가 있는지를 다른 회원 ID로 알아낼 수 없게 한다.
	 *
	 * @throws BusinessException {@link CommonErrorCode#NOT_FOUND}: 없는 결과, 다른 회원의 결과.
	 */
	@Transactional(readOnly = true)
	public JsonNode getOutput(long memberId, String resultId) {
		AnalysisResult result = this.analysisResultRepository.findById(resultId)
			.filter((found) -> found.getMemberId() == memberId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));
		return this.jsonMapper.readTree(result.getOutput());
	}

	private void saveRiskAnalysis(long memberId, RiskAnalysisPayload payload, Set<String> reportedResultIds,
			Instant now) {
		if (!reportedResultIds.contains(payload.resultId())) {
			log.warn("Run completion rejected: riskAnalysis points to a result not in this report");
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
		if (this.riskAnalysisRepository.existsByResultId(payload.resultId())) {
			return;
		}
		this.riskAnalysisRepository.save(new RiskAnalysis(memberId, payload.resultId(), payload.addressMasked(),
				payload.deposit(), payload.issuedDate(), payload.overallLevel(),
				Objects.requireNonNullElse(payload.signalCount(), 0),
				Objects.requireNonNullElse(payload.checkCount(), 0),
				Objects.requireNonNullElse(payload.unknownCount(), 0),
				this.jsonMapper.writeValueAsString(payload.confirmedData()), now));
	}

	private static long memberIdOf(RunCompleteRequest.Subject subject) {
		if (!MEMBER_SUBJECT.equals(subject.type())) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
		try {
			return Long.parseLong(subject.id());
		}
		catch (NumberFormatException ex) {
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
	}

}
