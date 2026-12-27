package net.dstone.ai.runtime.agent;

import java.io.File;
import java.nio.file.InvalidPathException;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import net.dstone.ai.common.definition.agent.AgentDefinition;
import net.dstone.ai.common.expression.ContextResolver;

/**
 * <pre>
 * Agent 호출 한 번에서 파일을 써도 되는 곳입니다(execution.writeScope를 이번 input으로 푼 것).
 *
 * 왜 있나: 고칠 목표가 잘못 주어지면 Agent는 목표를 맞추려고 맡은 범위 밖의 파일(공통 코드, 설정)까지 고치며 Tool 호출 상한까지 돕니다.
 * 프롬프트로 "범위 밖은 고치지 말라"고 해도 지켜지지 않을 때가 있어서, 쓰는 곳을 엔진이 직접 막습니다.
 *
 * 항목 하나는 셋 중 하나입니다.
 *   - 파일: 그 파일만 씁니다.
 *   - 폴더(경로가 /로 끝남): 그 아래 무엇이든 씁니다.
 *   - 폴더 + files: 그 폴더 아래의 files(폴더 기준 상대경로)만 씁니다. 목록 안의 목록은 펼쳐서 봅니다.
 * 폴더 경로 자체도 허용합니다. "이 폴더 아래만 지운다"처럼 폴더를 경계로 받는 인자가 있기 때문입니다.
 *
 * 파일을 건드리지 않는 순수한 규칙이라 단위 테스트로 확인합니다.
 * </pre>
 */
public final class WriteScope {

	/** Windows면 경로의 대소문자를 가리지 않습니다(C:/a 와 c:/A는 같은 파일). */
	private static final boolean IGNORE_CASE = File.separatorChar == '\\';

	/** 통째로 허용한 폴더(끝에 / 붙임) */
	private final List<String> folders = new ArrayList<String>();

	/** 허용한 파일 */
	private final Set<String> files = new LinkedHashSet<String>();

	/** 사람에게 보여 줄 허용 목록(안내 글에 씁니다) */
	private final List<String> shown = new ArrayList<String>();

	private WriteScope() {
	}

	/**
	 * <pre>
	 * Agent 정의의 writeScope를 이번 input으로 풉니다. 적지 않았으면 null(막지 않음)입니다.
	 * 표현식이 빈 값이 되면 그 항목은 아무것도 허용하지 않습니다(빈 값을 "전부 허용"으로 읽지 않습니다).
	 * </pre>
	 *
	 * @param entries execution.writeScope
	 * @param input   이번 호출의 input
	 */
	public static WriteScope of(List<AgentDefinition.WriteScopeEntry> entries, Object input) {
		if (entries == null || entries.isEmpty()) {
			return null;
		}
		Map<String, Object> context = new LinkedHashMap<String, Object>();
		context.put("input", input);
		WriteScope scope = new WriteScope();
		for (AgentDefinition.WriteScopeEntry entry : entries) {
			Object pathValue = entry.path() == null ? null : ContextResolver.resolve(entry.path(), context, null);
			String path = pathValue == null ? "" : pathValue.toString().trim();
			if (path.isEmpty()) {
				continue;
			}
			boolean folder = path.endsWith("/") || path.endsWith("\\");
			String base = normalize(path);
			if (base == null) {
				continue;
			}
			if (!folder) {
				scope.files.add(base);
				scope.shown.add(base);
				continue;
			}
			if (entry.files() == null || entry.files().isBlank()) {
				scope.folders.add(base + "/");
				scope.shown.add(base + "/");
				continue;
			}
			// 폴더 경로 자체는 경계 인자로 쓰이므로 허용합니다.
			scope.files.add(base);
			List<String> relatives = new ArrayList<String>();
			flatten(ContextResolver.resolve(entry.files(), context, null), relatives);
			for (String relative : relatives) {
				String file = normalize(base + "/" + relative);
				// 상대경로에 ..를 넣어 폴더 밖으로 나가는 것은 허용하지 않습니다.
				if (file != null && file.startsWith(base + "/")) {
					scope.files.add(file);
					scope.shown.add(file);
				}
			}
		}
		return scope;
	}

	/** 이 경로에 써도 되는지 봅니다. 경로가 비었으면 true(쓰지 않는 호출)입니다. */
	public boolean allows(String path) {
		if (path == null || path.isBlank()) {
			return true;
		}
		String target = normalize(path);
		if (target == null) {
			return false;
		}
		if (this.files.contains(target)) {
			return true;
		}
		for (String folder : this.folders) {
			if ((target + "/").equals(folder) || target.startsWith(folder)) {
				return true;
			}
		}
		return false;
	}

	/** 허용한 곳을 사람이 읽을 글로. 길면 앞의 몇 개만 적습니다. */
	public String describe() {
		int max = 12;
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < this.shown.size() && i < max; i++) {
			text.append(i == 0 ? "" : ", ").append(this.shown.get(i));
		}
		if (this.shown.size() > max) {
			text.append(" 외 ").append(this.shown.size() - max).append("곳");
		}
		return this.shown.isEmpty() ? "(없음)" : text.toString();
	}

	/**
	 * <pre>
	 * 비교할 수 있게 경로를 고릅니다: 앞뒤 공백 제거, \ → /, .과 .. 정리, 끝의 / 제거, Windows면 소문자.
	 * 경로로 읽을 수 없는 글이면 null입니다.
	 * </pre>
	 */
	static String normalize(String path) {
		if (path == null || path.isBlank()) {
			return null;
		}
		String text;
		try {
			text = Paths.get(path.trim().replace('\\', '/')).normalize().toString().replace('\\', '/');
		} catch (InvalidPathException e) {
			return null;
		}
		while (text.length() > 1 && text.endsWith("/")) {
			text = text.substring(0, text.length() - 1);
		}
		return IGNORE_CASE ? text.toLowerCase(Locale.ROOT) : text;
	}

	/** 값이 글자면 하나로, 목록이면 안의 목록까지 펼쳐 글자만 모읍니다. */
	private static void flatten(Object value, List<String> out) {
		if (value == null) {
			return;
		}
		if (value instanceof Collection<?>) {
			for (Object item : (Collection<?>) value) {
				flatten(item, out);
			}
			return;
		}
		String text = value.toString().trim();
		if (!text.isEmpty()) {
			out.add(text);
		}
	}
}
