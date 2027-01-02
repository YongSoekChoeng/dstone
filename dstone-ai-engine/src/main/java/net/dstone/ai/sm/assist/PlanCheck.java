package net.dstone.ai.sm.assist;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import net.dstone.ai.common.exception.ProviderErrorMessage;
import net.dstone.ai.common.registry.AgentRegistry;
import net.dstone.ai.common.security.ApiKeyAuthFilter;
import net.dstone.ai.runtime.agent.AgentExecutor;
import net.dstone.ai.sm.common.SmSettings;
import net.dstone.ai.sm.request.SmContent;
import net.dstone.common.core.BaseObject;

/**
 * <pre>
 * [점검 요청]에서 쓰는 사람의 눈으로 분석 문서를 확인합니다(설정 plan-check-agent).
 *
 * 두 가지를 차례로 봅니다. 요청한 대로인지(asked)를 먼저, 지금 하던 일이 바뀐 뒤에도 되는지(usual)를 나중에 봅니다.
 * 동시에 보면 서로의 답을 몰라, 한쪽은 빼라 하고 다른 쪽은 만들라고 하는 일이 있었습니다(2026-12-30). 그래서 앞에서 찾은 것을 뒤에 알려 줍니다.
 * 도우미 하나가 대화, 제안, 단추 안내까지 맡으면서 이것도 보게 했더니 끝까지 따라가 보지 않고 "문서끼리 일치한다"고 답했습니다(2026-12-30).
 *
 * 설계 승인에서는 요구 명세의 예시를 설계대로 하나씩 해 봅니다(made).
 *
 * 고칠 파일의 지금 내용은 여기서 읽어 붙여 줍니다. AI가 스스로 읽게 하면 결과는 비슷한데 몇 배 더 걸립니다.
 * 찾은 것은 SmAssistService가 그대로 화면에 싣습니다. 도우미에게 넘겨 전하게 했더니 찾은 것을 빼거나 뒤집었습니다.
 * </pre>
 */
@Component
public class PlanCheck extends BaseObject {

	private static final String ASKED = "asked";
	private static final String USUAL = "usual";
	private static final String MADE = "made";
	/** 붙여 줄 파일 하나와 전체의 글자 수 상한 */
	private static final int FILE_CHARS = 40000;
	private static final int TOTAL_CHARS = 90000;
	private static final long MAX_FILE_BYTES = 2L * 1024 * 1024;
	/** 문서에 적힌 파일 경로(폴더가 하나 이상 있고 확장자로 끝나는 것) */
	private static final Pattern PATH = Pattern.compile("[\\p{L}\\p{N}_@$.-]+(?:/[\\p{L}\\p{N}_@$.\\[\\]-]+)+\\.[A-Za-z][A-Za-z0-9]{0,9}");

	@Autowired
	private SmSettings settings;
	@Autowired
	private AgentRegistry agentRegistry;
	@Autowired
	private AgentExecutor agentExecutor;

	/** 글 속의 영문 이름 */
	private static final Pattern NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_]*");

	/** 점검이 찾은 것. items는 {title, fix, why}이고, fix가 비면 사람이 정해야 합니다. */
	static class Found {
		final List<Map<String, String>> items = new ArrayList<Map<String, String>>();
		/** 만드는 방법으로 풀 것. {problem, where}이고 설계 Agent와 설계자가 받습니다. 업무로 정할 것이 아니라 items에 넣지 않습니다 */
		final List<Map<String, String>> forDesign = new ArrayList<Map<String, String>>();
		/** 요청한 일을 지금 시스템이 일부러 막는 곳. 도우미의 clashes와 같은 모양입니다 */
		Object clashes = Collections.emptyList();
		/** 따라가 본 일의 이름 */
		final List<String> works = new ArrayList<String>();
		/** 끝까지 확인한 것. 찾지 못했다고 말할 수 있는 것은 이것뿐입니다("요청서와 다르게 만들어지는 곳") */
		final List<String> checked = new ArrayList<String>();
		/** 확인하지 못한 것과 그 까닭 */
		final List<String> missed = new ArrayList<String>();
		/** 예시를 따라가 본 점검인지(made) */
		boolean made;
	}

	/**
	 * <pre>
	 * 두 가지를 차례로 확인합니다. 하나가 실패하면 missed에 적고, 둘 다 실패하면 예외를 올립니다.
	 * </pre>
	 * @param request    요청서와 담당자가 한 말
	 * @param plan       지금 단계의 문서(무엇을 어떻게 고칠지)
	 * @param sources    지금 코드. 모르면 빈 글
	 */
	Found run(String request, String plan, String sources) {
		Found found = new Found();
		Map<String, Object> input = new LinkedHashMap<String, Object>();
		input.put("view", ASKED);
		input.put("request", request);
		input.put("plan", plan);
		// 지금 코드가 없으면, 원래 있던 단추를 새로 지어낸 것으로 보고 빼라고 합니다
		if (!sources.isEmpty()) {
			input.put("sources", sources);
		}
		RuntimeException failure = this.check(input, found, "요청한 대로 만들어지는지", "요청서와 다르게 만들어지는 곳");
		if (sources.isEmpty()) {
			if (failure != null) {
				throw failure;
			}
			found.missed.add("지금 하던 일이 그대로 되는지(지금 코드를 모아 둔 문서가 없습니다)");
			return found;
		}
		input.put("view", USUAL);
		String fixed = fixesOf(found);
		if (!fixed.isEmpty()) {
			input.put("fixed", fixed);
		}
		if (this.check(input, found, "지금 하던 일이 그대로 되는지", "지금 하던 일이 안 되게 되는 곳") != null && failure != null) {
			throw failure;
		}
		moveSourceTalk(found, sources);
		return found;
	}

	/**
	 * <pre>
	 * 소스의 이름(칸, 메소드)이 섞였거나 권하는 답이 없는 것을 items에서 forDesign으로 옮깁니다.
	 * 업무 말로 적으라고 해도 어길 때가 있습니다. 그대로 두면 소스를 모르는 담당자가 읽고, 만드는 방법을 요구 명세에 넣게 됩니다(2027-01-02).
	 * </pre>
	 */
	static void moveSourceTalk(Found found, String sources) {
		for (Iterator<Map<String, String>> each = found.items.iterator(); each.hasNext();) {
			Map<String, String> item = each.next();
			if (item.get("fix").isEmpty() || namesSource(item.get("title"), sources) || namesSource(item.get("fix"), sources)) {
				each.remove();
				addForDesign(found, item.get("title"), item.get("why"));
			}
		}
	}

	/** 밑줄이나 중간 대문자가 있는 이름 가운데 소스에 그대로 나오는 것이 글에 있는지. 상품 이름 같은 보통 영문은 아닙니다. */
	private static boolean namesSource(String text, String sources) {
		Matcher matcher = NAME.matcher(text);
		while (matcher.find()) {
			String name = matcher.group();
			if ((name.indexOf('_') > 0 || name.matches("[a-z]+[A-Z].*")) && sources.contains(name)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * <pre>
	 * 예시를 계획대로 하나씩 해 보고, 기대와 다르게 되는 곳을 찾습니다. 실패하면 예외를 올립니다.
	 * </pre>
	 * @param examples   예시가 적힌 문서와 담당자가 정한 것
	 * @param plan       어떻게 만들지 정한 문서
	 * @param sources    지금 코드. 모르면 빈 글
	 */
	Found walk(String examples, String plan, String sources) {
		Found found = new Found();
		found.made = true;
		Map<String, Object> input = new LinkedHashMap<String, Object>();
		input.put("view", MADE);
		input.put("request", examples);
		input.put("plan", plan);
		input.put("sources", sources);
		RuntimeException failure = this.check(input, found, "예시대로 되는지", "요구 명세의 예시와 다르게 되는 곳");
		if (failure != null) {
			throw failure;
		}
		return found;
	}

	/** 앞에서 찾아 고치기로 한 것. 답을 정하지 못한 것은 뺍니다. */
	static String fixesOf(Found found) {
		StringBuilder text = new StringBuilder();
		for (Map<String, String> item : found.items) {
			if (!item.get("fix").isEmpty()) {
				text.append("- ").append(item.get("fix")).append("\n");
			}
		}
		return text.toString().trim();
	}

	/** 한 가지(name)를 확인해 found에 담고, 끝나면 찾아본 것(target)을 적습니다. 실패하면 missed에 적고 그 까닭을 돌려줍니다(성공이면 null). */
	private RuntimeException check(Map<String, Object> input, Found found, String name, String target) {
		try {
			add(found, this.agentExecutor.callWithMedia(this.agentRegistry.resolve(this.settings.planCheckAgent(), ApiKeyAuthFilter.CONSOLE_CALLER),
				ApiKeyAuthFilter.CONSOLE_CALLER, input, null));
			found.checked.add(target);
			return null;
		} catch (RuntimeException e) {
			this.warn("점검 하나를 하지 못했습니다(" + name + "): " + ProviderErrorMessage.of(e));
			found.missed.add(name + "(AI가 답을 만들지 못했습니다. [점검 요청]을 다시 눌러 주세요)");
			return e;
		}
	}

	/** Agent의 답 하나를 found에 더합니다. */
	static void add(Found found, Object answer) {
		if (!(answer instanceof Map<?, ?> map)) {
			return;
		}
		int before = found.items.size();
		if (map.get("findings") instanceof List<?> findings) {
			for (Object one : findings) {
				if (one instanceof Map<?, ?> item) {
					addItem(found, item.get("problem"), item.get("fix"), item.get("why"));
				}
			}
		}
		boolean collected = found.items.size() > before;
		if (map.get("usual") instanceof List<?> works) {
			for (Object one : works) {
				if (one instanceof Map<?, ?> item) {
					String did = SmContent.text(item.get("did")).trim();
					if (!did.isEmpty()) {
						found.works.add(SmContent.cut(did, 60));
					}
					// 예시를 따라간 점검은 다른 곳을 findings에 모아 적습니다. 예시마다 적은 것까지 담으면 같은 문제가 여러 번 보입니다
					if (!found.made || !collected) {
						addItem(found, item.get("open"), item.get("fix"), did);
					}
				}
			}
		}
		if (map.get("clashes") instanceof List<?> clashes && !clashes.isEmpty()) {
			found.clashes = clashes;
		}
		if (map.get("forDesign") instanceof List<?> notes) {
			for (Object one : notes) {
				if (one instanceof Map<?, ?> item) {
					addForDesign(found, item.get("problem"), item.get("where"));
				}
			}
		}
	}

	private static void addForDesign(Found found, Object problem, Object where) {
		String text = SmContent.text(problem).trim();
		if (!text.isEmpty()) {
			Map<String, String> note = new LinkedHashMap<String, String>();
			note.put("problem", text);
			note.put("where", SmContent.text(where).trim());
			found.forDesign.add(note);
		}
	}

	private static void addItem(Found found, Object title, Object fix, Object why) {
		String text = SmContent.text(title).trim();
		if (text.isEmpty()) {
			return;
		}
		Map<String, String> item = new LinkedHashMap<String, String>();
		item.put("title", text);
		item.put("fix", SmContent.text(fix).trim());
		item.put("why", SmContent.text(why).trim());
		found.items.add(item);
	}

	/** 문서에 적힌 파일 가운데 sourceRoot 아래에 실제로 있는 것의 내용을 이어 붙입니다. 없으면 빈 글입니다. */
	static String sourcesOf(String plan, File sourceRoot) {
		if (sourceRoot == null || !sourceRoot.isDirectory()) {
			return "";
		}
		Set<String> names = new LinkedHashSet<String>();
		Matcher matcher = PATH.matcher(plan);
		while (matcher.find()) {
			names.add(matcher.group());
		}
		StringBuilder text = new StringBuilder();
		List<String> left = new ArrayList<String>();
		try {
			String root = sourceRoot.getCanonicalPath() + File.separator;
			for (String name : names) {
				File file = new File(sourceRoot, name);
				if (!file.isFile() || !file.getCanonicalPath().startsWith(root)) {
					continue;
				}
				String content = file.length() > MAX_FILE_BYTES ? null : new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
				if (content == null || text.length() + Math.min(content.length(), FILE_CHARS) > TOTAL_CHARS) {
					left.add(name);
					continue;
				}
				text.append("### ").append(name).append("\n").append(content.length() > FILE_CHARS ? content.substring(0, FILE_CHARS) + "\n...(뒷부분 생략)" : content).append("\n\n");
			}
		} catch (IOException e) {
			throw new IllegalStateException("점검할 소스를 읽지 못했습니다: " + e.getMessage(), e);
		}
		if (text.length() > 0 && !left.isEmpty()) {
			text.append("(크기 때문에 넣지 않은 파일: ").append(String.join(", ", left)).append(")\n");
		}
		return text.toString();
	}
}
