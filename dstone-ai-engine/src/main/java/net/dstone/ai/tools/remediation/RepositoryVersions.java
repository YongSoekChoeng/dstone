package net.dstone.ai.tools.remediation;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * <pre>
 * 저장소에 실제로 배포된 버전을 읽고, 그 가운데서 올릴 버전을 고릅니다. 저장소를 읽기만 합니다.
 *
 * 저장소는 한 줄에 하나씩 적습니다. 앞말(maven:, npm:)이 없으면 maven입니다.
 *   https://호스트/경로, file:/경로           maven-metadata.xml의 versions를 읽음
 *   /폴더 (로컬 저장소 모양)                  라이브러리 폴더 아래의 버전 폴더 이름(.pom이나 .jar가 있는 것)을 읽음
 *   npm:https://호스트, npm:file:/경로        그 라이브러리 문서의 versions 키를 읽음
 * </pre>
 */
public final class RepositoryVersions {

	private static final int TIMEOUT_MILLIS = 10000;

	private static final String MAVEN = "maven:";
	private static final String NPM = "npm:";

	/** 주소나 폴더 이름에 그대로 넣어도 되는 글자만 받습니다. */
	private static final Pattern MAVEN_NAME = Pattern.compile("([A-Za-z0-9_\\-]+(?:\\.[A-Za-z0-9_\\-]+)*):([A-Za-z0-9_\\-]+(?:\\.[A-Za-z0-9_\\-]+)*)");
	private static final Pattern NPM_NAME = Pattern.compile("(?:@[A-Za-z0-9_\\-][A-Za-z0-9_.\\-]*/)?[A-Za-z0-9_\\-][A-Za-z0-9_.\\-]*");

	private static final Pattern VERSIONS = Pattern.compile("(?s)<versions>(.*?)</versions>");
	private static final Pattern VERSION = Pattern.compile("<version>\\s*([^<\\s]+)\\s*</version>");

	private final List<String> mavenRepositories = new ArrayList<String>();
	private final List<String> npmRepositories = new ArrayList<String>();

	/** 한 라이브러리는 한 번만 읽습니다. */
	private final Map<String, Listing> cache = new LinkedHashMap<String, Listing>();

	/** 읽은 버전들. complete가 false면 못 읽은 저장소가 있어 빠진 버전이 있을 수 있습니다. */
	private record Listing(Set<String> versions, boolean complete) {
	}

	/**
	 * <pre>
	 * 고른 결과입니다.
	 *   version  올릴 버전. null이면 해결 버전 이상으로 배포된 것이 없음
	 *   highest  version이 null일 때, 같은 계열에서 배포된 가장 높은 버전(없으면 null)
	 *   unknown  배포 목록을 확인하지 못한 라이브러리들
	 * </pre>
	 */
	public record Choice(String version, String highest, Set<String> unknown) {
	}

	public RepositoryVersions(List<String> repositories) {
		for (String repository : repositories) {
			if (repository == null || repository.isBlank()) {
				continue;
			}
			String value = repository.strip();
			if (value.startsWith(NPM)) {
				npmRepositories.add(trimSlash(value.substring(NPM.length())));
			} else {
				mavenRepositories.add(trimSlash(value.startsWith(MAVEN) ? value.substring(MAVEN.length()) : value));
			}
		}
	}

	/**
	 * <pre>
	 * components 모두에 배포된 정식 버전 가운데 target 이상인 가장 낮은 것을 고릅니다. allowMajor가 아니면 current의 major 안에서만 고릅니다.
	 * 목록을 하나도 못 읽었으면 target을 그대로 돌려주고 unknown에 적습니다.
	 *
	 * components는 maven이면 group:artifact, npm이면 패키지 이름입니다.
	 * </pre>
	 */
	public Choice choose(List<String> components, boolean npm, String current, String target, boolean allowMajor) {
		Set<String> unknown = new LinkedHashSet<String>();
		Set<String> common = null;
		boolean complete = true;
		for (String component : components) {
			Listing listing = listing(component, npm);
			complete &= listing.complete();
			if (listing.versions().isEmpty()) {
				unknown.add(component);
				continue;
			}
			Set<String> released = new LinkedHashSet<String>();
			for (String version : listing.versions()) {
				if (released(version, npm)) {
					released.add(version);
				}
			}
			if (common == null) {
				common = released;
			} else {
				common.retainAll(released);
			}
		}
		if (common == null) {
			return new Choice(target, null, unknown);
		}
		String line = ComponentVersions.major(current != null && ComponentVersions.readable(current) ? current : target);
		String lowest = null;
		String highest = null;
		for (String version : common) {
			boolean sameLine = line.equals(ComponentVersions.major(version));
			if (ComponentVersions.compare(version, target) >= 0 && (allowMajor || sameLine)
					&& (lowest == null || ComponentVersions.compare(version, lowest) < 0)) {
				lowest = version;
			}
			if (sameLine && (highest == null || ComponentVersions.compare(version, highest) > 0)) {
				highest = version;
			}
		}
		if (lowest != null) {
			return new Choice(lowest, null, unknown);
		}
		// 못 읽은 저장소에 있을 수 있으면 '없다'고 하지 않습니다.
		if (!complete) {
			return new Choice(target, null, new LinkedHashSet<String>(components));
		}
		return new Choice(null, highest, unknown);
	}

	/** 시험판이 아닌지. npm은 '-' 뒤가 붙은 것을 모두 시험판으로 봅니다. */
	private static boolean released(String version, boolean npm) {
		if (!ComponentVersions.readable(version)) {
			return false;
		}
		if (npm) {
			int build = version.indexOf('+');
			return (build < 0 ? version : version.substring(0, build)).indexOf('-') < 0;
		}
		return !ComponentVersions.preRelease(version);
	}

	private Listing listing(String component, boolean npm) {
		String key = (npm ? NPM : MAVEN) + component;
		Listing found = cache.get(key);
		if (found == null) {
			found = read(component, npm);
			cache.put(key, found);
		}
		return found;
	}

	private Listing read(String component, boolean npm) {
		Set<String> versions = new LinkedHashSet<String>();
		boolean complete = true;
		Matcher name = (npm ? NPM_NAME : MAVEN_NAME).matcher(component == null ? "" : component);
		if (!name.matches()) {
			return new Listing(versions, false);
		}
		for (String repository : npm ? npmRepositories : mavenRepositories) {
			try {
				if (npm) {
					versions.addAll(npmVersions(repository, component));
				} else {
					String path = name.group(1).replace('.', '/') + "/" + name.group(2);
					versions.addAll(isUrl(repository) ? metadataVersions(repository, path) : folderVersions(repository, path));
				}
			} catch (FileNotFoundException e) {
				// 그 저장소에는 이 라이브러리가 없습니다.
				continue;
			} catch (IOException e) {
				complete = false;
			} catch (RuntimeException e) {
				// 주소 모양이 잘못된 것도 못 읽은 것으로 봅니다.
				complete = false;
			}
		}
		return new Listing(versions, complete);
	}

	private static boolean isUrl(String repository) {
		return repository.startsWith("http://") || repository.startsWith("https://") || repository.startsWith("file:");
	}

	private static List<String> metadataVersions(String repository, String path) throws IOException {
		String xml = fetch(repository + "/" + path + "/maven-metadata.xml", null);
		List<String> versions = new ArrayList<String>();
		Matcher block = VERSIONS.matcher(xml.replaceAll("(?s)<!--.*?-->", ""));
		if (block.find()) {
			Matcher version = VERSION.matcher(block.group(1));
			while (version.find()) {
				versions.add(version.group(1));
			}
		}
		return versions;
	}

	private static List<String> npmVersions(String repository, String component) throws IOException {
		// 줄인 문서를 달라고 하면 응답이 훨씬 작습니다. 모르는 저장소는 원래 문서를 줍니다.
		String json = fetch(repository + "/" + component.replace("/", "%2F"), "application/vnd.npm.install-v1+json, application/json");
		List<String> versions = new ArrayList<String>();
		Iterator<String> names = new ObjectMapper().readTree(json).path("versions").fieldNames();
		while (names.hasNext()) {
			versions.add(names.next());
		}
		return versions;
	}

	private static List<String> folderVersions(String repository, String path) throws IOException {
		if (!new File(repository).isDirectory()) {
			throw new IOException("저장소 폴더가 없습니다: " + repository);
		}
		List<String> versions = new ArrayList<String>();
		File[] folders = new File(repository, path).listFiles();
		if (folders == null) {
			return versions;
		}
		for (File folder : folders) {
			String[] files = folder.list();
			if (files == null) {
				continue;
			}
			for (String file : files) {
				// 받다가 만 버전은 기록 파일만 남아 있어 뺍니다.
				if (file.endsWith(".pom") || file.endsWith(".jar")) {
					versions.add(folder.getName());
					break;
				}
			}
		}
		return versions;
	}

	private static String fetch(String address, String accept) throws IOException {
		URLConnection connection = URI.create(address).toURL().openConnection();
		connection.setConnectTimeout(TIMEOUT_MILLIS);
		connection.setReadTimeout(TIMEOUT_MILLIS);
		if (accept != null) {
			connection.setRequestProperty("Accept", accept);
		}
		if (connection instanceof HttpURLConnection http) {
			int status = http.getResponseCode();
			if (status == HttpURLConnection.HTTP_NOT_FOUND) {
				throw new FileNotFoundException(address);
			}
			if (status != HttpURLConnection.HTTP_OK) {
				throw new IOException("HTTP " + status + ": " + address);
			}
		}
		try (InputStream in = connection.getInputStream()) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	private static String trimSlash(String value) {
		String result = value;
		while (result.length() > 1 && result.endsWith("/")) {
			result = result.substring(0, result.length() - 1);
		}
		return result;
	}

}
