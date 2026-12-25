package net.dstone.ai.api.service;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import net.dstone.ai.api.dto.ApprovalGate;
import net.dstone.ai.api.dto.RouteOutcome;
import net.dstone.ai.common.consts.Constants;
import net.dstone.ai.common.consts.StepType;
import net.dstone.ai.common.definition.workflow.WorkFlowDefinition;
import net.dstone.ai.common.definition.workflow.step.AgentStepDefinition;
import net.dstone.ai.common.definition.workflow.step.ApprovalStepDefinition;
import net.dstone.ai.common.definition.workflow.step.RouterStepDefinition;
import net.dstone.ai.common.definition.workflow.step.StepDefinition;
import net.dstone.ai.common.definition.workflow.step.StepLimit;
import net.dstone.ai.common.definition.workflow.step.SupervisorStepDefinition;
import net.dstone.ai.runtime.workflow.execution.StepHistoryEntry;
import net.dstone.ai.runtime.workflow.execution.WorkFlowExecutionStore;
import net.dstone.common.annotation.NoAspectLog;
import net.dstone.common.biz.BaseService;

/**
 * <pre>
 * 승인 화면이 "이 결정을 고르면 어떻게 되는지"와 "지금 몇 번째 승인인지"를 보여 줄 수 있게 계산합니다.
 * Workflow 정의(그래프)만 보고 계산하므로 어느 Workflow든 똑같이 씁니다. 정의 파일에 따로 적는 것은 없습니다.
 *
 * - routeOutcomes: 결정마다 다음에 만나는 승인, 그 사이에 일할 수 있는 AI step, 지난 실행에서 걸린 시간
 * - approvalMap:   승인 step을 정의 순서대로 늘어놓고, 이 실행에서 몇 번 결정했는지 표시
 *
 * 그래프는 성공 길만 따라갑니다(next, next가 없으면 목록상 다음 step, routes가 있으면 모두, 횟수 한도의 over).
 * 실패 길(onFailure)은 따라가지 않습니다. 사람이 결정을 고를 때 기대하는 길이 아니기 때문입니다.
 *
 * 한 결정 뒤에 닿을 수 있는 승인이 여럿이면(예: 재개발 뒤 "개발완료 승인"과 "코드 수정 없음 승인") 이렇게 고릅니다.
 *   1. 지금 승인에 다시 닿을 수 있으면 지금 승인(다시 작업한 뒤 돌아옴). 예외 길(수정 없음 등)보다 이것이 보통의 흐름입니다
 *   2. 아니면 지난 실행에서 그 결정 뒤 실제로 가장 자주 간 승인
 *   3. 기록이 없으면 가장 가까운 승인
 * AI가 할 일은 고른 승인에 닿는 성공 길 모두의 AI step을 담습니다. 가장 짧은 길만 보면 조건에 따라 건너뛰는 갈림길로
 * 오래 걸리는 step이 빠지기 때문입니다. 가장 짧은 길보다 많으면 일부만 돌 수 있다고(partial) 알립니다.
 * 실패 길(onFailure)의 step은 여전히 담지 않습니다.
 * </pre>
 */
@Service
public class ApprovalOutlookService extends BaseService {

	/** 보통 걸리는 시간을 계산할 때 읽는 최근 실행 수 */
	private static final int HISTORY_RUNS = 50;
	/** 보통 걸리는 시간을 보여 주려면 필요한 최소 기록 수 */
	private static final int MIN_SAMPLES = 2;
	/** 계산해 둔 시간을 다시 쓰는 기간(밀리초) */
	private static final long CACHE_MILLIS = 5L * 60L * 1000L;
	/** 오래 걸린 편의 시간은 중앙값의 이 배수 이상이고 */
	private static final int LONG_RATIO = 2;
	/** 차이가 이만큼(분) 이상일 때만 따로 알립니다 */
	private static final int LONG_GAP_MINUTES = 3;

	@Autowired
	private WorkFlowExecutionStore executionStore;

	/** Workflow id → 지난 기록에서 계산해 둔 값 */
	private final Map<String, CachedMinutes> minutesCache = new ConcurrentHashMap<String, CachedMinutes>();

	/** 첫 승인을 셀 때 쓰는 결정 키(실행 시작) */
	private static final String START_KEY = "\u0000start";

	/**
	 * 승인 step의 결정마다 흐름이 어떻게 가는지 계산합니다.
	 *
	 * @param workflow Workflow 정의입니다.
	 * @param approval 결정을 기다리는 승인 step입니다.
	 * @return 결정 이름 → 흐름(정의 순서)
	 */
	@NoAspectLog
	public Map<String, RouteOutcome> routeOutcomes(WorkFlowDefinition workflow, ApprovalStepDefinition approval) {
		Map<String, RouteOutcome> outcomes = new LinkedHashMap<String, RouteOutcome>();
		CachedMinutes past = this.past(workflow.id());
		int currentIndex = this.indexOf(workflow, approval.id());
		for (Map.Entry<String, String> route : approval.decisionRoutes().entrySet()) {
			String key = minutesKey(approval.id(), route.getKey());
			outcomes.put(route.getKey(), this.outcomeOf(workflow, approval.id(), currentIndex, route.getValue(), past.minutes.get(key), past.longMinutes.get(key), past.nextCounts.get(key)));
		}
		return outcomes;
	}

	/**
	 * 승인 지도를 만듭니다. 승인 step을 정의 순서대로 담고, 이 실행에서 몇 번 결정했는지 셉니다.
	 *
	 * @param workflow      Workflow 정의입니다.
	 * @param history       이 실행의 step 기록입니다.
	 * @param currentStepId 지금 기다리는 승인 step id입니다(승인 대기가 아니면 null).
	 */
	public List<ApprovalGate> approvalMap(WorkFlowDefinition workflow, List<StepHistoryEntry> history, String currentStepId) {
		Map<String, Integer> rounds = new HashMap<String, Integer>();
		if (history != null) {
			for (StepHistoryEntry entry : history) {
				if (entry.stepType() == StepType.APPROVAL) {
					Integer count = rounds.get(entry.stepId());
					rounds.put(entry.stepId(), Integer.valueOf(count == null ? 1 : count.intValue() + 1));
				}
			}
		}
		Set<String> mainPath = this.mainPathApprovals(workflow, this.past(workflow.id()));
		List<ApprovalGate> gates = new ArrayList<ApprovalGate>();
		for (StepDefinition step : workflow.steps()) {
			if (step instanceof ApprovalStepDefinition) {
				Integer count = rounds.get(step.id());
				gates.add(new ApprovalGate(step.id(), step.name(), !mainPath.contains(step.id()), count == null ? 0 : count.intValue(), step.id().equals(currentStepId)));
			}
		}
		return gates;
	}

	/** 결정 하나의 흐름을 계산합니다. */
	private RouteOutcome outcomeOf(WorkFlowDefinition workflow, String approvalId, int currentIndex, String target, Integer typical, Integer longer, Map<String, Integer> seen) {
		if (Constants.WorkFlow.END_SENTINEL.equals(target)) {
			return new RouteOutcome("END", target, null, null, List.of(), false, null, null);
		}
		if (Constants.WorkFlow.FAIL_SENTINEL.equals(target)) {
			return new RouteOutcome("FAIL", target, null, null, List.of(), false, null, null);
		}
		if (Constants.WorkFlow.STOP_SENTINEL.equals(target)) {
			return new RouteOutcome("STOP", target, null, null, List.of(), false, null, null);
		}
		Walk walk = this.walk(workflow, target);
		String nextId = this.pickApproval(walk, approvalId, seen);
		StepDefinition next = nextId == null ? null : workflow.steps().get(this.indexOf(workflow, nextId));
		List<String> aiSteps = nextId == null ? walk.aiSteps : this.aiStepsToward(workflow, walk, nextId);
		boolean partial = nextId != null && aiSteps.size() > this.aiStepsTo(workflow, walk, nextId).size();
		String kind;
		if (next == null) {
			kind = this.indexOf(workflow, target) >= 0 && this.indexOf(workflow, target) < currentIndex ? "BACK" : "FORWARD";
		} else if (next.id().equals(approvalId)) {
			kind = "LOOP";
		} else {
			kind = this.indexOf(workflow, next.id()) < currentIndex ? "BACK" : "FORWARD";
		}
		return new RouteOutcome(kind, target, next == null ? null : next.id(), next == null ? null : next.name(), aiSteps, partial, typical, longer);
	}

	/**
	 * 닿을 수 있는 승인 가운데 하나를 고릅니다. 지금 승인에 다시 닿으면 지금 승인, 아니면 지난 기록에서 가장 자주 간 곳, 없으면 가장 가까운 곳입니다.
	 *
	 * @param walk    결정 뒤 그래프를 따라간 결과
	 * @param current 지금 승인 step id(처음 승인을 고를 때는 null)
	 * @param seen    지난 기록: 다음에 간 승인 id → 횟수(없으면 null)
	 */
	private String pickApproval(Walk walk, String current, Map<String, Integer> seen) {
		if (walk.approvals.isEmpty()) {
			return null;
		}
		if (current != null && walk.approvals.contains(current)) {
			return current;
		}
		String best = null;
		int bestCount = 0;
		if (seen != null) {
			for (String approval : walk.approvals) {
				Integer count = seen.get(approval);
				if (count != null && count.intValue() > bestCount) {
					best = approval;
					bestCount = count.intValue();
				}
			}
		}
		return best != null ? best : walk.approvals.get(0);
	}

	/** 고른 승인까지 가는 가장 짧은 길 위의 AI step 이름(앞에서부터) */
	private List<String> aiStepsTo(WorkFlowDefinition workflow, Walk walk, String approvalId) {
		List<String> path = new ArrayList<String>();
		String at = walk.parents.get(approvalId);
		while (at != null) {
			path.add(0, at);
			at = walk.parents.get(at);
		}
		List<String> names = new ArrayList<String>();
		for (String id : path) {
			int index = this.indexOf(workflow, id);
			StepDefinition step = index < 0 ? null : workflow.steps().get(index);
			if (step != null && isAiStep(step) && step.name() != null && !names.contains(step.name())) {
				names.add(step.name());
			}
		}
		return names;
	}

	/** 고른 승인에 닿을 수 있는 AI step 이름 전부(결정에서 가까운 순서) */
	private List<String> aiStepsToward(WorkFlowDefinition workflow, Walk walk, String approvalId) {
		Set<String> reaching = new HashSet<String>();
		Deque<String> queue = new ArrayDeque<String>();
		queue.add(approvalId);
		while (!queue.isEmpty()) {
			List<String> previous = walk.previous.get(queue.poll());
			if (previous != null) {
				for (String id : previous) {
					if (reaching.add(id)) {
						queue.add(id);
					}
				}
			}
		}
		List<String> names = new ArrayList<String>();
		for (String id : walk.aiStepIds) {
			String name = workflow.steps().get(this.indexOf(workflow, id)).name();
			if (reaching.contains(id) && !names.contains(name)) {
				names.add(name);
			}
		}
		return names;
	}

	/**
	 * start부터 성공 길을 넓이 우선으로 따라갑니다. 승인 step을 만나면 그 너머로는 가지 않습니다.
	 * 닿은 승인(가까운 순), 지난 AI step 이름, 가장 짧은 길을 되짚을 부모 표를 돌려줍니다.
	 */
	private Walk walk(WorkFlowDefinition workflow, String start) {
		Walk walk = new Walk();
		Deque<String> queue = new ArrayDeque<String>();
		Set<String> seen = new HashSet<String>();
		queue.add(start);
		seen.add(start);
		while (!queue.isEmpty()) {
			String id = queue.poll();
			int index = this.indexOf(workflow, id);
			if (index < 0) {
				continue;
			}
			StepDefinition step = workflow.steps().get(index);
			if (step instanceof ApprovalStepDefinition) {
				walk.approvals.add(step.id());
				continue;
			}
			if (isAiStep(step) && step.name() != null) {
				walk.aiStepIds.add(step.id());
				if (!walk.aiSteps.contains(step.name())) {
					walk.aiSteps.add(step.name());
				}
			}
			for (String next : this.successors(workflow, step, index, true)) {
				if (next == null) {
					continue;
				}
				List<String> previous = walk.previous.get(next);
				if (previous == null) {
					previous = new ArrayList<String>();
					walk.previous.put(next, previous);
				}
				previous.add(id);
				if (seen.add(next)) {
					walk.parents.put(next, id);
					queue.add(next);
				}
			}
		}
		return walk;
	}

	/**
	 * 기본 길에서 만나는 승인 step을 모읍니다. 첫 step에서 첫 승인을 고르고, 승인마다 첫 번째 결정(보통 승인)으로 다음 승인을 고르며 이어 갑니다.
	 * 고르는 방법은 결정 카드와 같습니다(지난 기록에서 가장 자주 간 곳 → 가장 가까운 곳).
	 */
	private Set<String> mainPathApprovals(WorkFlowDefinition workflow, CachedMinutes past) {
		Set<String> approvals = new HashSet<String>();
		if (workflow.steps() == null || workflow.steps().isEmpty()) {
			return approvals;
		}
		String next = this.pickApproval(this.walk(workflow, workflow.steps().get(0).id()), null, past.nextCounts.get(START_KEY));
		while (next != null && approvals.add(next)) {
			StepDefinition step = workflow.steps().get(this.indexOf(workflow, next));
			Map<String, String> routes = ((ApprovalStepDefinition) step).decisionRoutes();
			if (routes.isEmpty()) {
				break;
			}
			Map.Entry<String, String> first = routes.entrySet().iterator().next();
			next = this.pickApproval(this.walk(workflow, first.getValue()), null, past.nextCounts.get(minutesKey(next, first.getKey())));
		}
		return approvals;
	}

	/** 그래프를 따라간 결과 */
	private static final class Walk {
		private final List<String> approvals = new ArrayList<String>();
		private final List<String> aiSteps = new ArrayList<String>();
		private final Map<String, String> parents = new HashMap<String, String>();
		/** 만난 AI step id(가까운 순) */
		private final List<String> aiStepIds = new ArrayList<String>();
		/** step id → 그 step으로 오는 step id들 */
		private final Map<String, List<String>> previous = new HashMap<String, List<String>>();
	}

	/** step이 성공했을 때 갈 수 있는 곳들입니다(routes 모두, 없으면 next 또는 목록상 다음, 횟수 한도의 over). */
	private List<String> successors(WorkFlowDefinition workflow, StepDefinition step, int index, boolean withLimit) {
		List<String> next = new ArrayList<String>();
		StepLimit limit = StepDefinition.limitOf(step);
		if (withLimit && limit != null && limit.over() != null) {
			next.add(limit.over());
		}
		Map<String, String> routes = StepDefinition.routesOf(step);
		if (routes != null) {
			next.addAll(routes.values());
			return next;
		}
		String to = StepDefinition.nextOf(step);
		if (to == null && index + 1 < workflow.steps().size()) {
			to = workflow.steps().get(index + 1).id();
		}
		if (to != null) {
			next.add(to);
		}
		return next;
	}

	/** LLM이 일하는 step인지(AGENT, SUPERVISOR, ROUTER) */
	private static boolean isAiStep(StepDefinition step) {
		return step instanceof AgentStepDefinition || step instanceof SupervisorStepDefinition || step instanceof RouterStepDefinition;
	}

	private int indexOf(WorkFlowDefinition workflow, String stepId) {
		if (stepId == null || workflow.steps() == null) {
			return -1;
		}
		for (int i = 0; i < workflow.steps().size(); i++) {
			if (workflow.steps().get(i).id().equals(stepId)) {
				return i;
			}
		}
		return -1;
	}

	private static String minutesKey(String approvalId, String route) {
		return approvalId + "\u0000" + route;
	}

	/**
	 * <pre>
	 * 지난 실행 기록에서 결정마다 계산한 값입니다. 5분 동안은 계산해 둔 값을 씁니다.
	 * - longMinutes: 같은 표본의 90번째 백분위(분). 중앙값과 크게 다를 때만 담습니다.
	 * - minutes:    다음 승인까지 걸린 시간(분)의 중앙값. 결정 뒤 첫 step이 시작한 때부터 다음 승인 기록 바로 앞 step이 끝난 때까지
	 *               (사람이 기다린 시간은 빠집니다). 다음 승인 없이 끝난 실행은 세지 않습니다.
	 * - nextCounts: 그 결정 뒤 실제로 간 승인과 횟수. 실행을 시작해 처음 간 승인은 START_KEY로 셉니다.
	 * </pre>
	 */
	private CachedMinutes past(String workflowId) {
		CachedMinutes cached = this.minutesCache.get(workflowId);
		long now = System.currentTimeMillis();
		if (cached != null && now - cached.at < CACHE_MILLIS) {
			return cached;
		}
		CachedMinutes computed = new CachedMinutes(now, new HashMap<String, Integer>(), new HashMap<String, Integer>(), new HashMap<String, Map<String, Integer>>());
		try {
			computed = this.compute(now, this.executionStore.findRouteHistory(workflowId, HISTORY_RUNS));
		} catch (RuntimeException e) {
			// 지난 기록은 덤입니다. 계산하지 못해도 승인 화면은 열려야 합니다.
			this.info("결정별 지난 기록을 계산하지 못했습니다(" + workflowId + "): " + e.getMessage());
		}
		this.minutesCache.put(workflowId, computed);
		return computed;
	}

	/** 실행별로 묶인 기록 행에서 결정별 시간(분)의 중앙값과 다음에 간 승인을 계산합니다. */
	private CachedMinutes compute(long now, List<Map<String, Object>> rows) {
		Map<String, List<Long>> samples = new HashMap<String, List<Long>>();
		Map<String, Map<String, Integer>> nextCounts = new HashMap<String, Map<String, Integer>>();
		List<Map<String, Object>> run = new ArrayList<Map<String, Object>>();
		String runId = null;
		for (Map<String, Object> row : rows) {
			String id = String.valueOf(row.get("executionId"));
			if (runId != null && !runId.equals(id)) {
				collectSamples(run, samples, nextCounts);
				run = new ArrayList<Map<String, Object>>();
			}
			runId = id;
			run.add(row);
		}
		collectSamples(run, samples, nextCounts);
		Map<String, Integer> minutes = new HashMap<String, Integer>();
		Map<String, Integer> longMinutes = new HashMap<String, Integer>();
		for (Map.Entry<String, List<Long>> sample : samples.entrySet()) {
			List<Long> values = sample.getValue();
			if (values.size() < MIN_SAMPLES) {
				continue;
			}
			Collections.sort(values);
			int median = toMinutes(values.get(values.size() / 2).longValue());
			int longer = toMinutes(values.get((int) Math.ceil(0.9 * (values.size() - 1))).longValue());
			minutes.put(sample.getKey(), Integer.valueOf(median));
			if (longer >= median * LONG_RATIO && longer - median >= LONG_GAP_MINUTES) {
				longMinutes.put(sample.getKey(), Integer.valueOf(longer));
			}
		}
		return new CachedMinutes(now, minutes, longMinutes, nextCounts);
	}

	private static int toMinutes(long millis) {
		return (int) Math.max(1L, Math.round(millis / 60000.0));
	}

	/** 실행 하나의 기록에서 "결정 → 다음 승인" 구간을 찾아 걸린 시간과 다음 승인을 담습니다. */
	private static void collectSamples(List<Map<String, Object>> run, Map<String, List<Long>> samples, Map<String, Map<String, Integer>> nextCounts) {
		for (int i = 0; i < run.size(); i++) {
			if (isApprovalRow(run.get(i))) {
				// 실행을 시작해 처음 간 승인
				count(nextCounts, START_KEY, String.valueOf(run.get(i).get("stepId")));
				break;
			}
		}
		for (int i = 0; i < run.size(); i++) {
			Map<String, Object> row = run.get(i);
			Object from = row.get("arrivedFrom");
			Object via = row.get("arrivedVia");
			if (from == null || via == null || !isApprovalRowBefore(run, i, String.valueOf(from))) {
				continue;
			}
			String key = minutesKey(String.valueOf(from), String.valueOf(via));
			Instant end = null;
			for (int j = i; j < run.size(); j++) {
				if (isApprovalRow(run.get(j))) {
					count(nextCounts, key, String.valueOf(run.get(j).get("stepId")));
					end = j > i ? instantOf(run.get(j - 1).get("executedAt")) : null;
					break;
				}
			}
			Instant first = instantOf(row.get("executedAt"));
			if (end == null || first == null) {
				continue;
			}
			long duration = row.get("durationMs") instanceof Number number ? number.longValue() : 0L;
			long millis = end.toEpochMilli() - (first.toEpochMilli() - duration);
			if (millis > 0) {
				List<Long> list = samples.get(key);
				if (list == null) {
					list = new ArrayList<Long>();
					samples.put(key, list);
				}
				list.add(Long.valueOf(millis));
			}
		}
	}

	private static boolean isApprovalRow(Map<String, Object> row) {
		return "APPROVAL".equals(String.valueOf(row.get("stepType")));
	}

	private static void count(Map<String, Map<String, Integer>> counts, String key, String value) {
		Map<String, Integer> map = counts.get(key);
		if (map == null) {
			map = new HashMap<String, Integer>();
			counts.put(key, map);
		}
		Integer before = map.get(value);
		map.put(value, Integer.valueOf(before == null ? 1 : before.intValue() + 1));
	}

	/** i번째 행 바로 앞 행이 fromStep의 승인 기록인지(결정을 내린 직후 첫 step인지) */
	private static boolean isApprovalRowBefore(List<Map<String, Object>> run, int i, String fromStep) {
		if (i == 0) {
			return false;
		}
		Map<String, Object> before = run.get(i - 1);
		return "APPROVAL".equals(String.valueOf(before.get("stepType"))) && fromStep.equals(String.valueOf(before.get("stepId")));
	}

	private static Instant instantOf(Object value) {
		if (value instanceof Date date) {
			return date.toInstant();
		}
		if (value instanceof OffsetDateTime time) {
			return time.toInstant();
		}
		if (value instanceof Instant instant) {
			return instant;
		}
		return null;
	}

	/** 지난 기록에서 계산해 둔 값과 계산한 때 */
	private static final class CachedMinutes {
		private final long at;
		private final Map<String, Integer> minutes;
		private final Map<String, Integer> longMinutes;
		private final Map<String, Map<String, Integer>> nextCounts;

		private CachedMinutes(long at, Map<String, Integer> minutes, Map<String, Integer> longMinutes, Map<String, Map<String, Integer>> nextCounts) {
			this.at = at;
			this.minutes = minutes;
			this.longMinutes = longMinutes;
			this.nextCounts = nextCounts;
		}
	}

}
