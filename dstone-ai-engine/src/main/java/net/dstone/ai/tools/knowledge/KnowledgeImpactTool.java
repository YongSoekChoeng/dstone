package net.dstone.ai.tools.knowledge;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;

import com.fasterxml.jackson.databind.JsonNode;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.common.annotation.ReplaySafe;
import net.dstone.ai.common.annotation.ToolCategory;
import net.dstone.ai.common.exception.KnowledgeCallException;
import net.dstone.ai.common.knowledge.KnowledgeClient;
import net.dstone.ai.tools.data.DataLogic;
import net.dstone.ai.tools.file.FileTool;
import net.dstone.common.core.BaseObject;
import net.dstone.common.utils.StringUtil;

/**
 * <pre>
 * 변경 대상 목록을 받아, 대상마다 dstone-knowledge 영향도를 빠짐없이 돌리고 "판정할 후보 묶음"으로 모읍니다(knowledgeImpactAll).
 *
 * 왜 두나:
 *   영향도 분석 Agent가 knowledgeImpact를 부를지, 무엇으로 부를지 스스로 정하면 실행마다 결과가 크게 달라졌습니다
 *   (같은 요청에서 knowledge 호출 8/12/9회, 0/1/1회). 결과도 Tool 답에서 60줄로 잘렸습니다.
 *   찾는 일은 이 Tool이 기계적으로 하고, "고쳐야 하나"의 판단만 Agent가 후보 하나씩 합니다.
 *
 * 하는 일:
 *   1) 대상마다 영향도를 부릅니다. 종류는 TABLE / COLUMN / STATEMENT / TYPE / METHOD 이고, FILE은 "이미 고칠 파일"로만 씁니다.
 *      METHOD는 메소드 ID나 "클래스#메소드이름"으로 받습니다(이름이 같은 메소드는 모두).
 *   2) followWrites가 켜져 있으면(기본) 대상이 끝까지 내려가며 쓰는 테이블을 읽는 곳도 따라갑니다.
 *      메소드 위로 올라가기만 하면, 같은 테이블을 읽는 다른 화면을 놓치기 때문입니다
 *      (측정: 메소드 위로만 가면 회계 쪽 0개, 쓰는 테이블을 읽는 쪽까지 가면 정답 14개 중 12개).
 *   3) 결과를 ImpactCandidates로 묶고, 거리·신뢰도 순으로 판정할 것을 고릅니다(상한을 넘은 것은 미판정으로 남깁니다).
 *   4) 후보 전체와 "분석이 잇지 못했을 수 있는 곳"(dstone-knowledge의 gaps)을 Markdown 한 문서로 씁니다.
 *
 * 앱도 Workflow도 모릅니다. 대상·상한·파일 경로는 모두 인자로 받습니다.
 *
 * knowledgeCheckTargets는 그 앞에서 변경 대상 목록을 분석 결과에 비추어 검사합니다.
 *   이름이 분석 결과에 없거나 같은 대상이 두 줄에 있으면 문제로, TABLE인데 '바뀌는 것'에 그 테이블의 칸 이름이 있으면 알림으로 냅니다.
 *   줄 수가 상한을 넘는 것은 사람에게 보일 notice로만 적습니다.
 *   고쳐 주지는 않습니다. 결과 글(feedback)을 Agent에 넘겨 Agent가 고칩니다.
 *   (영향도 Agent가 칸 하나가 바뀌는데 TABLE 통째로 적은 것이 6회 중 5회, 없는 테이블 이름 1회. 2026-12-09 측정)
 * </pre>
 */
@AiTool(category = ToolCategory.CODE_RAG, stepOnly = true)
public class KnowledgeImpactTool extends BaseObject {

	/** 상한을 주지 않았을 때 판정할 묶음 수 */
	private static final int DEFAULT_MAX_GROUPS = 40;

	/** 상한을 주지 않았을 때 판정할 LOW 묶음 수 */
	private static final int DEFAULT_MAX_LOW_GROUPS = 15;

	/** 따라가는 "쓰는 테이블"의 최대 수. 넘는 테이블은 문서에 이름만 적습니다 */
	private static final int MAX_FOLLOW_TABLES = 20;

	/** 상한을 주지 않았을 때 변경 대상 줄 수 */
	private static final int DEFAULT_MAX_TARGETS = 10;

	/** 문서에 적는 "놓쳤을 수 있는 곳" 예시 수 */
	private static final int MAX_GAP_SAMPLES = 10;

	/** 분석 서버가 조회 상한에 걸려 일부만 주었을 때 대상 표에 덧붙이는 글 */
	private static final String CUT_STATUS = "(조회 상한에 걸려 일부만 모음)";

	@Autowired
	private KnowledgeClient knowledgeClient;

	@Autowired
	private FileTool fileTool;

	@ReplaySafe(write = { "outputFile" })
	@Tool(description = "변경 대상 목록(targets: {id, kind, target, access?, file?, behavior?, change?})마다 dstone-knowledge 영향도를 돌려, 영향받는 곳을 "
		+ "진입점 클래스·화면·클래스 단위의 후보 묶음으로 모아 outputFile(Markdown)에 쓴다. 대상이 쓰는 테이블을 읽는 곳도 따라간다(followWrites). "
		+ "결과로 {success, candidates(판정할 묶음: id, title, confidence, depth, brief), total, judged, unjudged, alreadyChanging, gaps, changeText, summary}를 돌려준다.")
	public Map<String, Object> knowledgeImpactAll(
			@ToolParam(description = "프로젝트 ID(dstone-knowledge에 분석해 둔 것)") String projectId,
			@ToolParam(description = "변경 대상 목록. 항목마다 id(대상을 가리키는 값), kind(TABLE/COLUMN/STATEMENT/TYPE/METHOD/FILE), target, access(TABLE·COLUMN만: ALL/READ/WRITE), file(고칠 파일), behavior(행동 ID), change(무엇이 바뀌나 한 줄)") List<Map<String, Object>> targets,
			@ToolParam(description = "후보 문서를 쓸 Markdown 파일의 절대경로") String outputFile,
			@ToolParam(required = false, description = "대상이 쓰는 테이블을 읽는 곳도 따라갈지(기본 true)") Boolean followWrites,
			@ToolParam(required = false, description = "판정할 묶음 수 상한(기본 40)") Integer maxGroups,
			@ToolParam(required = false, description = "그 가운데 LOW 묶음 수 상한(기본 15)") Integer maxLowGroups,
			@ToolParam(required = false, description = "몇 단계까지 거슬러 올라갈지. 비우면 끝까지") Integer maxDepth) {
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		if (StringUtil.isEmpty(projectId) || StringUtil.isEmpty(outputFile)) {
			return fail(result, "projectId, outputFile을 모두 주십시오.");
		}
		List<Map<String, Object>> targetList = targets == null ? new ArrayList<Map<String, Object>>() : targets;
		int groupLimit = maxGroups == null || maxGroups.intValue() < 0 ? DEFAULT_MAX_GROUPS : maxGroups.intValue();
		int lowLimit = maxLowGroups == null || maxLowGroups.intValue() < 0 ? DEFAULT_MAX_LOW_GROUPS : maxLowGroups.intValue();
		boolean follow = followWrites == null || followWrites.booleanValue();

		long revisionId;
		try {
			revisionId = this.knowledgeClient.latestRevision(projectId);
		} catch (KnowledgeCallException e) {
			return fail(result, e.getMessage());
		}

		ImpactCandidates candidates = new ImpactCandidates();
		Set<String> changingFiles = new LinkedHashSet<String>();
		Set<String> targetTables = new LinkedHashSet<String>();
		List<Map<String, Object>> targetReports = new ArrayList<Map<String, Object>>();
		// 대상이 쓰는 테이블 → 그 테이블을 쓰게 된 대상 ID
		Map<String, String> writtenTables = new LinkedHashMap<String, String>();
		int gapCount = 0;
		List<String> gapSamples = new ArrayList<String>();
		// 조회 상한에 걸려 일부만 온 대상
		List<String> truncated = new ArrayList<String>();

		// 1) METHOD 대상은 먼저 메소드 ID로 풀어 후보에서 뺄 목록에 넣는다(다른 대상의 결과에서도 빠지게)
		Map<String, List<String>> methodIdsOf = new LinkedHashMap<String, List<String>>();
		for (int i = 0; i < targetList.size(); i++) {
			Map<String, Object> target = targetList.get(i);
			String file = text(target.get("file"));
			if (file.length() > 0) {
				changingFiles.add(file);
			}
			String kind = text(target.get("kind")).toUpperCase(Locale.ROOT);
			if ("METHOD".equals(kind)) {
				List<String> ids = new ArrayList<String>();
				String error = this.resolveMethods(revisionId, text(target.get("target")), ids);
				methodIdsOf.put(idOf(target, i), error == null ? ids : null);
				for (int k = 0; k < ids.size(); k++) {
					candidates.excludeMethod(ids.get(k));
				}
			} else if ("TABLE".equals(kind)) {
				targetTables.add(text(target.get("target")).toUpperCase(Locale.ROOT));
			}
		}

		// 2) 대상마다 영향도
		for (int i = 0; i < targetList.size(); i++) {
			Map<String, Object> target = targetList.get(i);
			String id = idOf(target, i);
			String kind = text(target.get("kind")).toUpperCase(Locale.ROOT);
			String name = text(target.get("target"));
			Map<String, Object> report = new LinkedHashMap<String, Object>();
			report.put("id", id);
			report.put("kind", kind);
			report.put("target", name);
			targetReports.add(report);
			if ("FILE".equals(kind)) {
				report.put("status", "고칠 파일(영향도는 보지 않음)");
				continue;
			}
			List<String[]> calls = new ArrayList<String[]>();
			if ("METHOD".equals(kind)) {
				List<String> ids = methodIdsOf.get(id);
				if (ids == null || ids.isEmpty()) {
					report.put("status", "분석 결과에서 메소드를 찾지 못함");
					continue;
				}
				for (int k = 0; k < ids.size(); k++) {
					calls.add(new String[] { "methodId", ids.get(k) });
				}
			} else {
				String param = paramOf(kind);
				if (param == null || name.length() == 0) {
					report.put("status", "종류나 대상이 비었거나 모르는 종류");
					continue;
				}
				calls.add(new String[] { param, name });
			}
			int endpoints = 0;
			int screens = 0;
			int methods = 0;
			String status = "ok";
			boolean cut = false;
			for (int k = 0; k < calls.size(); k++) {
				Map<String, String> params = new LinkedHashMap<String, String>();
				params.put(calls.get(k)[0], calls.get(k)[1]);
				if (("TABLE".equals(kind) || "COLUMN".equals(kind)) && text(target.get("access")).length() > 0) {
					params.put("access", text(target.get("access")));
				}
				if (maxDepth != null) {
					params.put("depth", String.valueOf(maxDepth));
				}
				try {
					JsonNode impact = this.knowledgeClient.get("/api/revisions/" + revisionId + "/impact", params);
					candidates.add(id, id + " " + kind + " " + name, impact);
					cut = cut || impact.path("truncated").asBoolean();
					if ("COLUMN".equals(kind)) {
						JsonNode conditions = this.knowledgeClient.get("/api/revisions/" + revisionId + "/column-conditions", params);
						candidates.addConditions(id + " " + kind + " " + name, impact, conditions);
						cut = cut || conditions.path("truncated").asBoolean();
					}
					endpoints += impact.path("summary").path("endpoints").asInt();
					screens += impact.path("summary").path("screens").asInt();
					methods += impact.path("summary").path("methods").asInt();
					gapCount += collectGaps(impact.path("gaps"), id, gapSamples);
					rememberWrites(impact.path("touches"), id, writtenTables);
				} catch (KnowledgeCallException e) {
					status = e.getMessage();
				}
			}
			if (cut) {
				truncated.add(id + " " + name);
				status = status + CUT_STATUS;
			}
			report.put("status", status);
			report.put("endpoints", Integer.valueOf(endpoints));
			report.put("screens", Integer.valueOf(screens));
			report.put("methods", Integer.valueOf(methods));
		}

		// 3) 대상이 쓰는 테이블을 읽는 곳
		List<Map<String, Object>> followed = new ArrayList<Map<String, Object>>();
		List<String> notFollowed = new ArrayList<String>();
		if (follow) {
			for (Map.Entry<String, String> entry : writtenTables.entrySet()) {
				String table = entry.getKey();
				if (targetTables.contains(table.toUpperCase(Locale.ROOT))) {
					continue;
				}
				if (followed.size() >= MAX_FOLLOW_TABLES) {
					notFollowed.add(table);
					continue;
				}
				Map<String, Object> report = new LinkedHashMap<String, Object>();
				report.put("table", table);
				report.put("from", entry.getValue());
				Map<String, String> params = new LinkedHashMap<String, String>();
				params.put("table", table);
				params.put("access", "READ");
				if (maxDepth != null) {
					params.put("depth", String.valueOf(maxDepth));
				}
				try {
					JsonNode impact = this.knowledgeClient.get("/api/revisions/" + revisionId + "/impact", params);
					candidates.add(entry.getValue(), entry.getValue() + "이 쓰는 테이블 " + table + "을 읽는 곳", impact);
					report.put("endpoints", Integer.valueOf(impact.path("summary").path("endpoints").asInt()));
					boolean cut = impact.path("truncated").asBoolean();
					if (cut) {
						truncated.add(entry.getValue() + "이 쓰는 테이블 " + table);
					}
					report.put("status", cut ? "ok" + CUT_STATUS : "ok");
				} catch (KnowledgeCallException e) {
					// 그 테이블을 읽는 SQL이 없으면 "없음"으로 답한다. 실패가 아니다
					report.put("status", e.getMessage());
				}
				followed.add(report);
			}
		}

		// 4) 묶고 고르기
		List<ImpactCandidates.Group> groups = candidates.finish(changingFiles, groupLimit, lowLimit);
		List<Map<String, Object>> judge = new ArrayList<Map<String, Object>>();
		int unjudged = 0;
		int unjudgedLow = 0;
		int alreadyChanging = 0;
		for (int i = 0; i < groups.size(); i++) {
			ImpactCandidates.Group group = groups.get(i);
			if (group.judge) {
				Map<String, Object> item = new LinkedHashMap<String, Object>();
				item.put("id", group.id);
				item.put("title", group.title);
				item.put("kind", group.kind);
				item.put("depth", Integer.valueOf(group.depth));
				item.put("confidence", ImpactCandidates.confName(group.conf));
				item.put("targets", new ArrayList<String>(group.targets));
				item.put("brief", ImpactCandidates.brief(group));
				judge.add(item);
			} else if ("이미 변경 대상".equals(group.skip)) {
				alreadyChanging++;
			} else {
				unjudged++;
				if (group.conf <= ImpactCandidates.LOW) {
					unjudgedLow++;
				}
			}
		}

		String changeText = changeText(targetList);
		String summary = "영향 후보 " + groups.size() + "묶음: 판정 " + judge.size() + ", 미판정 " + unjudged + (unjudgedLow > 0 ? "(LOW " + unjudgedLow + ")" : "")
			+ ", 이미 변경 대상 " + alreadyChanging + ", 분석이 잇지 못했을 수 있는 곳 " + gapCount + "건"
			+ (truncated.isEmpty() ? "" : ", 조회 상한에 걸려 일부만 모은 대상: " + String.join(", ", truncated));
		String document = document(projectId, revisionId, targetReports, followed, notFollowed, groups, gapCount, gapSamples, summary, groupLimit, lowLimit);
		String saved = this.fileTool.writeFile(outputFile, document);
		if (saved != null && saved.startsWith("실패")) {
			return fail(result, saved);
		}

		result.put("success", Boolean.TRUE);
		result.put("outputFile", outputFile);
		result.put("revisionId", Long.valueOf(revisionId));
		result.put("total", Integer.valueOf(groups.size()));
		result.put("judged", Integer.valueOf(judge.size()));
		result.put("unjudged", Integer.valueOf(unjudged));
		result.put("unjudgedLow", Integer.valueOf(unjudgedLow));
		result.put("alreadyChanging", Integer.valueOf(alreadyChanging));
		result.put("gaps", Integer.valueOf(gapCount));
		result.put("targets", targetReports);
		result.put("followedTables", followed);
		result.put("candidates", judge);
		result.put("changeText", changeText);
		result.put("summary", summary);
		result.put("message", summary);
		return result;
	}

	@ReplaySafe
	@Tool(description = "변경 대상 목록(targets: {id, kind, target, change?})을 dstone-knowledge 분석 결과에 비추어 검사한다. "
		+ "TABLE·COLUMN·STATEMENT·METHOD·TYPE 이름이 분석 결과에 있는지(문제), TABLE인데 change에 그 테이블의 칸 이름이 있는지(알림), 같은 대상(FILE은 고칠 파일)이 두 줄 이상인지(문제)를 본다. FILE은 이름을 보지 않는다. "
		+ "줄 수가 maxRows를 넘는지는 문제로 세지 않고 notice에만 적는다(어느 줄을 뺄지는 기계가 정할 수 없다). "
		+ "결과 {success, ok(문제·알림이 하나도 없으면 true), route(ok면 ok, 아니면 problem), problems, hints, feedback(고칠 사람에게 줄 글. ok면 빈 글), rows, overLimit, notice(줄 수가 넘으면 사람에게 보일 글, 아니면 빈 글)}")
	public Map<String, Object> knowledgeCheckTargets(
			@ToolParam(description = "프로젝트 ID(dstone-knowledge에 분석해 둔 것)") String projectId,
			@ToolParam(description = "변경 대상 목록. 항목마다 id, kind, target, change") List<Map<String, Object>> targets,
			@ToolParam(required = false, description = "변경 대상 줄 수 상한(기본 10). FILE 줄은 세지 않는다. 넘으면 notice에 적는다") Integer maxRows) {
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		if (StringUtil.isEmpty(projectId)) {
			return fail(result, "projectId를 주십시오.");
		}
		List<Map<String, Object>> targetList = targets == null ? new ArrayList<Map<String, Object>>() : targets;
		int rowLimit = maxRows == null || maxRows.intValue() <= 0 ? DEFAULT_MAX_TARGETS : maxRows.intValue();
		long revisionId;
		try {
			revisionId = this.knowledgeClient.latestRevision(projectId);
		} catch (KnowledgeCallException e) {
			return fail(result, e.getMessage());
		}

		List<String> problems = new ArrayList<String>();
		List<String> hints = new ArrayList<String>();
		// 같은 대상이 두 줄에 나오면 고칠 것으로 알린다. 고치기 Agent가 기존 줄을 두고 반대 내용의 줄을 더한 적이 있다
		// (2026-12-17, 같은 SQL에 한 줄은 어떤 행을 '제외', 다른 줄은 '포함'). 두 줄이면 뒤 단계는 어느 쪽이 계획인지 알 수 없다.
		this.checkDuplicates(targetList, problems);
		// 새로 만드는 칸은 분석 결과에 있을 수 없다. 그 테이블이 TABLE로 함께 적혀 있으면 영향은 거기서 찾으므로 문제로 세지 않는다
		Set<String> tables = new LinkedHashSet<String>();
		for (int i = 0; i < targetList.size(); i++) {
			if ("TABLE".equals(text(targetList.get(i).get("kind")).toUpperCase(Locale.ROOT))) {
				tables.add(text(targetList.get(i).get("target")).toUpperCase(Locale.ROOT));
			}
		}
		int rows = 0;
		for (int i = 0; i < targetList.size(); i++) {
			Map<String, Object> target = targetList.get(i);
			String id = idOf(target, i);
			String kind = text(target.get("kind")).toUpperCase(Locale.ROOT);
			String name = text(target.get("target"));
			if ("FILE".equals(kind)) {
				continue;
			}
			rows++;
			String label = id + " " + kind + " " + name;
			if (name.length() == 0) {
				problems.add(label + ": 대상이 비었습니다.");
				continue;
			}
			try {
				if ("TABLE".equals(kind)) {
					this.checkTable(revisionId, name, text(target.get("change")), label, problems, hints);
				} else if ("COLUMN".equals(kind)) {
					this.checkColumn(revisionId, name, label, tables, problems);
				} else if ("STATEMENT".equals(kind)) {
					this.checkStatement(revisionId, name, label, problems);
				} else if ("METHOD".equals(kind)) {
					List<String> ids = new ArrayList<String>();
					String error = this.resolveMethods(revisionId, name, ids);
					if (error != null) {
						problems.add(label + ": " + error + " 기존 파일에 새로 만드는 메소드면 그 파일을 FILE로 적으세요.");
					}
				} else if ("TYPE".equals(kind)) {
					this.checkType(revisionId, name, label, problems);
				} else {
					problems.add(label + ": 모르는 종류입니다. TABLE / COLUMN / STATEMENT / METHOD / TYPE / FILE 가운데 하나로 적으세요.");
				}
			} catch (KnowledgeCallException e) {
				problems.add(label + ": 분석 결과를 조회하지 못했습니다(" + e.getMessage() + ").");
			}
		}
		// 줄 수 초과는 고칠 목록(problems)에 넣지 않는다. 모든 줄이 실제로 바뀌는 곳이면 뺄 줄이 없는데,
		// "줄이세요"를 받은 Agent는 빠져나갈 길이 없어 출력 한도까지 맴돌았다(2026-12-10). 사람이 보고 정하게 notice로만 알린다.
		boolean overLimit = rows > rowLimit;
		String notice = overLimit ? "변경 대상이 " + rows + "줄입니다(FILE 제외, 상한 " + rowLimit + "줄). "
			+ "값을 읽기만 하는 줄(영향 후보가 찾는 곳)이 섞여 있으면 빼야 영향 후보가 좁아집니다. 모두 실제로 바뀌는 곳이면 그대로 두어도 됩니다." : "";

		boolean ok = problems.isEmpty() && hints.isEmpty();
		StringBuilder feedback = new StringBuilder();
		if (!problems.isEmpty()) {
			feedback.append("'## 변경 대상' 표에서 고칠 것:\n");
			for (int i = 0; i < problems.size(); i++) {
				feedback.append("- ").append(problems.get(i)).append('\n');
			}
		}
		if (!hints.isEmpty()) {
			feedback.append("'## 변경 대상' 표에서 다시 볼 것(맞다고 보면 그대로 두어도 됩니다):\n");
			for (int i = 0; i < hints.size(); i++) {
				feedback.append("- ").append(hints.get(i)).append('\n');
			}
		}
		result.put("success", Boolean.TRUE);
		result.put("ok", Boolean.valueOf(ok));
		result.put("route", ok ? DataLogic.ROUTE_OK : DataLogic.ROUTE_PROBLEM);
		result.put("revisionId", Long.valueOf(revisionId));
		result.put("rows", Integer.valueOf(rows));
		result.put("problems", problems);
		result.put("hints", hints);
		result.put("feedback", feedback.toString().trim());
		result.put("overLimit", Boolean.valueOf(overLimit));
		result.put("notice", notice);
		result.put("message", (ok ? "변경 대상 " + rows + "줄, 문제 없음" : "변경 대상 " + rows + "줄, 문제 " + problems.size() + "건, 알림 " + hints.size() + "건")
			+ (overLimit ? " (상한 " + rowLimit + "줄 넘음)" : ""));
		return result;
	}

	/* ---------------- 안쪽 도우미 ---------------- */

	/**
	 * <pre>
	 * 같은 대상을 적은 줄이 둘 이상이면 문제로 적습니다.
	 * 대상은 종류와 이름으로 가립니다(대소문자 무시). FILE은 대상 칸이 비어 있으므로 고칠 파일로 가립니다.
	 * 줄마다 바뀌는 것이 서로 어긋날 수 있으므로, 한 줄로 합치면서 어느 쪽이 맞는지 정하라고 적습니다.
	 * </pre>
	 */
	private void checkDuplicates(List<Map<String, Object>> targetList, List<String> problems) {
		Map<String, List<String>> idsByTarget = new LinkedHashMap<String, List<String>>();
		Map<String, String> labelByTarget = new LinkedHashMap<String, String>();
		for (int i = 0; i < targetList.size(); i++) {
			Map<String, Object> target = targetList.get(i);
			String kind = text(target.get("kind")).toUpperCase(Locale.ROOT);
			String name = "FILE".equals(kind) ? text(target.get("file")) : text(target.get("target"));
			if (name.length() == 0 || "-".equals(name)) {
				continue;
			}
			String key = kind + " " + name.replace('\\', '/').toUpperCase(Locale.ROOT);
			List<String> ids = idsByTarget.get(key);
			if (ids == null) {
				ids = new ArrayList<String>();
				idsByTarget.put(key, ids);
				labelByTarget.put(key, kind + " " + name);
			}
			ids.add(idOf(target, i));
		}
		for (Map.Entry<String, List<String>> entry : idsByTarget.entrySet()) {
			if (entry.getValue().size() > 1) {
				problems.add(String.join(", ", entry.getValue()) + " " + labelByTarget.get(entry.getKey()) + ": 같은 대상이 " + entry.getValue().size()
					+ "줄에 있습니다. 한 줄로 합치고 행동 ID와 바뀌는 것을 함께 적으세요. 줄마다 바뀌는 것이 서로 어긋나면 합친 줄에는 맞는 쪽 하나만 적고, "
					+ "어느 쪽인지 정할 수 없으면 임시안을 적고 '결정 필요 사항'에 올리세요. 없앤 줄의 ID를 가리키는 다른 표의 칸도 합친 줄의 ID로 바꾸세요.");
			}
		}
	}

	/**
	 * <pre>
	 * TABLE 대상: 그 테이블을 쓰는 SQL이 분석 결과에 있는지 봅니다.
	 * 있으면 '바뀌는 것'(change) 글에 그 테이블의 칸 이름이 낱말로 들어 있는지 보고, 있으면 COLUMN으로 좁히라고 알립니다.
	 * TABLE 통째로 적으면 그 테이블을 읽는 곳이 모두 후보가 되어 판정이 바뀌지 않는 칸을 읽는 곳에 쓰입니다.
	 * </pre>
	 */
	private void checkTable(long revisionId, String table, String change, String label, List<String> problems, List<String> hints)
			throws KnowledgeCallException {
		Set<String> columns = this.columnsOf(revisionId, table);
		if (columns == null) {
			problems.add(label + ": 분석 결과에 이 테이블을 쓰는 SQL이 없습니다. 이름을 확인하세요. 새로 만드는 테이블이면 이 표에서 빼세요(새로 만드는 것은 '## 구분' 표의 신규로 다룹니다).");
			return;
		}
		List<String> named = new ArrayList<String>();
		for (String column : columns) {
			if (containsWord(change, column)) {
				named.add(column);
			}
		}
		if (!named.isEmpty()) {
			StringBuilder sb = new StringBuilder();
			for (int i = 0; i < named.size(); i++) {
				sb.append(i == 0 ? "" : ", ").append(table.toUpperCase(Locale.ROOT)).append('.').append(named.get(i));
			}
			hints.add(label + ": '바뀌는 것'에 칸 이름(" + String.join(", ", named) + ")이 있습니다. 새 칸이 생기거나 칸이 없어지는 것이 아니면 COLUMN "
				+ sb + "(칸마다 한 줄)으로 적으세요.");
		}
	}

	/** COLUMN 대상: "테이블.칸" 모양인지, 그 칸이 분석 결과에 있는지 봅니다. tables는 TABLE로 함께 적은 테이블(대문자)입니다 */
	private void checkColumn(long revisionId, String name, String label, Set<String> tables, List<String> problems) throws KnowledgeCallException {
		int dot = name.lastIndexOf('.');
		if (dot <= 0 || dot == name.length() - 1) {
			problems.add(label + ": COLUMN은 '테이블.칸' 모양으로 적으세요.");
			return;
		}
		String table = name.substring(0, dot).trim();
		String column = name.substring(dot + 1).trim().toUpperCase(Locale.ROOT);
		Set<String> columns = this.columnsOf(revisionId, table);
		if (columns == null) {
			problems.add(label + ": 분석 결과에 테이블 " + table + "을 쓰는 SQL이 없습니다. 이름을 확인하세요.");
		} else if (!columns.contains(column) && !tables.contains(table.toUpperCase(Locale.ROOT))) {
			problems.add(label + ": 분석 결과의 SQL에 칸 " + column + "이 나오지 않습니다. 이름을 확인하세요. 새로 만드는 칸이면 TABLE " + table + "로 적으세요.");
		}
	}

	/** STATEMENT 대상: "네임스페이스.ID"의 SQL이 분석 결과에 있는지 봅니다 */
	private void checkStatement(long revisionId, String name, String label, List<String> problems) throws KnowledgeCallException {
		int dot = name.lastIndexOf('.');
		String namespace = dot > 0 ? name.substring(0, dot).trim() : "";
		String statementId = dot >= 0 ? name.substring(dot + 1).trim() : name;
		Map<String, String> params = new LinkedHashMap<String, String>();
		if (namespace.length() > 0) {
			params.put("namespace", namespace);
		}
		params.put("id", statementId);
		params.put("size", "200");
		JsonNode list = this.knowledgeClient.get("/api/revisions/" + revisionId + "/mappers", params).path("statements");
		for (int i = 0; i < list.size(); i++) {
			JsonNode row = list.get(i);
			String ns = row.path("namespace").asText("");
			if (statementId.equals(row.path("statementId").asText("")) && (namespace.length() == 0 || ns.equals(namespace) || ns.endsWith("." + namespace))) {
				return;
			}
		}
		problems.add(label + ": 분석 결과에 이 SQL이 없습니다. '네임스페이스.ID' 모양으로, 있는 이름을 적으세요. 새로 만드는 SQL이면 FILE로 적으세요.");
	}

	/** TYPE 대상: 그 클래스의 메소드가 분석 결과에 있는지 봅니다 */
	private void checkType(long revisionId, String name, String label, List<String> problems) throws KnowledgeCallException {
		Map<String, String> params = new LinkedHashMap<String, String>();
		params.put("owner", name);
		params.put("size", "200");
		JsonNode list = this.knowledgeClient.get("/api/revisions/" + revisionId + "/methods", params).path("methods");
		for (int i = 0; i < list.size(); i++) {
			String fqn = list.get(i).path("ownerFqn").asText("");
			if (fqn.equals(name) || fqn.endsWith("." + name)) {
				return;
			}
		}
		problems.add(label + ": 분석 결과에 이 타입이 없습니다. 패키지까지 적은 이름인지 확인하세요. 새로 만드는 타입이면 FILE로 적으세요.");
	}

	/**
	 * <pre>
	 * 테이블의 칸 이름(분석한 SQL에 나온 것). 그 테이블을 쓰는 SQL이 없으면 null입니다.
	 * 칸은 그래프 노드 상세(T:테이블)의 columns에서, 있는지는 테이블 사용(/tables/{테이블})의 count로 봅니다.
	 * </pre>
	 */
	private Set<String> columnsOf(long revisionId, String table) throws KnowledgeCallException {
		String name = table.trim().toUpperCase(Locale.ROOT);
		JsonNode usage;
		try {
			usage = this.knowledgeClient.get("/api/revisions/" + revisionId + "/tables/" + name, new LinkedHashMap<String, String>());
		} catch (KnowledgeCallException e) {
			return null;
		}
		if (usage.path("count").asInt(0) == 0) {
			return null;
		}
		Map<String, String> params = new LinkedHashMap<String, String>();
		params.put("id", "T:" + name);
		JsonNode columns = this.knowledgeClient.get("/api/revisions/" + revisionId + "/graph/node", params).path("columns");
		Set<String> result = new LinkedHashSet<String>();
		for (int i = 0; i < columns.size(); i++) {
			String column = columns.get(i).path("column").asText("");
			if (column.length() > 0) {
				result.add(column.toUpperCase(Locale.ROOT));
			}
		}
		return result;
	}

	/** 글에 그 낱말이 앞뒤가 영문·숫자·밑줄이 아닌 자리로 들어 있나(대소문자 무시) */
	static boolean containsWord(String text, String word) {
		if (text == null || word == null || word.length() == 0) {
			return false;
		}
		String upper = text.toUpperCase(Locale.ROOT);
		String target = word.toUpperCase(Locale.ROOT);
		int from = 0;
		while (true) {
			int at = upper.indexOf(target, from);
			if (at < 0) {
				return false;
			}
			int end = at + target.length();
			boolean before = at == 0 || !isWordChar(upper.charAt(at - 1));
			boolean after = end >= upper.length() || !isWordChar(upper.charAt(end));
			if (before && after) {
				return true;
			}
			from = at + 1;
		}
	}

	private static boolean isWordChar(char c) {
		return (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_';
	}

	/** "클래스#메소드"나 메소드 ID를 메소드 ID 목록으로 풉니다. 못 풀면 이유를, 풀면 null을 돌려줍니다 */
	private String resolveMethods(long revisionId, String target, List<String> ids) {
		if (target.matches("[0-9a-f]{40}")) {
			ids.add(target);
			return null;
		}
		int hash = target.indexOf('#');
		if (hash <= 0 || hash == target.length() - 1) {
			return "메소드는 메소드 ID나 '클래스#메소드이름'으로 적습니다: " + target;
		}
		String owner = target.substring(0, hash).trim();
		String name = target.substring(hash + 1).trim();
		int paren = name.indexOf('(');
		if (paren > 0) {
			name = name.substring(0, paren);
		}
		Map<String, String> params = new LinkedHashMap<String, String>();
		if (owner.indexOf('.') > 0) {
			params.put("owner", owner);
		}
		params.put("name", name);
		params.put("size", "200");
		try {
			JsonNode list = this.knowledgeClient.get("/api/revisions/" + revisionId + "/methods", params).path("methods");
			for (int i = 0; i < list.size(); i++) {
				JsonNode row = list.get(i);
				String fqn = row.path("ownerFqn").asText("");
				if (fqn.equals(owner) || fqn.endsWith("." + owner)) {
					ids.add(row.path("methodId").asText());
				}
			}
		} catch (KnowledgeCallException e) {
			return e.getMessage();
		}
		return ids.isEmpty() ? "분석 결과에 없는 메소드입니다: " + target : null;
	}

	/** 쓰는 테이블을 기억합니다(처음 쓴 대상의 ID로) */
	private static void rememberWrites(JsonNode touches, String targetId, Map<String, String> writtenTables) {
		for (int i = 0; i < touches.size(); i++) {
			JsonNode touch = touches.get(i);
			if (touch.path("writes").size() > 0) {
				String table = touch.path("table").asText("");
				if (table.length() > 0 && !writtenTables.containsKey(table)) {
					writtenTables.put(table, targetId);
				}
			}
		}
	}

	/** gaps({이름: {count, samples}})의 건수를 더하고 예시를 모읍니다 */
	private static int collectGaps(JsonNode gaps, String targetId, List<String> samples) {
		int count = 0;
		Iterator<String> names = gaps.fieldNames();
		while (names.hasNext()) {
			String name = names.next();
			JsonNode gap = gaps.path(name);
			count += gap.path("count").asInt(0);
			JsonNode rows = gap.path("samples");
			for (int i = 0; i < rows.size() && samples.size() < MAX_GAP_SAMPLES; i++) {
				samples.add(targetId + " " + gapName(name) + ": " + sampleText(rows.get(i)));
			}
		}
		return count;
	}

	private static String gapName(String name) {
		if ("missedCallers".equals(name)) {
			return "이름은 같지만 잇지 못한 호출";
		}
		if ("unresolvedInside".equals(name)) {
			return "안에서 풀지 못한 호출";
		}
		return name;
	}

	/** 예시 한 줄: 파일:줄과 이름 정도만 */
	private static String sampleText(JsonNode row) {
		StringBuilder sb = new StringBuilder();
		String path = row.path("path").asText("");
		if (path.length() > 0) {
			sb.append(path);
			if (row.has("line")) {
				sb.append(':').append(row.path("line").asInt());
			}
		}
		String[] keys = { "name", "method", "scopeText", "text" };
		for (int i = 0; i < keys.length; i++) {
			String value = row.path(keys[i]).asText("");
			if (value.length() > 0 && !"null".equals(value)) {
				sb.append(sb.length() > 0 ? " " : "").append(value);
				break;
			}
		}
		return sb.length() > 0 ? sb.toString() : row.toString();
	}

	/** 판정 Agent에게 넘길 "무엇이 바뀌나" 글 */
	private static String changeText(List<Map<String, Object>> targets) {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < targets.size(); i++) {
			Map<String, Object> target = targets.get(i);
			sb.append("- ").append(idOf(target, i)).append(' ').append(text(target.get("kind"))).append(' ').append(text(target.get("target")));
			String behavior = text(target.get("behavior"));
			if (behavior.length() > 0) {
				sb.append(" [").append(behavior).append(']');
			}
			String change = text(target.get("change"));
			if (change.length() > 0) {
				sb.append(": ").append(change);
			}
			String file = text(target.get("file"));
			if (file.length() > 0) {
				sb.append(" (").append(file).append(')');
			}
			sb.append('\n');
		}
		return sb.toString().trim();
	}

	private static String document(String projectId, long revisionId, List<Map<String, Object>> targets, List<Map<String, Object>> followed,
			List<String> notFollowed, List<ImpactCandidates.Group> groups, int gapCount, List<String> gapSamples, String summary, int groupLimit, int lowLimit) {
		StringBuilder sb = new StringBuilder();
		sb.append("# 영향 후보\n\n");
		sb.append("- 프로젝트: ").append(projectId).append(", 분석 리비전: ").append(revisionId).append(", 만든 때: ")
			.append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))).append('\n');
		sb.append("- 이 문서는 변경 대상마다 dstone-knowledge 영향도를 돌려 기계로 모은 것입니다(knowledgeImpactAll). 고칠지는 판정 문서에 있습니다.\n");
		sb.append("- 판정 순서는 거리가 가까운 것, 신뢰도가 높은 것부터입니다. 판정 상한 ").append(groupLimit).append("묶음, 그 가운데 LOW ").append(lowLimit).append("묶음.\n");
		sb.append("- ").append(summary).append("\n\n");

		sb.append("## 변경 대상\n\n| ID | 종류 | 대상 | 결과 | 진입점 | 화면 | 메소드 |\n|---|---|---|---|---|---|---|\n");
		for (int i = 0; i < targets.size(); i++) {
			Map<String, Object> t = targets.get(i);
			sb.append("| ").append(cell(t.get("id"))).append(" | ").append(cell(t.get("kind"))).append(" | ").append(cell(t.get("target"))).append(" | ")
				.append(cell(t.get("status"))).append(" | ").append(cell(t.get("endpoints"))).append(" | ").append(cell(t.get("screens"))).append(" | ")
				.append(cell(t.get("methods"))).append(" |\n");
		}
		sb.append('\n');

		sb.append("## 따라간 테이블(변경 대상이 쓰는 테이블을 읽는 곳)\n\n");
		if (followed.isEmpty()) {
			sb.append("없음\n\n");
		} else {
			sb.append("| 테이블 | 쓰는 대상 | 결과 | 진입점 |\n|---|---|---|---|\n");
			for (int i = 0; i < followed.size(); i++) {
				Map<String, Object> f = followed.get(i);
				sb.append("| ").append(cell(f.get("table"))).append(" | ").append(cell(f.get("from"))).append(" | ").append(cell(f.get("status"))).append(" | ")
					.append(cell(f.get("endpoints"))).append(" |\n");
			}
			sb.append('\n');
		}
		if (!notFollowed.isEmpty()) {
			sb.append("따라가지 않은 테이블(").append(MAX_FOLLOW_TABLES).append("개 상한): ").append(String.join(", ", notFollowed)).append("\n\n");
		}

		sb.append("## 판정할 후보\n\n");
		appendGroups(sb, groups, true);
		sb.append("## 판정하지 않은 후보\n\n");
		appendGroups(sb, groups, false);

		sb.append("## 분석이 잇지 못했을 수 있는 곳\n\n");
		sb.append("영향도는 분석이 이은 호출만 따라갑니다. 리플렉션, 문자열로 조립한 주소·SQL 이름처럼 분석이 잇지 못한 호출은 위 후보에 없습니다.\n\n");
		sb.append("- 건수: ").append(gapCount).append('\n');
		for (int i = 0; i < gapSamples.size(); i++) {
			sb.append("- ").append(gapSamples.get(i)).append('\n');
		}
		return sb.toString();
	}

	private static void appendGroups(StringBuilder sb, List<ImpactCandidates.Group> groups, boolean judged) {
		int n = 0;
		for (int i = 0; i < groups.size(); i++) {
			ImpactCandidates.Group group = groups.get(i);
			if (group.judge != judged) {
				continue;
			}
			sb.append(ImpactCandidates.brief(group));
			if (!judged) {
				sb.append("- 판정하지 않은 이유: ").append(group.skip).append('\n');
			}
			sb.append('\n');
			n++;
		}
		if (n == 0) {
			sb.append("없음\n\n");
		}
	}

	private static String paramOf(String kind) {
		if ("TABLE".equals(kind)) {
			return "table";
		}
		if ("COLUMN".equals(kind)) {
			return "column";
		}
		if ("STATEMENT".equals(kind)) {
			return "statement";
		}
		if ("TYPE".equals(kind)) {
			return "type";
		}
		return null;
	}

	private static String idOf(Map<String, Object> target, int index) {
		String id = text(target.get("id"));
		return id.length() > 0 ? id : "T-" + (index + 1 < 10 ? "0" : "") + (index + 1);
	}

	private static String text(Object value) {
		return value == null ? "" : String.valueOf(value).trim();
	}

	private static String cell(Object value) {
		return text(value).replace("|", "\\|").replace("\n", " ");
	}

	private static Map<String, Object> fail(Map<String, Object> result, String message) {
		result.put("success", Boolean.FALSE);
		result.put("message", message.startsWith("실패") ? message : "실패: " + message);
		return result;
	}
}
