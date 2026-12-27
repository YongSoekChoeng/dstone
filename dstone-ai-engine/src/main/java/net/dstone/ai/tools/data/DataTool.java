package net.dstone.ai.tools.data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.tools.file.FileTool;
import net.dstone.ai.common.annotation.ReplaySafe;

/**
 * <pre>
 * state에 있는 값을 LLM 없이 다루는 Tool입니다. 어느 Workflow에서나 TOOL step으로 부릅니다.
 *
 *   filterList   목록에서 조건에 맞는 항목만 고른다(forEach로 돌 목록을 만들 때)
 *   containsValue 목록에 그 값인 항목이 있으면 true, 없으면 false(routes로 길을 가를 때)
 *   mergeByKey   지난 목록에 이번 목록을 key로 겹쳐 쌓는다(이번에 다시 보지 않은 항목은 지난 것이 남는다)
 *   countBy      목록의 항목 수를 필드 값별로 센다(문서 앞에 개수를 적을 때)
 *   addMissing   기대 목록에는 있는데 대상 목록에 없는 key마다 기본 항목을 더한다(빠진 것을 빈칸으로 두지 않고 채울 때)
 *   checkData    값을 서로 맞춰 본다(중복, 빠진 것, 파일이 있는지). Agent가 낸 데이터가 앞뒤가 맞는지 사람에게 보이기 전에 확인할 때
 *
 * "없음"은 정상 결과라서 실패로 돌려주지 않습니다. 실패로 나누면 실행 이력에 실패가 남아 진짜 오류와 섞입니다.
 * 조건과 규칙은 정해진 몇 가지뿐입니다(DataLogic의 설명 참고). 계산식이나 조건문은 쓸 수 없습니다.
 * stepOnly = true라서 LLM에게는 보이지 않고, 결과 길이 상한도 걸리지 않습니다.
 * </pre>
 */
@AiTool(stepOnly = true)
public class DataTool {

	@Autowired
	private FileTool fileTool;

	/**
	 * <pre>
	 * 목록에서 조건에 맞는 항목만 골라 돌려줍니다. 조건을 여러 개 적으면 모두 맞아야 합니다.
	 *
	 * YAML 예: 복사에 성공했고(removes나 adds가 있는) 항목의 item만 고른다
	 *   tool: filterList
	 *   with:
	 *     list: ${state.copied}
	 *     where: { success: true }
	 *     anyNotEmpty: [ item.removes, item.adds ]
	 *     pick: item
	 * </pre>
	 */
	@ReplaySafe
	@Tool(description = "목록에서 조건에 맞는 항목만 골라 돌려준다. where(필드: 값 - 같아야 함), notEmpty(모두 비어 있지 않아야 하는 필드들), empty(모두 비어 있어야 하는 필드들), "
		+ "anyNotEmpty(하나라도 비어 있지 않아야 하는 필드들), whereNot(필드: 값 - 같으면 뺌), notIn(필드: 다른 목록 - 거기 있으면 뺌, notInField로 다른 목록 항목의 필드를 고름, 쉼표로 이은 값은 나눔), notInText({text: 글, field: 필드, as: '({value}) 완료' 같은 모양} - 필드 값을 as의 {value}에 넣은 글이 text에 있으면 뺌)를 함께 적으면 모두 맞아야 한다. pick을 적으면 항목의 그 필드 값만 돌려준다. 필드는 a.b처럼 안쪽을 가리킬 수 있다.")
	public List<Object> filterList(
			@ToolParam(required = false, description = "거를 목록. 비었으면(없음) 빈 목록으로 봅니다") List<Object> list,
			@ToolParam(required = false, description = "필드 → 값. 그 필드의 값이 적은 값과 같은 항목만") Map<String, Object> where,
			@ToolParam(required = false, description = "이 필드들이 모두 비어 있지 않은 항목만") List<String> notEmpty,
			@ToolParam(required = false, description = "이 필드들이 모두 비어 있는 항목만") List<String> empty,
			@ToolParam(required = false, description = "이 필드들 가운데 하나라도 비어 있지 않은 항목만") List<String> anyNotEmpty,
			@ToolParam(required = false, description = "고른 항목에서 이 필드의 값만 돌려준다") String pick,
			@ToolParam(required = false, description = "필드 → 값. 그 필드의 값이 적은 값과 같은 항목은 뺀다") Map<String, Object> whereNot,
			@ToolParam(required = false, description = "필드 → 다른 목록. 그 필드의 값이 다른 목록에 있으면 뺀다(쉼표로 이은 값은 나눠 본다)") Map<String, Object> notIn,
			@ToolParam(required = false, description = "notIn의 다른 목록 항목이 맵일 때 볼 필드") String notInField,
			@ToolParam(required = false, description = "{text, field, as}. 항목의 field 값을 as의 {value}에 넣은 글이 text 안에 있으면 뺀다. as를 비우면 값 그대로 찾는다") Map<String, Object> notInText) {
		return DataLogic.filter(DataLogic.withoutMentioned(list, notInText), where, notEmpty, empty, anyNotEmpty, pick, whereNot, notIn, notInField);
	}

	/**
	 * <pre>
	 * 목록 여러 개를 거르고 이어 하나로 만듭니다(DataLogic.joinLists). 목록 안의 목록을 한 줄로 펼칠 때도 씁니다.
	 *
	 * YAML 예: 확인한 기록마다 들어 있는 결과 목록을 한 목록으로 펼친다
	 *   tool: joinLists
	 *   with:
	 *     parts:
	 *       - { list: "${state.walkChecks}", where: { success: true }, pick: result.results, spread: true }
	 * </pre>
	 */
	@ReplaySafe
	@Tool(description = "목록 여러 개를 하나로 이어 돌려준다. parts의 부분마다 list(목록), filterList와 같은 거르기(where, whereNot, notIn, notInField, notInText, pick), "
		+ "spread(true면 pick 값이 목록일 때 펼쳐 잇는다), fields(새 필드 → 원래 필드 경로. 항목을 이 필드들만 가진 새 맵으로 바꾼다), prefix(필드 → 값 앞에 붙일 글), wrap(항목을 이 이름의 필드에 넣는다), add(항목마다 붙일 필드 → 값)를 적는다. 부분은 적은 순서대로 잇는다.")
	public List<Object> joinLists(@ToolParam(description = "이을 부분 목록") List<Map<String, Object>> parts) {
		return DataLogic.joinLists(parts);
	}

	/**
	 * <pre>
	 * 목록의 항목마다 그 항목의 것만 다른 목록에서 골라 붙입니다(DataLogic.attachByKey).
	 * forEach로 항목을 하나씩 맡길 때, 반복마다 자료 전체가 아니라 자기 것만 넘기려는 것입니다.
	 *
	 * YAML 예: 항목마다 지난 결과에서 자기 것만 붙여 반복에 넘긴다(with에서는 ${item.target}, ${item.history}로 읽음)
	 *   tool: attachByKey
	 *   with:
	 *     items: ${state.targets}
	 *     wrap: target
	 *     attach:
	 *       - { as: history, list: "${state.allResults:}", field: id, patterns: ["{key}", "{key}-*"] }
	 *   save: targetsWithHistory
	 * </pre>
	 */
	@ReplaySafe
	@Tool(description = "items의 항목마다, attach에 적은 다른 목록에서 그 항목의 것만 골라 붙여 돌려준다. 결과 항목은 {idField: 항목 id, wrap: 원래 항목, as마다: 고른 목록}이고 맞는 것이 없으면 빈 목록이다. "
		+ "attach마다 as(붙일 이름), list(고를 목록), field(견줄 칸, a.b처럼 안쪽도 됨), patterns({key}는 항목 id, *는 아무 글자. 비우면 {key})를 적는다.")
	public List<Object> attachByKey(
			@ToolParam(required = false, description = "자료를 붙일 항목 목록") List<Object> items,
			@ToolParam(required = false, description = "항목에서 id를 읽을 칸(비우면 id)") String idField,
			@ToolParam(required = false, description = "원래 항목을 담을 이름(비우면 item)") String wrap,
			@ToolParam(description = "붙일 것 목록") List<Map<String, Object>> attach) {
		return DataLogic.attachByKey(items, idField, wrap, attach);
	}

	/**
	 * <pre>
	 * 바뀐 파일에 걸린 항목만 고릅니다(DataLogic.pickTouched). 고치고 나서 다시 확인할 때, 바뀐 것과 상관없는 항목까지 다시 돌지 않으려는 것입니다.
	 * 어디에 닿는지 모르는 파일이 바뀌었거나 바뀐 것을 모르면 모두 돌려줍니다.
	 *
	 * YAML 예: 바뀐 파일에 걸린 항목과 지난번에 통과하지 못한 항목만 다시 확인한다
	 *   tool: pickTouched
	 *   with:
	 *     items: ${state.targets}
	 *     changed: ${state.changes.changed:}
	 *     stripPrefix: [ work/ ]
	 *     links: [ { list: "${state.plan.changes:}", path: file, keys: targets } ]
	 *     mentionFields: [ target.note ]
	 *     recheck: { field: previous, result: result, passed: [ PASS ] }
	 * </pre>
	 */
	@ReplaySafe
	@SuppressWarnings("unchecked")
	@Tool(description = "바뀐 파일(changed)에 걸린 항목만 items에서 골라 돌려준다. links(파일과 id를 이은 목록: {list, path: 파일 칸, keys: id 칸})가 항목 id를 가리키거나, "
		+ "항목의 mentionFields 칸 글에 바뀐 파일 이름이 있거나, recheck({field: 지난 결과 목록 칸, result: 결과 칸, passed: [통과 값]})로 보아 지난 결과가 없거나 통과가 아닌 항목을 고른다. "
		+ "changed가 비었거나, 어디에도 걸리지 않는 바뀐 파일이 있으면 모두 돌려준다. 경로는 stripPrefix를 떼고 끝이 같으면 같은 파일로 본다.")
	public List<Object> pickTouched(
			@ToolParam(required = false, description = "고를 항목 목록") List<Object> items,
			@ToolParam(required = false, description = "항목에서 id를 읽을 칸(비우면 id)") String idField,
			@ToolParam(required = false, description = "바뀐 파일 경로 목록. 비면(빈 글자도) 모두 돌려준다") Object changed,
			@ToolParam(required = false, description = "바뀐 파일 경로 앞에서 뗄 글") List<Object> stripPrefix,
			@ToolParam(required = false, description = "파일과 id를 이은 목록들 {list, path, keys}") List<Map<String, Object>> links,
			@ToolParam(required = false, description = "바뀐 파일 이름을 찾을 항목의 칸(a.b처럼 안쪽도 됨)") List<Object> mentionFields,
			@ToolParam(required = false, description = "{field, result, passed}. 지난 결과가 없거나 통과가 아닌 것이 있는 항목도 고른다") Map<String, Object> recheck) {
		// 앞 step이 없어 ${...:}가 빈 글자로 오면 바뀐 것을 모른다는 뜻이라 빈 목록으로 봅니다
		List<Object> changedList = changed instanceof List ? (List<Object>) changed : new ArrayList<Object>();
		return DataLogic.pickTouched(items, idField, changedList, stripPrefix, links, mentionFields, recheck);
	}

	/**
	 * <pre>
	 * 값(목록이면 그 항목들, 하나면 그 값)에 expected와 같은 것이 있는지 봅니다. 있으면 true, 없으면 false입니다.
	 * 없는 것도 정상 결과라서 실패로 돌려주지 않습니다. TOOL step은 이 값을 routes로 받아 갈 곳을 나눕니다.
	 *
	 * YAML 예: 시나리오 가운데 FAIL이 하나라도 있으면 고치러 간다
	 *   tool: containsValue
	 *   with: { value: "${state.verification.scenarios}", field: result, expected: FAIL }
	 *   routes: { "true": 고치는step, "false": 사람에게묻는step }
	 * 예전에는 없으면 실패로 돌려주고 onFailure로 나눴습니다. 그러면 "FAIL 없음"처럼 좋은 결과도 실행 이력에 실패로 남았습니다(2026-11-24).
	 * </pre>
	 */
	@ReplaySafe
	@Tool(description = "value(목록이면 항목마다, 하나면 그 값)에 expected와 같은 것이 있으면 true, 없으면 false를 돌려준다. field를 적으면 항목의 그 필드를 본다.")
	public boolean containsValue(
			@ToolParam(required = false, description = "볼 값이나 목록") Object value,
			@ToolParam(description = "찾을 값") String expected,
			@ToolParam(required = false, description = "항목에서 볼 필드(a.b처럼 안쪽도 됨)") String field) {
		return DataLogic.containsValue(value, expected, field);
	}

	/**
	 * <pre>
	 * 값을 글자로 그대로 돌려줍니다. TOOL step이 그 글자를 routes의 이름으로 받아 갈 곳을 나눕니다.
	 * 여러 값으로 갈리는 분기를 containsValue step 여러 개 대신 step 하나로 적으려는 것입니다.
	 * 값이 비었으면 empty를 돌려줍니다(empty도 비었으면 빈 글자). routes에 없는 값이면 step이 실패해 onFailure로 갑니다.
	 *
	 * YAML 예: 설계 승인에서 고른 검증 수준으로 갈 곳을 나눈다
	 *   tool: routeValue
	 *   with: { value: "${state.designApproval.decision:}" }
	 *   routes: { "승인(개발진행, 서버 검증)": step40, "승인(개발진행, 기본 검증)": step19 }
	 *   onFailure: step40
	 * </pre>
	 */
	@ReplaySafe
	@Tool(description = "value를 글자로 그대로 돌려준다(비었으면 empty). TOOL step이 그 값을 routes 이름으로 받아 갈 곳을 나눈다.")
	public String routeValue(
			@ToolParam(required = false, description = "갈 곳을 고를 값") Object value,
			@ToolParam(required = false, description = "값이 비었을 때 돌려줄 글자") String empty) {
		String text = value == null ? "" : String.valueOf(value).trim();
		if (text.isEmpty()) {
			return empty == null ? "" : empty;
		}
		return text;
	}

	/**
	 * <pre>
	 * 지난 목록에 이번 목록을 key 필드 값으로 겹쳐 돌려줍니다(규칙은 DataLogic.mergeByKey 참고).
	 * Agent가 이번에 확인한 것만 답해도 지난 결과가 사라지지 않게, 저장해 둔 목록에 쌓을 때 씁니다.
	 * 아무것도 넘기지 않으면 빈 목록이라, 쌓아 둔 것을 비울 때도 씁니다.
	 * overlay가 true면 같은 key의 항목을 통째로 바꾸지 않고, 이번 항목에 적힌 필드만 지난 항목 위에 덮어씁니다(나머지 필드는 지난 값이 남음).
	 * 항목 일부(예: 판정 칸)만 고칠 때 쓰고, 안 적으면 전처럼 통째로 바꿉니다.
	 *
	 * YAML 예: 이번 검증 결과를 지난 결과에 쌓는다
	 *   tool: mergeByKey
	 *   with: { previous: "${state.allResults:}", current: "${state.round.items}", key: id, mark: carried }
	 *   save: allResults
	 * </pre>
	 */
	@ReplaySafe
	@Tool(description = "previous 목록에 current 목록을 key 필드 값으로 겹쳐 돌려준다. 같은 key는 current 항목으로 바뀌고, current에 없는 항목은 남고, 새 key는 뒤에 붙는다. "
		+ "mark를 적으면 항목마다 이번에 없어서 남긴 것인지 true/false로 적는다. overlay가 true면 같은 key의 항목을 통째로 바꾸지 않고 이번 항목에 적힌 필드만 지난 항목 위에 덮어쓴다. 아무것도 넘기지 않으면 빈 목록이다.")
	public List<Object> mergeByKey(
			@ToolParam(required = false, description = "지난 목록. 처음이면 비움") Object previous,
			@ToolParam(required = false, description = "이번 목록") Object current,
			@ToolParam(description = "같은 항목인지 가리는 필드(a.b처럼 안쪽도 됨)") String key,
			@ToolParam(required = false, description = "지난 것을 남겼는지 적을 필드 이름") String mark,
			@ToolParam(required = false, description = "true면 같은 key의 항목에서 이번 항목에 적힌 필드만 덮어쓴다(나머지는 지난 값이 남음). 기본은 통째로 바꿈") Boolean overlay) {
		// 값이 없으면 Workflow에서 빈 글자로 오므로, 목록이 아닌 빈 값은 빈 목록으로 봅니다.
		List<Object> items = new ArrayList<>();
		if (current instanceof List<?> list) {
			items.addAll(list);
		} else if (current != null && !current.toString().isBlank()) {
			throw new IllegalArgumentException("current는 목록이어야 합니다: " + current);
		}
		return DataLogic.mergeByKey(previous, items, key, mark, Boolean.TRUE.equals(overlay));
	}

	/**
	 * <pre>
	 * 기대 목록에는 있는데 대상 목록에 없는 key마다 기본 항목을 더해 돌려줍니다(규칙은 DataLogic.addMissing 참고).
	 * 어느 항목이 빠졌는지 사람이나 Agent가 고르지 않고, 빠진 것을 기계로 채울 때 씁니다.
	 *
	 * YAML 예: 판정이 하나도 없는 기준을 '확인하지 않음'으로 채운다
	 *   tool: addMissing
	 *   with:
	 *     list: ${state.results:}
	 *     expected: ${state.criteria}
	 *     key: id
	 *     template: { result: BLOCKED }
	 *     copy: { task: text }
	 *   save: results
	 * </pre>
	 */
	@ReplaySafe
	@Tool(description = "expected(기대 목록)의 항목 가운데 list(대상 목록)에 같은 key가 없는 것마다 기본 항목을 더해 돌려준다. 대상 항목은 그대로 앞에 두고 빠진 항목을 뒤에 붙인다. "
		+ "기본 항목은 key 필드(값은 기대 항목의 값), template(고정 필드 → 값), copy(대상필드 → 기대필드)로 만든다. expectedKey를 적으면 기대 항목에서 그 필드로 key 값을 읽는다. 목록이 비었으면 빈 목록으로 본다.")
	public List<Object> addMissing(
			@ToolParam(required = false, description = "대상 목록. 처음이면 비움") Object list,
			@ToolParam(required = false, description = "기대 목록(이 key들이 대상 목록에 있어야 함)") Object expected,
			@ToolParam(description = "대상 항목에서 같은 항목인지 가리는 필드") String key,
			@ToolParam(required = false, description = "기대 항목에서 key에 해당하는 필드. 비우면 key와 같음") String expectedKey,
			@ToolParam(required = false, description = "더하는 항목에 적을 고정 필드(필드 → 값)") Map<String, Object> template,
			@ToolParam(required = false, description = "기대 항목에서 옮겨 올 필드(대상필드 → 기대필드)") Map<String, Object> copy) {
		return DataLogic.addMissing(list, expected, key, expectedKey, template, copy);
	}

	/**
	 * <pre>
	 * 목록의 항목을 필드 값별로 셉니다. 템플릿은 목록 길이를 셀 수 없어서, 개수를 적는 문서는 이 값을 먼저 만듭니다.
	 * 돌려주는 값은 {total: 전체 수, by: {값: 수}}입니다. values에 적은 값은 하나도 없어도 0으로 나옵니다.
	 * 필드가 비어 있는 항목은 total에만 셉니다.
	 *
	 * YAML 예:
	 *   tool: countBy
	 *   with: { list: "${state.results:}", field: result, values: [ PASS, FAIL ] }
	 *   save: resultStats
	 * </pre>
	 */
	@ReplaySafe
	@Tool(description = "목록의 항목을 field 값별로 세어 {total, by: {값: 수}}를 돌려준다. values에 적은 값은 없어도 0으로 적는다. 목록이 비었으면 total은 0이다.")
	public Map<String, Object> countBy(
			@ToolParam(required = false, description = "셀 목록") List<Object> list,
			@ToolParam(description = "값을 볼 필드(a.b처럼 안쪽도 됨)") String field,
			@ToolParam(required = false, description = "없어도 0으로 적을 값들") List<String> values) {
		return DataLogic.countBy(list, field, values);
	}

	/** 같은 것을 여러 번 판정한 목록에서 key마다 하나만 남깁니다(DataLogic.pickByKey). */
	@ReplaySafe
	@Tool(description = "목록에서 key 필드 값이 같은 항목마다 하나만 남겨 돌려준다. field 값이 order에서 앞선 항목을 고르고, 순서가 같으면 먼저 나온 항목이다. "
		+ "order에 없는 값은 맨 뒤로 본다. 목록이 비었으면 빈 목록이다.")
	public List<Object> pickByKey(
			@ToolParam(required = false, description = "항목 목록") List<Object> list,
			@ToolParam(description = "같은 항목인지 가리는 필드(a.b처럼 안쪽도 됨)") String key,
			@ToolParam(description = "견줄 값이 있는 필드(a.b처럼 안쪽도 됨)") String field,
			@ToolParam(description = "먼저 고를 값부터 적은 순서") List<String> order) {
		return DataLogic.pickByKey(list, key, field, order);
	}

	/** 줄 실행 기록을 key마다 PASS, FAIL, BLOCKED 하나로 모읍니다(DataLogic.judgeLines). */
	@ReplaySafe
	@Tool(description = "차례로 실행한 줄 기록({item, result{done, matched, observed, problem}, error, success}) 목록을 key 필드 값(쉼표로 여러 개를 적으면 각각)마다 판정 하나 {id, task, result(PASS|FAIL|BLOCKED), steps, evidence, blockedReason}로 모은다. "
		+ "다르게 나온 줄이 있으면 FAIL, 모두 하고 모두 맞으면 PASS, 그 밖은 BLOCKED다. omitBlocked가 true면 BLOCKED는 뺀다. "
		+ "prepareField와 prepareValue를 주면 그 값인 줄은 준비 줄이라 어긋나도 FAIL이 아니라 BLOCKED이고, 나머지 확인 줄이 하나도 없는 항목도 BLOCKED다. expected는 확인 줄의 item.expect를 모은 글이다. "
		+ "quotesOnScreen이 true면 확인 줄 item.expect의 따옴표 문구가 result.observed에 없을 때 그 줄은 BLOCKED다(result.otherObserved는 화면 관측이 아니다).")
	public List<Object> judgeLines(
			@ToolParam(required = false, description = "줄 기록") List<Object> lines,
			@ToolParam(description = "같은 항목인지 가리는 필드(예: item.behavior)") String key,
			@ToolParam(required = false, description = "true면 BLOCKED 항목은 뺀다") Boolean omitBlocked,
			@ToolParam(required = false, description = "준비 줄인지 적힌 필드(예: item.kind)") String prepareField,
			@ToolParam(required = false, description = "준비 줄을 뜻하는 값") String prepareValue,
			@ToolParam(required = false, description = "true면 확인 줄 item.expect의 따옴표 문구가 result.observed(화면 관측)에 없을 때 그 줄을 확인하지 못한 줄로 본다") Boolean quotesOnScreen) {
		return DataLogic.judgeLines(lines, key, Boolean.TRUE.equals(omitBlocked), prepareField, prepareValue, Boolean.TRUE.equals(quotesOnScreen));
	}

	/**
	 * <pre>
	 * 규칙들을 확인하고 {ok, route, problems, text, feedback}을 돌려줍니다(모양은 DataLogic.checkResult 참고).
	 * route는 걸린 것이 없으면 ok, 있으면 problem이라 step의 routes로 바로 길을 나눌 수 있습니다.
	 * 걸린 것이 있어도 Tool은 성공입니다(걸린 내용을 문서에 넣거나 Agent에게 되돌려 주는 것은 Workflow가 정합니다).
	 * 규칙을 잘못 적었으면(모르는 rule) 실패입니다({success: false, message}).
	 *
	 * YAML 예:
	 *   tool: checkData
	 *   with:
	 *     rules:
	 *       - rule: unique
	 *         list: ${state.analysis.targets}
	 *         field: path
	 *         message: 같은 파일이 변경 대상에 두 번 들어 있습니다
	 *       - rule: filesExist
	 *         list: ${state.analysis.targets}
	 *         where: { changeType: 수정 }
	 *         field: path
	 *         message: 수정이라고 했는데 없는 파일입니다
	 * </pre>
	 */
	@ReplaySafe(read = { "rules" })
	@Tool(description = "규칙들로 값을 맞춰 보고 {ok, route(ok|problem), problems, text, feedback, notices}를 돌려준다. 규칙마다 rule(unique: 값이 서로 달라야 함, allIn: 값이 모두 inList 안에 있어야 함, "
		+ "filesExist: 그 경로에 파일이 있어야 함, filesAbsent: 없어야 함, notEmpty: 항목마다 field가 비어 있지 않아야 함, containedIn: 항목마다 field 값이 inText 글 안에 그대로 있어야 함, notContainedIn: field 값을 as의 {value}에 넣은 글이 inText에 있으면 걸림, none: where에 맞는 항목이 없어야 함), notice(true면 걸려도 문제가 아니라 notices에만 담음), "
		+ "list(볼 목록), where(볼 항목의 조건), field(값으로 볼 필드), inList/inField(allIn에서 견줄 쪽), inText(containedIn·notContainedIn에서 찾을 글이나 글 목록), as(notContainedIn에서 찾을 글 모양), label(걸린 항목을 보일 필드), message(걸렸을 때 보여 줄 말)를 적는다.")
	public Map<String, Object> checkData(@ToolParam(description = "규칙 목록") List<Map<String, Object>> rules) {
		try {
			List<String> problems = new ArrayList<>();
			List<String> notices = new ArrayList<>();
			DataLogic.checkAll(rules, new DataLogic.FileCheck() {
				@Override
				public boolean exists(String path) {
					return DataTool.this.fileTool.isFileExist(path);
				}
			}, problems, notices);
			return DataLogic.checkResult(problems, notices);
		} catch (IllegalArgumentException e) {
			Map<String, Object> result = new LinkedHashMap<>();
			result.put("success", false);
			result.put("message", e.getMessage());
			return result;
		}
	}

}
