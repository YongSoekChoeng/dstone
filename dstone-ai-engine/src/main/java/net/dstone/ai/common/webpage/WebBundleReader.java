package net.dstone.ai.common.webpage;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

/**
 * <pre>
 * 첨부한 화면(HTML 한 장, 또는 HTML·스크립트·CSS·그림을 묶은 zip)을 읽어 화면별 기능 요약 글을 만듭니다.
 * 어느 업무 화면인지 모릅니다. 파일과 글자 수 상한만 받습니다.
 *
 * zip 은 디스크에 풀지 않고 항목을 하나씩 읽습니다. 읽는 것은 HTML 과 스크립트(.js)뿐이고,
 * CSS 는 기능과 관계없어 개수만, 그림은 이름만 적습니다. 스크립트는 실행하지 않습니다.
 *
 * 막아 두는 것
 *   - 안전하지 않은 경로(/로 시작, .., 드라이브 글자)와 zip 안의 zip 은 건너뜁니다.
 *   - 압축 폭탄: 파일 하나·전체로 실제 읽은 바이트 수에 상한을 둡니다(적힌 크기는 믿지 않는다).
 *   - jQuery 같은 라이브러리와 한 줄로 줄인(min) 스크립트는 읽지 않습니다(함수 수천 개가 잡음이 된다).
 *   - Windows 에서 만든 zip 의 한글 파일 이름(CP949)은 UTF-8 로 못 열면 MS949 로 다시 엽니다.
 * </pre>
 */
public final class WebBundleReader {

	private static final int MAX_ENTRIES = 5000;
	private static final int MAX_PAGES = 30;
	private static final int MAX_LISTED_IMAGES = 10;
	private static final long MAX_FILE_BYTES = 2L * 1024 * 1024;
	private static final long MAX_TOTAL_BYTES = 30L * 1024 * 1024;
	/** 화면 하나에 주는 최소 글자 수 */
	private static final int MIN_PAGE_CHARS = 1200;
	/** 화면 하나에 덧붙이는 스크립트 문구의 최대 글자 수 */
	private static final int MAX_TEXT_CHARS = 8000;
	private static final String TEXT_HEAD = "스크립트에 있는 화면 문구: ";

	/** 이름으로 알아보는 라이브러리 */
	private static final Pattern LIBRARY = Pattern.compile("^(?:jquery|bootstrap|lodash|underscore|moment|vue|react|react-dom|angular|axios|d3|chart|echarts"
			+ "|swiper|select2|datatables|popper|polyfill|core-js|babel|require|handlebars|mustache|backbone|knockout|kendo|ext-all|dhtmlx|tinymce"
			+ "|ckeditor|summernote|fullcalendar|highcharts|xlsx|pdf|three|sweetalert|toastr|slick|owl\\.carousel|flatpickr|dayjs|luxon)(?:[.\\-_0-9]|$)");

	private WebBundleReader() {
	}

	/**
	 * HTML 한 장의 요약. 같이 올리지 않은 스크립트 파일은 읽을 수 없어 이름만 적습니다.
	 *
	 * @param fileName 파일 이름
	 * @param bytes    파일 내용
	 * @param maxChars 요약 글의 최대 글자 수
	 */
	public static String summarizeHtml(String fileName, byte[] bytes, int maxChars) {
		Bundle none = new Bundle(null, new HashMap<String, ZipEntry>());
		String summary = none.page(fileName, decode(bytes), true);
		return cutLines(summary, maxChars);
	}

	/**
	 * zip 묶음의 요약
	 *
	 * @param file     zip 파일
	 * @param maxChars 요약 글의 최대 글자 수
	 */
	public static String summarizeZip(File file, int maxChars) throws IOException {
		ZipFile zip = open(file);
		try {
			Map<String, ZipEntry> files = new LinkedHashMap<String, ZipEntry>();
			int entries = 0;
			int skipped = 0;
			boolean truncated = false;
			Enumeration<? extends ZipEntry> all = zip.entries();
			while (all.hasMoreElements()) {
				ZipEntry entry = all.nextElement();
				if (++entries > MAX_ENTRIES) {
					truncated = true;
					break;
				}
				if (entry.isDirectory()) {
					continue;
				}
				String path = safePath(entry.getName());
				if (path == null || isArchive(path)) {
					skipped++;
					continue;
				}
				if (path.startsWith("__MACOSX/") || path.endsWith(".DS_Store")) {
					continue;
				}
				files.put(path, entry);
			}
			files = stripCommonFolder(files);

			List<String> pages = new ArrayList<String>();
			int scripts = 0;
			int styles = 0;
			List<String> images = new ArrayList<String>();
			int others = 0;
			for (String path : files.keySet()) {
				String extension = extensionOf(path);
				if ("html".equals(extension) || "htm".equals(extension)) {
					pages.add(path);
				} else if ("js".equals(extension)) {
					scripts++;
				} else if ("css".equals(extension)) {
					styles++;
				} else if (extension.matches("png|jpe?g|gif|svg|webp|bmp|ico")) {
					images.add(path);
				} else {
					others++;
				}
			}
			Collections.sort(pages, new Comparator<String>() {
				@Override
				public int compare(String a, String b) {
					int rankA = startRank(a);
					int rankB = startRank(b);
					return rankA != rankB ? rankA - rankB : a.compareTo(b);
				}
			});

			StringBuilder out = new StringBuilder();
			out.append("화면 묶음(zip): HTML ").append(pages.size()).append("개, 스크립트 ").append(scripts).append("개, CSS ").append(styles)
					.append("개, 그림 ").append(images.size()).append("개").append(others > 0 ? ", 기타 " + others + "개" : "");
			if (!images.isEmpty()) {
				out.append("\n그림(내용은 읽지 않음): ").append(String.join(", ", images.subList(0, Math.min(MAX_LISTED_IMAGES, images.size()))))
						.append(images.size() > MAX_LISTED_IMAGES ? " …" : "");
			}
			if (skipped > 0) {
				out.append("\n건너뛴 항목 ").append(skipped).append("개(안전하지 않은 경로, 압축 파일 안의 압축 파일)");
			}
			if (truncated) {
				out.append("\n항목이 너무 많아 앞의 ").append(MAX_ENTRIES).append("개만 보았습니다");
			}
			if (pages.isEmpty()) {
				out.append("\nHTML 화면이 없습니다.");
				return cutLines(out.toString(), maxChars);
			}

			Bundle bundle = new Bundle(zip, files);
			int count = Math.min(pages.size(), MAX_PAGES);
			int share = Math.max(MIN_PAGE_CHARS, (maxChars - out.length()) / count);
			List<String> left = new ArrayList<String>();
			for (int i = 0; i < pages.size(); i++) {
				String path = pages.get(i);
				if (i >= count) {
					left.add(path);
					continue;
				}
				byte[] bytes = bundle.read(path);
				String page = bytes == null ? "[" + path + "] (너무 커서 읽지 않음)" : cutLines(bundle.page(path, decode(bytes), false), share);
				if (out.length() + page.length() + 2 > maxChars) {
					left.add(path);
					continue;
				}
				out.append("\n\n").append(page);
			}
			if (!left.isEmpty()) {
				String names = ScriptIndex.cut(String.join(", ", left), 300);
				String tail = "\n\n…나머지 화면 " + left.size() + "개는 생략: " + names;
				if (out.length() + tail.length() > maxChars) {
					return cutLines(out.toString(), maxChars - tail.length()) + tail;
				}
				out.append(tail);
			}
			return out.toString();
		} finally {
			zip.close();
		}
	}

	/** 묶음 안의 파일을 읽고 화면을 요약하는 일. zip 이 없으면(HTML 한 장) 스크립트 파일을 찾지 못합니다 */
	private static final class Bundle {
		private final ZipFile zip;
		private final Map<String, ZipEntry> files;
		private final Map<String, String> scriptCache = new HashMap<String, String>();
		private long readBytes;

		Bundle(ZipFile zip, Map<String, ZipEntry> files) {
			this.zip = zip;
			this.files = files;
		}

		/** 화면 한 장의 요약 */
		String page(String path, String html, boolean single) {
			Document doc = Jsoup.parse(html);
			ScriptIndex scripts = new ScriptIndex();
			List<String> read = new ArrayList<String>();
			List<String> libraries = new ArrayList<String>();
			List<String> missing = new ArrayList<String>();
			List<String> external = new ArrayList<String>();
			for (Element script : doc.select("script")) {
				if (!script.hasAttr("src")) {
					if (isJavaScript(script.attr("type"))) {
						scripts.add(path, script.data(), false);
					}
					continue;
				}
				String src = script.attr("src").trim();
				if (src.isEmpty()) {
					continue;
				}
				if (isExternal(src)) {
					external.add(src);
					continue;
				}
				String found = this.resolve(path, src);
				String name = fileName(found == null ? stripQuery(src) : found);
				if (isLibrary(name, null)) {
					libraries.add(name);
					continue;
				}
				if (found == null) {
					missing.add(src);
					continue;
				}
				String text = this.script(found);
				if (text == null) {
					missing.add(src + "(너무 큼)");
				} else if (isLibrary(name, text)) {
					libraries.add(name);
				} else {
					scripts.add(found, text, true);
					read.add(found);
				}
			}
			List<String> notes = new ArrayList<String>();
			if (!read.isEmpty()) {
				notes.add("읽은 스크립트: " + String.join(", ", read));
			}
			if (!libraries.isEmpty()) {
				notes.add("라이브러리(읽지 않음): " + String.join(", ", libraries));
			}
			if (!missing.isEmpty()) {
				notes.add((single ? "같이 올리지 않은 스크립트(HTML과 스크립트를 zip으로 묶어 올리면 함께 읽음): " : "묶음에 없는 스크립트: ")
						+ String.join(", ", missing));
			}
			if (!external.isEmpty()) {
				notes.add("외부 스크립트(읽지 않음): " + String.join(", ", external));
			}
			String summary = new HtmlScreenReader().summarize(path, doc, scripts, notes);
			String texts = String.join(" / ", scripts.texts());
			if (texts.isEmpty()) {
				return summary;
			}
			return summary + "\n" + TEXT_HEAD + (texts.length() > MAX_TEXT_CHARS ? texts.substring(0, MAX_TEXT_CHARS) + "…" : texts);
		}

		/** 화면 기준의 src 경로로 묶음 안의 파일을 찾습니다. 없거나 여럿이면 null */
		String resolve(String pagePath, String src) {
			if (this.zip == null) {
				return null;
			}
			String target = stripQuery(src).replace('\\', '/');
			if (target.startsWith("/")) {
				String rooted = normalize(target.substring(1));
				if (rooted != null && this.files.containsKey(rooted)) {
					return rooted;
				}
			} else {
				int slash = pagePath.lastIndexOf('/');
				String relative = normalize((slash < 0 ? "" : pagePath.substring(0, slash + 1)) + target);
				if (relative != null && this.files.containsKey(relative)) {
					return relative;
				}
			}
			// 묶음의 맨 위 폴더가 서버의 경로와 다를 수 있다. 뒤쪽 경로가 같은 파일이 하나뿐이면 그것이다
			String tail = target;
			while (tail.startsWith("../") || tail.startsWith("./") || tail.startsWith("/")) {
				tail = tail.substring(tail.indexOf('/') + 1);
			}
			if (tail.isEmpty()) {
				return null;
			}
			String match = null;
			for (String path : this.files.keySet()) {
				if (path.equals(tail) || path.endsWith("/" + tail)) {
					if (match != null) {
						return null;
					}
					match = path;
				}
			}
			return match;
		}

		String script(String path) {
			if (this.scriptCache.containsKey(path)) {
				return this.scriptCache.get(path);
			}
			byte[] bytes = this.read(path);
			String text = bytes == null ? null : decode(bytes);
			this.scriptCache.put(path, text);
			return text;
		}

		/** 파일을 읽습니다. 상한을 넘으면 null */
		byte[] read(String path) {
			ZipEntry entry = this.files.get(path);
			if (entry == null || this.readBytes >= MAX_TOTAL_BYTES) {
				return null;
			}
			try (InputStream in = this.zip.getInputStream(entry)) {
				ByteArrayOutputStream out = new ByteArrayOutputStream();
				byte[] buffer = new byte[8192];
				long count = 0;
				int n;
				while ((n = in.read(buffer)) > 0) {
					count += n;
					if (count > MAX_FILE_BYTES || this.readBytes + count > MAX_TOTAL_BYTES) {
						this.readBytes += count;
						return null;
					}
					out.write(buffer, 0, n);
				}
				this.readBytes += count;
				return out.toByteArray();
			} catch (IOException e) {
				return null;
			}
		}
	}

	// ------------------------------------------------------------------ 도움 함수

	/** UTF-8 로 열고, 이름이 깨지면(한글 Windows zip) MS949 로 다시 엽니다 */
	static ZipFile open(File file) throws IOException {
		ZipFile zip = null;
		try {
			zip = new ZipFile(file, StandardCharsets.UTF_8);
			Enumeration<? extends ZipEntry> all = zip.entries();
			while (all.hasMoreElements()) {
				all.nextElement().getName();
			}
			return zip;
		} catch (ZipException | IllegalArgumentException e) {
			if (zip != null) {
				zip.close();
			}
			try {
				return new ZipFile(file, Charset.forName("MS949"));
			} catch (IllegalArgumentException again) {
				throw new ZipException("zip 항목 이름을 읽지 못했습니다: " + again.getMessage());
			}
		}
	}

	/** 묶음 안의 경로를 정리합니다. 안전하지 않으면 null */
	static String safePath(String name) {
		String path = name.replace('\\', '/');
		while (path.startsWith("./")) {
			path = path.substring(2);
		}
		if (path.isEmpty() || path.startsWith("/") || path.indexOf(':') >= 0 || path.indexOf('\u0000') >= 0) {
			return null;
		}
		for (String part : path.split("/")) {
			if ("..".equals(part)) {
				return null;
			}
		}
		return path;
	}

	/** a/b/../c.js → a/c.js. 맨 위보다 올라가면 null */
	static String normalize(String path) {
		List<String> parts = new ArrayList<String>();
		for (String part : path.split("/")) {
			if (part.isEmpty() || ".".equals(part)) {
				continue;
			}
			if ("..".equals(part)) {
				if (parts.isEmpty()) {
					return null;
				}
				parts.remove(parts.size() - 1);
			} else {
				parts.add(part);
			}
		}
		return String.join("/", parts);
	}

	/** 모든 파일이 한 폴더(myapp/…) 아래 있으면 그 폴더 이름을 뗍니다 */
	private static Map<String, ZipEntry> stripCommonFolder(Map<String, ZipEntry> files) {
		String common = null;
		for (String path : files.keySet()) {
			int slash = path.indexOf('/');
			if (slash < 0) {
				return files;
			}
			String folder = path.substring(0, slash + 1);
			if (common == null) {
				common = folder;
			} else if (!common.equals(folder)) {
				return files;
			}
		}
		if (common == null) {
			return files;
		}
		Map<String, ZipEntry> stripped = new LinkedHashMap<String, ZipEntry>();
		for (Map.Entry<String, ZipEntry> entry : files.entrySet()) {
			stripped.put(entry.getKey().substring(common.length()), entry.getValue());
		}
		return stripped;
	}

	/** 첫 화면으로 보이는 파일(index, main)을 앞에 둡니다 */
	private static int startRank(String path) {
		String name = fileName(path).toLowerCase(Locale.ROOT);
		int depth = path.split("/").length;
		return (name.startsWith("index.") || name.startsWith("main.") ? 0 : 1) * 100 + depth;
	}

	/** 라이브러리인지. 이름으로 보고, 글자가 있으면 한 줄 평균 길이로 줄인(min·번들) 파일인지 봅니다 */
	static boolean isLibrary(String name, String text) {
		String lower = name.toLowerCase(Locale.ROOT);
		if (lower.endsWith(".min.js") || LIBRARY.matcher(lower).find()) {
			return true;
		}
		if (text != null && text.length() > 20000) {
			int lines = 1;
			for (int i = 0; i < text.length(); i++) {
				if (text.charAt(i) == '\n') {
					lines++;
				}
			}
			return text.length() / lines > 300;
		}
		return false;
	}

	private static boolean isJavaScript(String type) {
		String lower = type == null ? "" : type.trim().toLowerCase(Locale.ROOT);
		return lower.isEmpty() || lower.contains("javascript") || lower.contains("ecmascript") || "module".equals(lower);
	}

	private static boolean isExternal(String src) {
		String lower = src.toLowerCase(Locale.ROOT);
		return lower.startsWith("http:") || lower.startsWith("https:") || lower.startsWith("//") || lower.startsWith("data:");
	}

	private static boolean isArchive(String path) {
		return extensionOf(path).matches("zip|jar|war|7z|rar|gz|tgz|tar");
	}

	private static String stripQuery(String src) {
		String value = src;
		int cut = value.indexOf('?');
		if (cut >= 0) {
			value = value.substring(0, cut);
		}
		cut = value.indexOf('#');
		return cut >= 0 ? value.substring(0, cut) : value;
	}

	private static String fileName(String path) {
		return path.substring(path.lastIndexOf('/') + 1);
	}

	private static String extensionOf(String path) {
		String name = fileName(path);
		int dot = name.lastIndexOf('.');
		return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
	}

	/** UTF-8 로 읽고, 깨지면 MS949(EUC-KR 포함)로 읽습니다 */
	static String decode(byte[] bytes) {
		int start = bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF ? 3 : 0;
		CharsetDecoder utf8 = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT);
		try {
			CharBuffer chars = utf8.decode(ByteBuffer.wrap(bytes, start, bytes.length - start));
			return chars.toString();
		} catch (CharacterCodingException e) {
			return new String(bytes, start, bytes.length - start, Charset.forName("MS949"));
		}
	}

	/** 줄 단위로 max 글자 안에 맞춥니다 */
	static String cutLines(String text, int max) {
		if (text.length() <= max) {
			return text;
		}
		String tail = "\n…(나머지는 생략)";
		int limit = Math.max(0, max - tail.length());
		int end = text.lastIndexOf('\n', limit);
		// 스크립트 문구는 한 줄이 길어, 줄째 버리지 않고 들어가는 데까지 남긴다
		if (end <= 0 || text.startsWith(TEXT_HEAD, end + 1)) {
			return text.substring(0, limit) + tail;
		}
		return text.substring(0, end) + tail;
	}
}
