package com.soragae.jipge.domain.conversation.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
import com.soragae.jipge.domain.conversation.dto.TurnAcceptResponse.Subject;
import com.soragae.jipge.domain.conversation.entity.AnalysisResult;
import com.soragae.jipge.domain.conversation.entity.ResultSource;
import com.soragae.jipge.domain.conversation.entity.RiskAnalysis;
import com.soragae.jipge.domain.conversation.repository.AnalysisResultRepository;
import com.soragae.jipge.domain.conversation.repository.RiskAnalysisRepository;
import com.soragae.jipge.domain.conversation.store.GuestConversationStore;
import com.soragae.jipge.domain.guest.GuestErrorCode;
import com.soragae.jipge.domain.guest.GuestSessionService;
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
 * <p>비회원의 결과는 Valkey에 둔다. 위험분석은 회원만 쓴다(NFR-002).
 */
@Service
public class RunService {

	/** 위험분석 결과의 Tool 이름(jipge-ai Tool 명세). */
	private static final String RISK_TOOL = "analyze_risk";

	private static final Logger log = LoggerFactory.getLogger(RunService.class);

	private final AnalysisResultRepository analysisResultRepository;

	private final RiskAnalysisRepository riskAnalysisRepository;

	private final MemberQueryService memberQueryService;

	private final RiskReportCardService riskReportCardService;

	private final GuestSessionService guestSessionService;

	private final GuestConversationStore guestStore;

	private final JsonMapper jsonMapper;

	private final Clock clock;

	public RunService(AnalysisResultRepository analysisResultRepository,
			RiskAnalysisRepository riskAnalysisRepository, MemberQueryService memberQueryService,
			RiskReportCardService riskReportCardService, GuestSessionService guestSessionService,
			GuestConversationStore guestStore, JsonMapper jsonMapper, Clock clock) {
		this.analysisResultRepository = analysisResultRepository;
		this.riskAnalysisRepository = riskAnalysisRepository;
		this.memberQueryService = memberQueryService;
		this.riskReportCardService = riskReportCardService;
		this.guestSessionService = guestSessionService;
		this.guestStore = guestStore;
		this.jsonMapper = jsonMapper;
		this.clock = clock;
	}

	/**
	 * 실행 완료 보고를 저장한다.
	 *
	 * <p>{@code subject}가 실행을 접수한 사용자인지는 호출하는 쪽이 실행 토큰으로 먼저 확인한다.
	 *
	 * <p>카드({@code ui_components})는 대화와 메시지에 딸린 행이라, 대화에서 시작한 위험분석({@code inputComponentId} 있음)의
	 * 결과 카드만 저장한다({@link RiskReportCardService}). 결과는 이때도 대화와 연결하지 않아, 대화를 지워도 위험분석 이력이
	 * 남는다. 탭 화면은 결과 조회 API의 {@code output}으로 그린다.
	 *
	 * @throws BusinessException {@link CommonErrorCode#VALIDATION_FAILED}: 알 수 없는 {@code subject}, 비회원의 위험분석, 다른
	 *         회원의 결과와 같은 ID, {@code riskAnalysis}가 가리키는 결과가 보고에 없음. {@link CommonErrorCode#NOT_FOUND}: 없는 회원.
	 *         {@link GuestErrorCode#GUEST_EXPIRED}: 비회원 세션 만료.
	 */
	@Transactional
	public RunCompleteResponse complete(RunCompleteRequest request) {
		if (Subject.GUEST.equals(request.subject().type())) {
			return completeForGuest(request);
		}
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
				this.analysisResultRepository.save(toEntity(result, memberId, now));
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
			this.riskReportCardService.save(memberId, request.conversationId(), request.inputComponentId(),
					request.components(), seen, now);
		}
		log.info("Run completed: memberId={}, results={}, riskAnalysis={}", memberId, resultIds.size(),
				request.riskAnalysis() != null);
		return new RunCompleteResponse(resultIds);
	}

	/** 비회원의 탭 실행 결과를 Valkey에 저장한다. 비회원 세션과 함께 만료된다. */
	private RunCompleteResponse completeForGuest(RunCompleteRequest request) {
		if (request.riskAnalysis() != null) {
			log.warn("Run completion rejected: risk analysis is for members only");
			throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
		}
		String guestId = this.guestSessionService.require(request.subject().id()).guestId();
		Instant now = Instant.now(this.clock);
		Map<String, AnalysisResult> results = new LinkedHashMap<>();
		request.results().forEach((result) -> results.putIfAbsent(result.resultId(), toEntity(result, 0, now)));
		this.guestStore.saveResults(guestId, List.copyOf(results.values()));
		log.info("Guest run completed: results={}", results.size());
		return new RunCompleteResponse(List.copyOf(results.keySet()));
	}

	/** @param memberId 결과의 주인. 비회원은 아직 회원이 아니므로 0이다. */
	private AnalysisResult toEntity(ResultPayload result, long memberId, Instant now) {
		return new AnalysisResult(result.resultId(), memberId, null, null, ResultSource.TAB, result.tool(),
				Objects.requireNonNullElse(result.schemaVersion(), 1),
				this.jsonMapper.writeValueAsString(result.input()), this.jsonMapper.writeValueAsString(result.output()),
				result.stateVersion(), result.profileVersion(), Boolean.TRUE.equals(result.isWhatIf()),
				Objects.requireNonNullElse(result.ruleVersion(), TurnProcessor.NOT_APPLICABLE),
				Objects.requireNonNullElse(result.dataVersion(), TurnProcessor.NOT_APPLICABLE), now);
	}

	/**
	 * 비회원의 결과 상세를 조회한다.
	 *
	 * @throws BusinessException {@link GuestErrorCode#GUEST_EXPIRED}: 세션 만료. {@link CommonErrorCode#NOT_FOUND}: 없거나 이
	 *         비회원의 결과가 아님.
	 */
	public ResultResponse getGuestResult(String guestId, String resultId) {
		this.guestSessionService.require(guestId);
		return toResponse(this.guestStore.findResult(guestId, resultId)
			.orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND)));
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
		return toResponse(result);
	}

	private ResultResponse toResponse(AnalysisResult result) {
		return new ResultResponse(result.getId(), result.getTool(), this.jsonMapper.readTree(result.getInput()),
				this.jsonMapper.readTree(result.getOutput()), result.isWhatIf(), result.getStateVersion(),
				result.getRuleVersion(), result.getDataVersion(), result.getCreatedAt());
	}

	/**
	 * FastAPI 작업자가 보고서 질문에 답할 때 읽는 결과 출력({@code analysis_results.output})을 조회한다(API 명세 "Spring
	 * 내부 API"). 이름을 마스킹해 저장한 보고서를 그대로 돌려준다.
	 *
	 * <p>위험분석 보고서만 조회할 수 있다. 다른 Tool의 결과에는 이 경로로 읽을 일이 없는 판정 입력·근거가 담긴다.
	 *
	 * <p>다른 회원의 결과도 없는 결과와 같이 404로 응답한다. 결과 ID가 있는지를 다른 회원 ID로 알아낼 수 없게 한다.
	 *
	 * @throws BusinessException {@link CommonErrorCode#NOT_FOUND}: 없는 결과, 다른 회원의 결과, 위험분석이 아닌 결과.
	 */
	@Transactional(readOnly = true)
	public JsonNode getOutput(long memberId, String resultId) {
		AnalysisResult result = this.analysisResultRepository.findById(resultId)
			.filter((found) -> found.getMemberId() == memberId && RISK_TOOL.equals(found.getTool()))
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
		if (!Subject.MEMBER.equals(subject.type())) {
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
