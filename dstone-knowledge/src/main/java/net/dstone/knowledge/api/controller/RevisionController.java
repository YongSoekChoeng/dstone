package net.dstone.knowledge.api.controller;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import net.dstone.knowledge.common.exception.ApiException;
import net.dstone.knowledge.api.service.CallGraphService;
import net.dstone.knowledge.api.service.ColumnConditionService;
import net.dstone.knowledge.api.service.DiagnosticService;
import net.dstone.knowledge.api.service.DiffService;
import net.dstone.knowledge.api.service.FeatureService;
import net.dstone.knowledge.api.service.ImpactService;
import net.dstone.knowledge.api.service.RevisionService;
import net.dstone.knowledge.api.service.SourceService;
import net.dstone.knowledge.api.service.SymbolService;
import net.dstone.knowledge.api.service.ProgramService;
import net.dstone.knowledge.api.service.StructureService;
import net.dstone.knowledge.api.service.UnusedService;

/**
 * <pre>
 * 리비전 API입니다. 분석 결과를 리비전 단위로 조회하고 지웁니다.
 * </pre>
 */
@RestController
@RequestMapping("/api/revisions")
public class RevisionController {

	@Autowired
	private RevisionService revisionService;

	@Autowired
	private SymbolService symbolService;

	@Autowired
	private CallGraphService callGraphService;

	@Autowired
	private ImpactService impactService;

	@Autowired
	private FeatureService featureService;

	@Autowired
	private ColumnConditionService columnConditionService;

	@Autowired
	private SourceService sourceService;

	@Autowired
	private DiffService diffService;

	@Autowired
	private DiagnosticService diagnosticService;

	@Autowired
	private UnusedService unusedService;

	@Autowired
	private StructureService structureService;

	@Autowired
	private ProgramService programService;

	/**
	 * <pre>
	 * 현행 구조: 계층별 개수(노드 맵과 같은 기준), 업무 영역별 규모, 화면 · 진입점 종류, 신뢰도.
	 * 프로젝트 화면의 첫 탭이 이것 하나로 그려집니다.
	 * </pre>
	 */
	@GetMapping("/{revisionId}/structure")
	public Map<String, Object> getStructure(@PathVariable("revisionId") long revisionId) {
		return structureService.getStructure(revisionId);
	}

	/**
	 * <pre>
	 * 프로그램 목록: 진입점마다 요청하는 화면, 닿는 메소드 · SQL 수, 쓰는 테이블과 C / R / U / D, 가장 약한 길의 신뢰도.
	 * q 는 주소 · 처리 메소드에 포함 조건, area 는 업무 영역, table 은 그 테이블을 쓰는 프로그램만입니다.
	 * </pre>
	 */
	@GetMapping("/{revisionId}/programs")
	public Map<String, Object> getPrograms(@PathVariable("revisionId") long revisionId
			, @RequestParam(name = "q", required = false) String q
			, @RequestParam(name = "area", required = false) String area
			, @RequestParam(name = "table", required = false) String table
			, @RequestParam(name = "page", defaultValue = "1") int page
			, @RequestParam(name = "size", defaultValue = "50") int size) {
		return programService.getPrograms(revisionId, q, area, table, page, size);
	}

	/**
	 * <pre>
	 * 테이블 CRUD: 테이블마다 C / R / U / D 하는 프로그램 수, 그 테이블을 쓰는 SQL 수, 쓰는 업무 영역.
	 * q 는 테이블 이름 포함 조건, crud 는 그 글자(C / R / U / D)가 있는 테이블만입니다.
	 * </pre>
	 */
	@GetMapping("/{revisionId}/programs/tables")
	public Map<String, Object> getProgramTables(@PathVariable("revisionId") long revisionId
			, @RequestParam(name = "q", required = false) String q
			, @RequestParam(name = "crud", required = false) String crud
			, @RequestParam(name = "page", defaultValue = "1") int page
			, @RequestParam(name = "size", defaultValue = "50") int size) {
		return programService.getTables(revisionId, q, crud, page, size);
	}

	/** 리비전 조회: 상태, 단계별 진행 상태, Job 목록, 스캔한 파일 요약 */
	@GetMapping("/{revisionId}")
	public Map<String, Object> getRevision(@PathVariable("revisionId") long revisionId) {
		return revisionService.getRevision(revisionId);
	}

	/**
	 * <pre>
	 * 스캔한 파일 목록. language/fileType/encoding은 일치 조건, path는 포함 조건입니다.
	 * roleGroup/roleKind는 개요 "파일 구성" 표의 구분(SCREEN/JAVA/SQL/CONFIG/OTHER)과 종류(Java면 계층, 나머지는 쓰임새)입니다.
	 * </pre>
	 */
	@GetMapping("/{revisionId}/files")
	public Map<String, Object> getFileList(@PathVariable("revisionId") long revisionId
			, @RequestParam(name = "language", required = false) String language
			, @RequestParam(name = "fileType", required = false) String fileType
			, @RequestParam(name = "encoding", required = false) String encoding
			, @RequestParam(name = "path", required = false) String path
			, @RequestParam(name = "roleGroup", required = false) String roleGroup
			, @RequestParam(name = "roleKind", required = false) String roleKind
			, @RequestParam(name = "page", defaultValue = "1") int page
			, @RequestParam(name = "size", defaultValue = "50") int size) {
		return revisionService.getFileList(revisionId, language, fileType, encoding, path, roleGroup, roleKind, page, size);
	}

	/** 타입 목록. kind와 layer는 일치 조건, name은 전체 이름에 포함 조건입니다. */
	@GetMapping("/{revisionId}/symbols")
	public Map<String, Object> getTypeList(@PathVariable("revisionId") long revisionId
			, @RequestParam(name = "kind", required = false) String kind
			, @RequestParam(name = "layer", required = false) String layer
			, @RequestParam(name = "name", required = false) String name
			, @RequestParam(name = "page", defaultValue = "1") int page
			, @RequestParam(name = "size", defaultValue = "50") int size) {
		return symbolService.getTypeList(revisionId, kind, layer, name, page, size);
	}

	/** 타입 하나: 메소드, 필드, 애노테이션, 나가는 참조 */
	@GetMapping("/{revisionId}/symbols/{symbolId}")
	public Map<String, Object> getType(@PathVariable("revisionId") long revisionId, @PathVariable("symbolId") String symbolId) {
		return symbolService.getType(revisionId, symbolId);
	}

	/** 진입점 목록. type은 일치 조건(HTTP / SERVLET / MAIN / SCHEDULED / LISTENER / THREAD / JSP), path는 주소에 포함 조건입니다. */
	@GetMapping("/{revisionId}/endpoints")
	public Map<String, Object> getEndpointList(@PathVariable("revisionId") long revisionId
			, @RequestParam(name = "type", required = false) String type
			, @RequestParam(name = "path", required = false) String path
			, @RequestParam(name = "page", defaultValue = "1") int page
			, @RequestParam(name = "size", defaultValue = "50") int size) {
		return revisionService.getEndpointList(revisionId, type, path, page, size);
	}

	/**
	 * <pre>
	 * 적용 진단: 어디가 안 이어졌는지와, 그것을 규칙(RULE) · jar(CLASSPATH) · 설정(SETTING) · 소스 보충(SOURCE) · 개발(DEVELOP)
	 * 가운데 무엇으로 풀지를 항목별로 돌려줍니다.
	 * </pre>
	 */
	@GetMapping("/{revisionId}/diagnostics")
	public Map<String, Object> getDiagnostics(@PathVariable("revisionId") long revisionId) {
		return diagnosticService.diagnose(revisionId);
	}

	/**
	 * <pre>
	 * 미사용 분석: 있지만 아무도 쓰지 않는 테이블 · SQL · 클래스 · 메소드 · 화면의 종류별 건수(확실 / 추정)
	 * </pre>
	 */
	@GetMapping("/{revisionId}/unused")
	public Map<String, Object> getUnusedSummary(@PathVariable("revisionId") long revisionId) {
		return unusedService.getSummary(revisionId);
	}

	/**
	 * <pre>
	 * 미사용 목록 한 종류. kind 는 TABLE / SQL / TYPE / METHOD / SCREEN, grade 는 CERTAIN / LIKELY(비우면 둘 다),
	 * q 는 이름 · 경로 · 한글명에 포함 조건, area 는 업무 영역(행의 area, 현행 구조와 같은 규칙)입니다.
	 * 응답의 areas 는 영역별 건수입니다.
	 * </pre>
	 */
	@GetMapping("/{revisionId}/unused/{kind}")
	public Map<String, Object> getUnusedList(@PathVariable("revisionId") long revisionId, @PathVariable("kind") String kind
			, @RequestParam(name = "grade", required = false) String grade
			, @RequestParam(name = "q", required = false) String q
			, @RequestParam(name = "area", required = false) String area
			, @RequestParam(name = "page", defaultValue = "1") int page
			, @RequestParam(name = "size", defaultValue = "50") int size) {
		return unusedService.getList(revisionId, kind, grade, q, area, page, size);
	}

	/**
	 * <pre>
	 * 풀지 못한 참조를 원인(못 찾은 기호) · 파일 · 이름별로 묶어 셉니다.
	 * status는 UNRESOLVED(기본) / HEURISTIC / IGNORED, refKind는 비우면 모든 종류입니다.
	 * reasonKey(이유 첫 문장의 md5, /revisions/{id} 의 unresolvedReasons 에 있음) · cause · causeKey(원인의 md5) · name · fileId는 일치 조건, path는 포함 조건입니다.
	 * </pre>
	 */
	@GetMapping("/{revisionId}/unresolved/groups")
	public Map<String, Object> getUnresolvedGroups(@PathVariable("revisionId") long revisionId
			, @RequestParam(name = "status", required = false) String status
			, @RequestParam(name = "refKind", required = false) String refKind
			, @RequestParam(name = "reasonKey", required = false) String reasonKey
			, @RequestParam(name = "cause", required = false) String cause
			, @RequestParam(name = "causeKey", required = false) String causeKey
			, @RequestParam(name = "name", required = false) String name
			, @RequestParam(name = "fileId", required = false) Long fileId
			, @RequestParam(name = "path", required = false) String path
			, @RequestParam(name = "limit", defaultValue = "30") int limit) {
		return revisionService.getUnresolvedGroups(revisionId, status, refKind, reasonKey, cause, causeKey, name, fileId, path, limit);
	}

	/** 풀지 못한 참조 한 건씩(파일 · 줄 · 호출식 · 이유). 조건은 /unresolved/groups와 같습니다. */
	@GetMapping("/{revisionId}/unresolved")
	public Map<String, Object> getUnresolvedList(@PathVariable("revisionId") long revisionId
			, @RequestParam(name = "status", required = false) String status
			, @RequestParam(name = "refKind", required = false) String refKind
			, @RequestParam(name = "reasonKey", required = false) String reasonKey
			, @RequestParam(name = "cause", required = false) String cause
			, @RequestParam(name = "causeKey", required = false) String causeKey
			, @RequestParam(name = "name", required = false) String name
			, @RequestParam(name = "fileId", required = false) Long fileId
			, @RequestParam(name = "path", required = false) String path
			, @RequestParam(name = "page", defaultValue = "1") int page
			, @RequestParam(name = "size", defaultValue = "50") int size) {
		return revisionService.getUnresolvedList(revisionId, status, refKind, reasonKey, cause, causeKey, name, fileId, path, page, size);
	}

	/** 메소드 찾기. owner는 타입 전체 이름에 포함 조건, name은 메소드 이름 일치 조건입니다. */
	@GetMapping("/{revisionId}/methods")
	public Map<String, Object> getMethodList(@PathVariable("revisionId") long revisionId
			, @RequestParam(name = "owner", required = false) String owner
			, @RequestParam(name = "name", required = false) String name
			, @RequestParam(name = "page", defaultValue = "1") int page
			, @RequestParam(name = "size", defaultValue = "50") int size) {
		return callGraphService.getMethodList(revisionId, owner, name, page, size);
	}

	/** 이 메소드를 부르는 쪽. depth만큼 거슬러 올라갑니다(최대 50). */
	@GetMapping("/{revisionId}/methods/{methodId}/callers")
	public Map<String, Object> getCallers(@PathVariable("revisionId") long revisionId, @PathVariable("methodId") String methodId
			, @RequestParam(name = "depth", defaultValue = "1") int depth
			, @RequestParam(name = "includePossible", defaultValue = "true") boolean includePossible) {
		return callGraphService.getCallers(revisionId, methodId, depth, includePossible);
	}

	/** 이 메소드가 부르는 쪽. depth만큼 따라 내려갑니다(최대 50). */
	@GetMapping("/{revisionId}/methods/{methodId}/callees")
	public Map<String, Object> getCallees(@PathVariable("revisionId") long revisionId, @PathVariable("methodId") String methodId
			, @RequestParam(name = "depth", defaultValue = "1") int depth
			, @RequestParam(name = "includePossible", defaultValue = "true") boolean includePossible
			, @RequestParam(name = "includeExternal", defaultValue = "false") boolean includeExternal) {
		return callGraphService.getCallees(revisionId, methodId, depth, includePossible, includeExternal);
	}

	/**
	 * <pre>
	 * 컬럼 하나의 값에 따라 동작이 갈리는 곳: 그 컬럼을 고정값과 견주는 SQL 줄과, 그 값을 읽는 Java 줄. column 은 테이블.컬럼
	 * </pre>
	 */
	@GetMapping("/{revisionId}/column-conditions")
	public Map<String, Object> getColumnConditions(@PathVariable("revisionId") long revisionId, @RequestParam(name = "column") String column) {
		return columnConditionService.getConditions(revisionId, column);
	}

	/**
	 * <pre>
	 * 기능 한 묶음: 화면 파일 경로나 주소에서 시작해 그 기능의 화면, 주소, 메소드, SQL을 모읍니다(팝업 화면 포함).
	 * 새 기능을 설계할 때 본뜰 기존 기능 하나를 통째로 보려는 것입니다. entry 는 여러 개 줄 수 있습니다.
	 * </pre>
	 */
	@GetMapping("/{revisionId}/feature")
	public Map<String, Object> getFeature(@PathVariable("revisionId") long revisionId
			, @RequestParam(name = "entry") List<String> entries) {
		return featureService.getFeature(revisionId, entries);
	}

	/** 리비전과 거기에 딸린 분석 결과를 모두 지웁니다. 되돌릴 수 없습니다. */
	@DeleteMapping("/{revisionId}")
	public Map<String, Object> deleteRevision(@PathVariable("revisionId") long revisionId) {
		revisionService.deleteRevision(revisionId);
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("revisionId", revisionId);
		result.put("deleted", Boolean.TRUE);
		return result;
	}

	/**
	 * <pre>
	 * 리비전 비교: 기준(앞) 리비전과 견주어 달라진 파일, 타입, 메소드, 진입점, SQL statement, 테이블 사용, 호출을 돌려줍니다.
	 *   - base: 기준 리비전. 없으면 증분 분석의 기준 리비전, 그것도 없으면 같은 프로젝트의 바로 앞 리비전
	 *   - kinds: 볼 종류를 쉼표로(FILE,TYPE,METHOD,ENDPOINT,STATEMENT,TABLE_USE,CALL). 없으면 전부
	 *   - limit: 종류마다 돌려줄 최대 건수(기본 200, 최대 2000). 0이면 건수만
	 * </pre>
	 */
	@GetMapping("/{revisionId}/diff")
	public Map<String, Object> getDiff(@PathVariable("revisionId") long revisionId
			, @RequestParam(name = "base", required = false) Long base
			, @RequestParam(name = "kinds", required = false) String kinds
			, @RequestParam(name = "limit", required = false) Integer limit) {
		java.util.List<String> kindList = new java.util.ArrayList<String>();
		if (kinds != null && kinds.trim().length() > 0) {
			kindList.addAll(java.util.Arrays.asList(kinds.split(",")));
		}
		return diffService.getDiff(revisionId, base, kindList, limit);
	}

	/**
	 * <pre>
	 * 영향도 분석: 이것을 고치면 닿는 메소드, 진입점(주소), 화면을 한 번에 돌려줍니다.
	 * 진입점과 화면마다 그렇게 판단한 근거 길(chain)이 붙습니다.
	 * 대상은 여섯 가운데 하나만 줍니다.
	 *   - table: 테이블 이름. access=READ / WRITE로 읽는 쪽이나 쓰는 쪽만 볼 수 있습니다(기본 ALL).
	 *   - column: 테이블.컬럼. 그 컬럼을 쓰는 SQL에서 출발합니다. access 도 씁니다.
	 *   - statement: SQL statement 이름(네임스페이스.id 또는 id)
	 *   - type: 타입 전체 이름. 그 타입의 모든 메소드에서 출발합니다.
	 *   - methodId: 메소드 ID
	 *   - changedSince: 기준 리비전 번호(또는 auto = 앞 리비전). 그 리비전과 견줘 바뀐 메소드 · SQL에서 출발합니다.
	 * depth: 몇 단계까지 거슬러 올라갈지. 비우면 끝까지 올라갑니다(최대 50).
	 * </pre>
	 */
	@GetMapping("/{revisionId}/impact")
	public Map<String, Object> getImpact(@PathVariable("revisionId") long revisionId
			, @RequestParam(name = "table", required = false) String table
			, @RequestParam(name = "column", required = false) String column
			, @RequestParam(name = "statement", required = false) String statement
			, @RequestParam(name = "type", required = false) String type
			, @RequestParam(name = "methodId", required = false) String methodId
			, @RequestParam(name = "changedSince", required = false) String changedSince
			, @RequestParam(name = "access", required = false) String access
			, @RequestParam(name = "depth", required = false) Integer depth
			, @RequestParam(name = "includePossible", defaultValue = "true") boolean includePossible) {
		String[] kinds = { "TABLE", "COLUMN", "STATEMENT", "TYPE", "METHOD", "CHANGES" };
		String[] values = { table, column, statement, type, methodId, changedSince };
		String targetKind = null;
		String target = null;
		for (int i = 0; i < values.length; i++) {
			if (values[i] != null && values[i].trim().length() > 0) {
				if (targetKind != null) {
					throw ApiException.badRequest("대상은 table / column / statement / type / methodId / changedSince 가운데 하나만 줍니다.");
				}
				targetKind = kinds[i];
				target = values[i];
			}
		}
		if (targetKind == null) {
			throw ApiException.badRequest("대상이 없습니다. table / column / statement / type / methodId / changedSince 가운데 하나를 주세요.");
		}
		return impactService.getImpact(revisionId, targetKind, target, access, depth, includePossible);
	}

	/**
	 * <pre>
	 * 소스 몇 줄. 영향도 화면의 [왜?]가 근거 관계가 적힌 줄을 보여 줄 때 씁니다.
	 * line 앞뒤로 around 줄(0 ~ 6)을 돌려줍니다. 분석한 뒤에 파일이 바뀌었으면 changed = true 입니다.
	 * </pre>
	 */
	@GetMapping("/{revisionId}/files/{fileId}/lines")
	public Map<String, Object> getSourceLines(@PathVariable("revisionId") long revisionId, @PathVariable("fileId") long fileId
			, @RequestParam(name = "line") int line
			, @RequestParam(name = "around", defaultValue = "2") int around) {
		return impactService.getSourceLines(revisionId, fileId, line, around);
	}


	/**
	 * <pre>
	 * 분석한 파일의 원문. path 는 프로젝트 루트 기준 상대 경로, from ~ to 는 줄 범위(생략하면 처음부터 끝까지, 최대 3000줄)입니다.
	 * 원문은 저장하지 않고 분석한 프로젝트 폴더에서 읽습니다. 분석한 뒤에 파일이 바뀌었으면 changed = true 입니다.
	 * </pre>
	 */
	@GetMapping("/{revisionId}/source")
	public Map<String, Object> getSource(@PathVariable("revisionId") long revisionId
			, @RequestParam(name = "path") String path
			, @RequestParam(name = "from", defaultValue = "0") int from
			, @RequestParam(name = "to", defaultValue = "0") int to) {
		return sourceService.getSource(revisionId, path, from, to);
	}

}
