package net.dstone.ai.tools.remediation;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Autowired;

import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.common.annotation.AiTool;
import net.dstone.ai.tools.build.BuildCheckTool;

/**
 * <pre>
 * 조치 전의 기준선을 만들고(compileBaseline), 조치 뒤에 빌드·재점검으로 확인하는(verifyChanges) Tool입니다.
 * 작업 사본에서 정해 준 확인 명령을 돌리기도 합니다(runCheckCommand).
 *
 * 모두 받은 명령을 실행하므로 @ReplaySafe를 붙이지 않습니다. stepOnly라서 TOOL step에서만 부릅니다.
 * 원본 소스는 읽기만 합니다. 명령은 outputDir 아래에 만든 작업 사본에서 돌립니다.
 * 명령 안의 {workDir}(작업 사본), {scanDir}(재점검 결과 폴더), {sourceRoot}(원본)는 실제 경로로 바꿉니다.
 * YAML에 바로 적을 때는 ${...}가 Workflow 표현식이므로 중괄호만 쓰는 모양으로 적습니다.
 * </pre>
 */
@AiTool(stepOnly = true)
public class RemediationCheckTool {

	private static final double DEFAULT_MAX_ERROR_RATIO = 0.05;
	private static final long DEFAULT_TIMEOUT_SECONDS = 1800;
	/** 결과에 담는 오류 줄, 새로 생긴 건의 최대 개수. 전체는 파일에 있습니다. */
	private static final int MAX_LINES = 20;
	private static final int MAX_LINE_CHARS = 300;
	private static final int MAX_ADDED = 10;

	private static final String OK = "ok";
	private static final String LOW_TRUST = "lowTrust";
	private static final String PROBLEM = "problem";
	private static final String SKIPPED = "skipped";

	private final ObjectMapper objectMapper = new ObjectMapper();

	@Autowired
	private BuildCheckTool buildCheckTool;

	/**
	 * <pre>
	 * YAML 예:
	 *   tool: compileBaseline
	 *   with: { sourceRoot: "${state.sourceRoot}", outputDir: "${input}/remediation/baseline",
	 *           buildCommand: "${state.request.build}", outputPaths: "${state.request.outputs}" }
	 *   routes: { ok: 다음step, lowTrust: 승인step }
	 *
	 * buildCommand가 있으면 작업 사본(outputDir/work)에서 빌드하고, 상대경로 outputPaths는 그 사본 기준입니다.
	 * 없으면 원본의 빌드 결과만 봅니다. lowTrust가 되는 경우:
	 *   - 빌드 결과가 소스보다 오래됐다
	 *   - 오류 난 소스 파일의 비율이 기준을 넘었다
	 *   - 빌드가 실패했는데 어느 파일 때문인지 알 수 없다
	 *   - 빌드 명령이 없고 빌드 결과도 확인할 수 없다
	 * </pre>
	 */
	@Tool(description = "조치 전 기준선을 확인한다. buildCommand가 있으면 원본을 복사한 작업 사본에서 빌드하고, 빌드 결과(outputPaths)가 소스보다 새것인지, 오류 난 소스 파일 비율이 얼마인지 본다. "
			+ "fresh, freshness, errorRatio, 건수, 작업 사본 경로, 상세를 쓴 outputFile, route(ok, lowTrust)를 돌려준다.")
	public Map<String, Object> compileBaseline(
			@ToolParam(description = "대상 앱 소스 루트의 절대경로") String sourceRoot,
			@ToolParam(description = "작업 사본과 결과를 둘 폴더의 절대경로(원본 밖)") String outputDir,
			@ToolParam(required = false, description = "빌드 명령. 비우면 있는 빌드 결과만 본다") String buildCommand,
			@ToolParam(required = false, description = "빌드 결과 위치(class 폴더, jar, war). 원본 루트 기준 상대경로 또는 절대경로") List<String> outputPaths,
			@ToolParam(required = false, description = "허용하는 오류 파일 비율(기본 0.05)") Double maxErrorRatio,
			@ToolParam(required = false, description = "소스로 볼 확장자 목록") List<String> sourceExtensions,
			@ToolParam(required = false, description = "빌드 제한 시간(초, 기본 1800)") Integer timeoutSeconds) {
		File root = folder(sourceRoot, "sourceRoot");
		File output = outside(root, outputDir);
		double limit = maxErrorRatio == null || maxErrorRatio < 0 ? DEFAULT_MAX_ERROR_RATIO : maxErrorRatio;
		boolean building = !blank(buildCommand);
		try {
			File base = root;
			WorkCopy.Run run = null;
			if (building) {
				base = new File(output, "work");
				WorkCopy.copy(root, base);
				run = WorkCopy.run(fill(buildCommand, base, null, root), base, new File(output, "build.log"), seconds(timeoutSeconds));
			}
			List<File> artifacts = new ArrayList<File>();
			if (outputPaths != null) {
				for (String path : outputPaths) {
					if (!blank(path)) {
						File file = new File(path.trim());
						artifacts.add(file.isAbsolute() ? file : new File(base, path.trim()));
					}
				}
			}
			List<File> sources = BaselineCheck.sources(base, sourceExtensions, artifacts);
			BaselineCheck.Outputs outputs = BaselineCheck.outputs(artifacts);
			// 사본에서 빌드하면 덮어쓴 파일이 없으므로 소스 시각은 원본과 같습니다
			String freshness = BaselineCheck.freshness(BaselineCheck.latest(sources), outputs.latest());
			List<String> errorFiles = new ArrayList<String>();
			if (run != null && !run.passed()) {
				errorFiles = BaselineCheck.errorFiles(run.log(), base, sources);
			}
			Double ratio = null;
			if (run != null && (run.passed() || !errorFiles.isEmpty())) {
				ratio = sources.isEmpty() ? 0.0 : (double) errorFiles.size() / sources.size();
			}
			List<String> missing = outputs.classes().isEmpty() ? new ArrayList<String>()
					: BaselineCheck.missingClasses(base, sources, outputs.classes());
			boolean lowTrust = BaselineCheck.STALE.equals(freshness) || (ratio != null && ratio > limit)
					|| (building && ratio == null) || (!building && BaselineCheck.UNKNOWN.equals(freshness));

			File outputFile = new File(output, "baseline.json");
			Map<String, Object> detail = new LinkedHashMap<String, Object>();
			detail.put("sourceRoot", root.getPath());
			detail.put("workDir", building ? base.getPath() : null);
			detail.put("freshness", freshness);
			detail.put("classes", outputs.classes());
			detail.put("missingClasses", missing);
			detail.put("errorFiles", errorFiles);
			this.objectMapper.writerWithDefaultPrettyPrinter().writeValue(outputFile, detail);

			Map<String, Object> result = new LinkedHashMap<String, Object>();
			result.put("fresh", BaselineCheck.FRESH.equals(freshness));
			result.put("freshness", freshness);
			result.put("buildPassed", run == null ? null : run.passed());
			result.put("errorRatio", ratio);
			result.put("sourceFiles", sources.size());
			result.put("errorFiles", errorFiles.size());
			result.put("classCount", outputs.classes().size());
			result.put("missingClasses", missing.size());
			result.put("buildErrors", run == null || run.passed() ? "" : summary(run));
			result.put("workDir", building ? base.getPath() : "");
			result.put("outputFile", outputFile.getPath());
			result.put("route", lowTrust ? LOW_TRUST : OK);
			return result;
		} catch (IOException e) {
			throw new UncheckedIOException("기준선을 확인하지 못했습니다: " + e.getMessage(), e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("빌드가 중단되었습니다.", e);
		}
	}

	/**
	 * <pre>
	 * YAML 예:
	 *   tool: verifyChanges
	 *   with: { sourceRoot: "${state.sourceRoot}", overlayDir: "${input}/dev-resources", outputDir: "${input}/remediation/verify",
	 *           beforeFile: "${input}/remediation/merged.jsonl", buildCommand: "${state.request.build}", scanCommand: "${state.request.scan}" }
	 *   routes: { ok: 다음step, problem: 고치는step }
	 *
	 * 차례: 원본을 outputDir/work에 복사하고 overlayDir을 덮어씀 → 빌드 → 재점검 명령 → 고정 형식으로 변환 → beforeFile과 비교.
	 * buildCommand가 없으면 checkBuild(바뀐 파일만 원본 class에 겹쳐 컴파일)로 확인합니다.
	 * 비교는 재점검 결과에 나온 도구의 검출만 합니다. 나오지 않은 도구의 건은 사라진 것으로 세지 않고 uncompared에 적습니다.
	 * route는 빌드가 성공했고 새로 생긴 건이 없으면 ok, 빌드 실패·재점검 실패·새로 생김이면 problem입니다.
	 * </pre>
	 */
	@Tool(description = "바뀐 파일을 원본의 작업 사본에 덮어 빌드하고, scanCommand가 있으면 재점검해 beforeFile과 견준다(원본은 그대로). "
			+ "buildPassed, buildErrors, compared, gone, remain, added, addedTop, uncompared, 작업 사본 경로, route(ok, problem)를 돌려준다.")
	public Map<String, Object> verifyChanges(
			@ToolParam(description = "대상 앱 소스 루트의 절대경로") String sourceRoot,
			@ToolParam(description = "바뀐 파일이 원본 루트 기준 같은 경로로 든 폴더의 절대경로") String overlayDir,
			@ToolParam(description = "작업 사본과 결과를 둘 폴더의 절대경로(원본 밖)") String outputDir,
			@ToolParam(required = false, description = "조치 전 검출 목록(JSON Lines). scanCommand가 있으면 꼭 필요") String beforeFile,
			@ToolParam(required = false, description = "작업 사본에서 돌릴 빌드 명령. 비우면 checkBuild로 확인") String buildCommand,
			@ToolParam(required = false, description = "작업 사본에서 돌릴 재점검 명령. 결과를 {scanDir}에 써야 한다. 비우면 비교를 건너뜀") String scanCommand,
			@ToolParam(required = false, description = "재점검 결과 폴더(outputDir 아래, 기본 outputDir/scan). 명령 전에 비운다") String scanDir,
			@ToolParam(required = false, description = "이 파일들(원본 루트 기준 상대경로)의 검출만 견준다. 비우면 전체") List<String> files,
			@ToolParam(required = false, description = "명령 하나의 제한 시간(초, 기본 1800)") Integer timeoutSeconds,
			@ToolParam(required = false, description = "overlayDir보다 먼저 덮어쓸 폴더 절대경로(앞서 바뀐 파일)") String baseOverlayDir,
			@ToolParam(required = false, description = "재점검 결과를 읽을 변환 규칙 파일이나 폴더 목록") List<Object> mappingFiles) {
		File root = folder(sourceRoot, "sourceRoot");
		File output = outside(root, outputDir);
		if (blank(overlayDir)) {
			throw new IllegalArgumentException("overlayDir이 비었습니다.");
		}
		File overlay = new File(overlayDir.trim());
		boolean scanning = !blank(scanCommand);
		if (scanning && (blank(beforeFile) || !new File(beforeFile).isFile())) {
			throw new IllegalArgumentException("재점검하려면 beforeFile이 있어야 합니다: " + beforeFile);
		}
		File scan = blank(scanDir) ? new File(output, "scan") : new File(scanDir.trim());
		if (!scan.isAbsolute()) {
			scan = new File(output, scanDir.trim());
		}
		if (scanning && (!scan.toPath().normalize().startsWith(output.toPath().normalize())
				|| scan.toPath().normalize().equals(output.toPath().normalize()))) {
			throw new IllegalArgumentException("scanDir은 outputDir 아래 폴더여야 합니다(명령 전에 비웁니다): " + scan);
		}
		File work = new File(output, "work");
		if (overlay.toPath().toAbsolutePath().normalize().startsWith(work.toPath().toAbsolutePath().normalize())
				|| (scanning && !blank(beforeFile) && new File(beforeFile).toPath().toAbsolutePath().normalize()
						.startsWith(scan.toPath().toAbsolutePath().normalize()))) {
			throw new IllegalArgumentException("overlayDir과 beforeFile은 지워지는 폴더(work, scanDir) 밖에 있어야 합니다.");
		}
		try {
			WorkCopy.copy(root, work);
			Set<String> changed = new LinkedHashSet<String>();
			if (!blank(baseOverlayDir)) {
				changed.addAll(WorkCopy.overlay(new File(baseOverlayDir.trim()), work));
			}
			changed.addAll(WorkCopy.overlay(overlay, work));
			if (!blank(baseOverlayDir) && blank(buildCommand)) {
				// checkBuild는 폴더 하나의 파일만 컴파일하므로, 앞서 바뀐 파일과 이번 파일을 한 폴더에 모읍니다.
				File merged = new File(output, "overlay");
				WorkCopy.delete(merged);
				Files.createDirectories(merged.toPath());
				WorkCopy.overlay(new File(baseOverlayDir.trim()), merged);
				WorkCopy.overlay(overlay, merged);
				overlay = merged;
			}
			List<String> notes = new ArrayList<String>();

			Map<String, Object> result = new LinkedHashMap<String, Object>();
			result.put("workDir", work.getPath());
			result.put("changedFiles", changed.size());
			boolean buildPassed = this.build(root, work, overlay, output, buildCommand, seconds(timeoutSeconds), result);

			result.put("compared", Boolean.FALSE);
			result.put("gone", 0);
			result.put("remain", 0);
			result.put("added", 0);
			result.put("addedTop", new ArrayList<Object>());
			result.put("uncompared", new LinkedHashMap<String, Object>());
			result.put("compareFile", "");
			boolean scanPassed = true;
			if (!scanning) {
				notes.add("scanCommand가 없어 재점검과 비교는 건너뛰었습니다.");
			} else if (!buildPassed) {
				notes.add("빌드가 실패해 재점검은 하지 않았습니다.");
			} else {
				if (blank(buildCommand) && !changed.isEmpty()) {
					notes.add("buildCommand가 없어 작업 사본의 class는 조치 전 것입니다. class를 보는 점검은 결과가 맞지 않습니다.");
				}
				WorkCopy.delete(scan);
				scan.mkdirs();
				WorkCopy.Run run = WorkCopy.run(fill(scanCommand, work, scan, root), work, new File(output, "scan.log"),
						seconds(timeoutSeconds));
				if (!run.passed()) {
					// 검출이 있으면 0이 아닌 코드로 끝나는 점검 도구도 있어, 결과 파일이 있으면 계속 갑니다
					notes.add(run.timedOut() ? "재점검이 제한 시간을 넘었습니다." : "재점검 명령이 종료 코드 " + run.exitCode() + "로 끝났습니다.");
				}
				scanPassed = !run.timedOut() && this.compare(work, scan, output, new File(beforeFile), files, mappingFiles, result, notes);
			}
			boolean added = ((Integer) result.get("added")) > 0;
			result.put("notes", notes);
			result.put("route", buildPassed && scanPassed && !added ? OK : PROBLEM);
			return result;
		} catch (IOException e) {
			throw new UncheckedIOException("변경을 확인하지 못했습니다: " + e.getMessage(), e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("확인이 중단되었습니다.", e);
		}
	}

	/**
	 * <pre>
	 * YAML 예:
	 *   tool: runCheckCommand
	 *   with: { workDir: "${state.verify.workDir:}", command: "${state.checkCommand:}", outputFile: "${input}/check.log" }
	 *   routes: { skipped: 다음step, ok: 다음step, problem: 다음step }
	 *
	 * 명령은 workDir에서 돕니다. {workDir}, {sourceRoot}는 실제 경로로 바꿉니다. 명령이 비면 아무것도 하지 않습니다.
	 * </pre>
	 */
	@Tool(description = "workDir(빌드에 쓴 작업 사본)에서 command를 돌린다. exitCode, passed, timedOut, 출력 끝부분(log), ran, message, route(skipped - 명령 없음, ok, problem)를 돌려준다.")
	public Map<String, Object> runCheckCommand(
			@ToolParam(description = "명령을 돌릴 폴더의 절대경로(작업 사본)") String workDir,
			@ToolParam(required = false, description = "돌릴 명령. 비우면 건너뜀") String command,
			@ToolParam(description = "전체 출력을 쓸 파일의 절대경로") String outputFile,
			@ToolParam(required = false, description = "제한 시간(초, 기본 1800)") Integer timeoutSeconds,
			@ToolParam(required = false, description = "{sourceRoot}에 넣을 원본 소스 루트. 주면 workDir이 그 안이면 거절") String sourceRoot) {
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("ran", Boolean.FALSE);
		result.put("passed", null);
		result.put("exitCode", null);
		result.put("timedOut", Boolean.FALSE);
		result.put("log", "");
		result.put("outputFile", "");
		if (blank(command)) {
			result.put("message", "확인 명령이 없어 건너뛰었습니다.");
			result.put("route", SKIPPED);
			return result;
		}
		if (blank(workDir) || !new File(workDir.trim()).isDirectory()) {
			result.put("message", "작업 사본이 없어 확인 명령을 돌리지 못했습니다: " + workDir);
			result.put("route", PROBLEM);
			return result;
		}
		if (blank(outputFile)) {
			throw new IllegalArgumentException("outputFile이 비었습니다.");
		}
		File work = new File(workDir.trim()).getAbsoluteFile();
		File root = blank(sourceRoot) ? null : folder(sourceRoot, "sourceRoot");
		if (root != null && work.toPath().normalize().startsWith(root.toPath().normalize())) {
			throw new IllegalArgumentException("workDir은 원본 밖이어야 합니다: " + workDir);
		}
		try {
			WorkCopy.Run run = WorkCopy.run(fill(command, work, null, root), work, new File(outputFile.trim()), seconds(timeoutSeconds));
			result.put("ran", Boolean.TRUE);
			result.put("passed", run.passed());
			result.put("exitCode", run.exitCode());
			result.put("timedOut", run.timedOut());
			result.put("log", tail(run.log()));
			result.put("outputFile", run.log().getPath());
			result.put("message", run.passed() ? "통과" : run.timedOut() ? "제한 시간 초과" : "종료 코드 " + run.exitCode());
			result.put("route", run.passed() ? OK : PROBLEM);
			return result;
		} catch (IOException e) {
			throw new UncheckedIOException("확인 명령을 돌리지 못했습니다: " + e.getMessage(), e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("확인이 중단되었습니다.", e);
		}
	}

	/** 출력의 끝부분 몇 줄 */
	private static String tail(File log) throws IOException {
		LinkedList<String> lines = new LinkedList<String>();
		try (BufferedReader reader = BaselineCheck.reader(log)) {
			String line;
			while ((line = reader.readLine()) != null) {
				if (line.isBlank()) {
					continue;
				}
				lines.add(line.length() > MAX_LINE_CHARS ? line.substring(0, MAX_LINE_CHARS) : line);
				if (lines.size() > MAX_LINES) {
					lines.removeFirst();
				}
			}
		}
		return String.join("\n", lines);
	}

	/** 빌드 명령이 있으면 작업 사본에서 돌리고, 없으면 checkBuild로 확인합니다. */
	private boolean build(File root, File work, File overlay, File output, String buildCommand, long timeout, Map<String, Object> result)
			throws IOException, InterruptedException {
		boolean passed;
		String errors;
		if (blank(buildCommand)) {
			Map<String, Object> checked = this.buildCheckTool.checkBuild(root.getPath(), overlay.getPath(),
					new File(output, "build").getPath(), null);
			passed = Boolean.TRUE.equals(checked.get("success"));
			errors = passed ? "" : firstLines(String.valueOf(checked.get("message")));
		} else {
			WorkCopy.Run run = WorkCopy.run(fill(buildCommand, work, null, root), work, new File(output, "build.log"), timeout);
			passed = run.passed();
			errors = passed ? "" : summary(run);
		}
		result.put("buildPassed", passed);
		result.put("buildErrors", errors);
		return passed;
	}

	/** 재점검 결과를 고정 형식으로 옮겨 앞 목록과 견줍니다. 결과 파일을 읽지 못했으면 false입니다. */
	private boolean compare(File work, File scan, File output, File beforeFile, List<String> files, List<Object> mappingFiles,
			Map<String, Object> result,
			List<String> notes) throws IOException {
		File afterFile = new File(output, "after.jsonl");
		Map<String, Object> converted = FindingConvert.convert(scan, afterFile, work, mappingFiles);
		if (((List<?>) converted.get("files")).isEmpty()) {
			notes.add("재점검 결과 폴더에 읽을 수 있는 파일이 없어 비교하지 못했습니다: " + scan);
			return false;
		}
		Set<String> wanted = new LinkedHashSet<String>();
		if (files != null) {
			for (String file : files) {
				wanted.add(file.trim().replace('\\', '/'));
			}
		}
		List<Finding> after = new ArrayList<Finding>();
		Set<String> scanned = new LinkedHashSet<String>();
		for (Finding finding : FindingFile.readAll(afterFile)) {
			scanned.add(finding.tool());
			if (wanted.isEmpty() || wanted.contains(finding.file())) {
				after.add(finding);
			}
		}
		List<Finding> before = new ArrayList<Finding>();
		Map<String, Integer> uncompared = new TreeMap<String, Integer>();
		for (Finding finding : FindingFile.readAll(beforeFile)) {
			if (!wanted.isEmpty() && !wanted.contains(finding.file())) {
				continue;
			}
			boolean seen = false;
			for (Map<String, Object> member : FindingMembers.of(finding)) {
				seen = seen || scanned.contains(member.get("tool"));
			}
			if (seen) {
				before.add(finding);
			} else {
				String tool = String.valueOf(finding.tool());
				Integer count = uncompared.get(tool);
				uncompared.put(tool, count == null ? 1 : count + 1);
			}
		}
		FindingCompare.Result compared = FindingCompare.compare(before, after);
		File compareFile = new File(output, "compare.jsonl");
		FindingFile.writeAll(compareFile, compared.records());

		List<Map<String, Object>> top = new ArrayList<Map<String, Object>>();
		for (Finding finding : compared.records()) {
			Object fact = finding.facts() == null ? null : finding.facts().get(FindingCompare.FACT);
			if (top.size() < MAX_ADDED && fact instanceof Map && "added".equals(((Map<?, ?>) fact).get("state"))) {
				Map<String, Object> entry = new LinkedHashMap<String, Object>();
				entry.put("file", finding.file());
				entry.put("rule", finding.rule());
				top.add(entry);
			}
		}
		if (!uncompared.isEmpty()) {
			notes.add("재점검 결과에 없는 도구의 건은 견주지 않았습니다(다시 점검하지 않았거나 남은 건이 없음): " + uncompared);
		}
		result.put("compared", Boolean.TRUE);
		result.put("gone", compared.gone());
		result.put("remain", compared.remain());
		result.put("added", compared.added());
		result.put("addedTop", top);
		result.put("uncompared", uncompared);
		result.put("compareFile", compareFile.getPath());
		return true;
	}

	/** 빌드 출력에서 보여 줄 줄을 고릅니다. 'error'가 든 줄이 있으면 앞에서부터, 없으면 끝부분입니다. */
	private static String summary(WorkCopy.Run run) throws IOException {
		List<String> errors = new ArrayList<String>();
		LinkedList<String> tail = new LinkedList<String>();
		try (BufferedReader reader = BaselineCheck.reader(run.log())) {
			String line;
			while ((line = reader.readLine()) != null) {
				if (line.isBlank()) {
					continue;
				}
				String shortened = line.length() > MAX_LINE_CHARS ? line.substring(0, MAX_LINE_CHARS) : line;
				if (errors.size() < MAX_LINES && BaselineCheck.isErrorLine(line) && line.toLowerCase(java.util.Locale.ROOT).contains("error")) {
					errors.add(shortened);
				}
				tail.add(shortened);
				if (tail.size() > MAX_LINES) {
					tail.removeFirst();
				}
			}
		}
		String head = run.timedOut() ? "제한 시간 초과" : "종료 코드 " + run.exitCode();
		return head + " (전체 출력: " + run.log().getPath() + ")\n" + String.join("\n", errors.isEmpty() ? tail : errors);
	}

	private static String firstLines(String text) {
		String[] lines = text.split("\n");
		StringBuilder result = new StringBuilder();
		for (int i = 0; i < lines.length && i < MAX_LINES; i++) {
			result.append(i == 0 ? "" : "\n").append(lines[i].length() > MAX_LINE_CHARS ? lines[i].substring(0, MAX_LINE_CHARS) : lines[i]);
		}
		return result.toString();
	}

	private static String fill(String command, File work, File scan, File root) {
		String filled = command;
		filled = placeholder(filled, "workDir", work);
		filled = placeholder(filled, "scanDir", scan);
		return placeholder(filled, "sourceRoot", root);
	}

	private static String placeholder(String command, String name, File value) {
		if (value == null) {
			return command;
		}
		String path = value.getAbsolutePath();
		return command.replace("${" + name + "}", path).replace("{" + name + "}", path);
	}

	private static long seconds(Integer timeoutSeconds) {
		return timeoutSeconds == null || timeoutSeconds < 1 ? DEFAULT_TIMEOUT_SECONDS : timeoutSeconds;
	}

	private static boolean blank(String text) {
		return text == null || text.isBlank();
	}

	private static File folder(String path, String name) {
		if (blank(path) || !new File(path.trim()).isDirectory()) {
			throw new IllegalArgumentException(name + " 폴더가 없습니다: " + path);
		}
		return new File(path.trim()).getAbsoluteFile();
	}

	/** 결과 폴더를 만듭니다. 원본 안이거나 원본을 품는 폴더는 받지 않습니다(안의 작업 사본을 지우고 새로 만들기 때문). */
	private static File outside(File root, String outputDir) {
		if (blank(outputDir)) {
			throw new IllegalArgumentException("outputDir이 비었습니다.");
		}
		try {
			File output = new File(outputDir.trim()).getCanonicalFile();
			File source = root.getCanonicalFile();
			if (output.toPath().startsWith(source.toPath()) || source.toPath().startsWith(output.toPath())) {
				throw new IllegalArgumentException("outputDir은 원본 밖이어야 합니다: " + outputDir);
			}
			if (!output.isDirectory() && !output.mkdirs()) {
				throw new IllegalArgumentException("outputDir을 만들 수 없습니다: " + outputDir);
			}
			return output;
		} catch (IOException e) {
			throw new UncheckedIOException("outputDir을 만들 수 없습니다: " + outputDir, e);
		}
	}

}
