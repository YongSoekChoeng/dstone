package net.dstone.ai.runtime.metrics;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import net.dstone.ai.runtime.tool.StepRef;
import net.dstone.ai.runtime.workflow.StepEndListener;
import net.dstone.common.core.BaseObject;
import net.dstone.common.utils.LogUtil;

/**
 * <pre>
 * 실행 지표를 모으는 곳입니다. (실행, step, Agent) 칸마다 LLM 회차, 토큰, Tool 요청 수, 가드가 막은 횟수, 걸린 시간을 메모리에 더해 두었다가
 * step이 끝나면 DB(AI_WORKFLOW_EXECUTION_METRIC)에 더해 쓰고 메모리에서 지웁니다.
 *
 * 칸은 스레드가 아니라 (실행 id, step id, Agent id)로 정하므로, 다른 스레드에서 도는 백그라운드 Sub Agent의 값도 같은 곳에 모입니다.
 * 같은 step을 또 돌면(재시도, 되감기, 반복) 칸이 새로 생겨 DB에서 더해집니다.
 *
 * 엔진이 죽으면 아직 step이 끝나지 않아 쓰지 못한 회차는 잃습니다. 재현 실행(replay-)과 실행 밖 호출(채팅 등, step이 없음)은 모으지 않습니다.
 * 지표를 쓰다 실패해도 실행을 막지 않고 경고만 남깁니다.
 * </pre>
 */
@Component
public class ExecutionMetrics extends BaseObject implements StepEndListener {

	/** 한 칸의 값입니다. 숫자는 이 객체로 잠그고 더합니다. */
	public static final class Cell {
		public final String executionId;
		public final String stepId;
		public final String agentId;
		public String model;
		public int calls;
		public int rounds;
		public long promptTokens;
		public long completionTokens;
		public int toolCalls;
		public int guardHits;
		/** 라운드 시간의 합. 라운드는 LLM 호출 하나라서 Tool 실행 시간은 들어 있지 않습니다. */
		public long elapsedMs;
		public long maxRoundMs;
		/** Tool을 하나만 요청한 라운드 수 */
		public int singleToolRounds;
		/** 출력 토큰 가운데 생각에 쓴 토큰(provider가 알려 줄 때만) */
		public long reasoningTokens;
		/** 버리고 다시 부른 라운드 수와 그 시간(rounds와 elapsedMs에도 이미 들어 있음) */
		public int discardedRounds;
		public long discardedMs;

		Cell(String executionId, String stepId, String agentId) {
			this.executionId = executionId;
			this.stepId = stepId;
			this.agentId = agentId;
		}
	}

	@Autowired
	private ExecutionMetricStore store;

	private final Map<String, Cell> cells = new ConcurrentHashMap<String, Cell>();

	/**
	 * Agent를 한 번 부른다고 셉니다(재시도도 한 번으로 셉니다).
	 *
	 * @param stepRef 지금 도는 step(없으면 무시)
	 * @param agentId Agent id
	 * @param model   쓰는 모델
	 */
	public void call(StepRef stepRef, String agentId, String model) {
		Cell cell = this.cellOf(stepRef, agentId);
		if (cell != null) {
			synchronized (cell) {
				cell.calls++;
				if (model != null) {
					cell.model = model;
				}
			}
		}
	}

	/**
	 * LLM 회차 하나를 더합니다.
	 *
	 * @param stepRef    지금 도는 step(없으면 무시)
	 * @param agentId    Agent id
	 * @param model      쓰는 모델
	 * @param prompt     입력 토큰
	 * @param completion 출력 토큰
	 * @param toolCalls  이 회차에서 모델이 요청한 Tool 수
	 * @param elapsedMs  이 회차에 걸린 시간
	 */
	public void round(StepRef stepRef, String agentId, String model, long prompt, long completion, int toolCalls, long elapsedMs) {
		this.round(stepRef, agentId, model, prompt, completion, 0L, toolCalls, elapsedMs);
	}

	/**
	 * 생각 토큰까지 함께 더합니다.
	 *
	 * @param reasoning 출력 토큰 가운데 생각에 쓴 토큰(모르면 0)
	 */
	public void round(StepRef stepRef, String agentId, String model, long prompt, long completion, long reasoning, int toolCalls, long elapsedMs) {
		Cell cell = this.cellOf(stepRef, agentId);
		if (cell != null) {
			synchronized (cell) {
				cell.rounds++;
				cell.promptTokens += prompt;
				cell.completionTokens += completion;
				cell.toolCalls += toolCalls;
				cell.elapsedMs += elapsedMs;
				cell.maxRoundMs = Math.max(cell.maxRoundMs, elapsedMs);
				cell.singleToolRounds += toolCalls == 1 ? 1 : 0;
				cell.reasoningTokens += reasoning;
				if (model != null) {
					cell.model = model;
				}
			}
		}
	}

	/**
	 * 버리고 다시 부른 라운드 하나를 셉니다.
	 *
	 * @param stepRef   지금 도는 step(없으면 무시)
	 * @param agentId   Agent id
	 * @param elapsedMs 버린 라운드에 걸린 시간
	 */
	public void discarded(StepRef stepRef, String agentId, long elapsedMs) {
		Cell cell = this.cellOf(stepRef, agentId);
		if (cell != null) {
			synchronized (cell) {
				cell.discardedRounds++;
				cell.discardedMs += elapsedMs;
			}
		}
	}

	/**
	 * 가드가 한 번 막았다고 셉니다.
	 *
	 * @param stepRef 지금 도는 step(없으면 무시)
	 * @param agentId 가드가 지키는 Agent id
	 */
	public void guardHit(StepRef stepRef, String agentId) {
		Cell cell = this.cellOf(stepRef, agentId);
		if (cell != null) {
			synchronized (cell) {
				cell.guardHits++;
			}
		}
	}

	/** step이 끝나면 그 step의 칸을 DB에 더해 쓰고 지웁니다. */
	@Override
	public void stepEnded(String executionId, String stepId) {
		this.flush(executionId, stepId);
	}

	/** 실행이 루프를 벗어나면 남은 칸(늦게 끝난 Sub Agent 등)도 쓰고 지웁니다. */
	@Override
	public void executionLeft(String executionId) {
		this.flush(executionId, null);
	}

	/**
	 * 칸을 DB에 쓰고 메모리에서 지웁니다.
	 *
	 * @param executionId 실행 id
	 * @param stepId      step id(null이면 그 실행의 모든 칸)
	 */
	private void flush(String executionId, String stepId) {
		List<String> keys = new ArrayList<String>();
		for (Map.Entry<String, Cell> entry : this.cells.entrySet()) {
			Cell cell = entry.getValue();
			if (cell.executionId.equals(executionId) && (stepId == null || cell.stepId.equals(stepId))) {
				keys.add(entry.getKey());
			}
		}
		for (String key : keys) {
			Cell cell = this.cells.remove(key);
			if (cell == null) {
				continue;
			}
			try {
				synchronized (cell) {
					this.store.add(cell);
				}
			} catch (RuntimeException e) {
				LogUtil.sysout("dstone-ai-engine metrics: [경고] 실행[" + cell.executionId + "] step[" + cell.stepId + "] Agent[" + cell.agentId + "]의 지표를 저장하지 못했습니다 - " + e.getMessage());
			}
		}
	}

	/** 칸을 찾거나 만듭니다. step이 없거나 재현 실행이면 null입니다. */
	private Cell cellOf(StepRef stepRef, String agentId) {
		if (stepRef == null || stepRef.executionId() == null || stepRef.stepId() == null || agentId == null || stepRef.executionId().startsWith(StepRef.REPLAY_PREFIX)) {
			return null;
		}
		String key = stepRef.executionId() + "\u0000" + stepRef.stepId() + "\u0000" + agentId;
		Cell cell = this.cells.get(key);
		if (cell == null) {
			Cell created = new Cell(stepRef.executionId(), stepRef.stepId(), agentId);
			Cell raced = this.cells.putIfAbsent(key, created);
			cell = raced == null ? created : raced;
		}
		return cell;
	}

}
