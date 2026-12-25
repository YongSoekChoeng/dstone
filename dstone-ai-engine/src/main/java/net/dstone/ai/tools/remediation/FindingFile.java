package net.dstone.ai.tools.remediation;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * <pre>
 * 검출 목록 파일(JSON Lines: 한 줄에 한 건)을 읽고 씁니다.
 * 1만 건이 넘을 수 있어 파일 전체를 글자 하나나 목록 하나로 만들지 않고 한 줄씩 다룹니다.
 * </pre>
 */
public final class FindingFile {

	private static final ObjectMapper MAPPER = new ObjectMapper();

	private FindingFile() {
	}

	/**
	 * <pre>
	 * 파일을 새로 써 나가는 쓰기 객체를 엽니다. 폴더가 없으면 만들고, 파일이 있으면 덮어씁니다. 다 쓰면 닫아야 합니다.
	 * </pre>
	 */
	public static Writer writer(File file) throws IOException {
		File parent = file.getAbsoluteFile().getParentFile();
		if (parent != null) {
			Files.createDirectories(parent.toPath());
		}
		return new Writer(Files.newBufferedWriter(file.toPath(), StandardCharsets.UTF_8));
	}

	/**
	 * <pre>
	 * 파일을 한 건씩 읽는 읽기 객체를 엽니다. 다 읽으면 닫아야 합니다.
	 * </pre>
	 */
	public static Reader reader(File file) throws IOException {
		return new Reader(Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8));
	}

	/**
	 * <pre>
	 * 파일의 검출을 모두 읽습니다. 합치기·묶기처럼 전체를 서로 견줘야 하는 일에만 씁니다.
	 * </pre>
	 */
	public static List<Finding> readAll(File file) throws IOException {
		List<Finding> findings = new ArrayList<Finding>();
		try (Reader reader = reader(file)) {
			for (Finding finding = reader.next(); finding != null; finding = reader.next()) {
				findings.add(finding);
			}
		}
		return findings;
	}

	/**
	 * <pre>
	 * 목록을 파일로 씁니다. 임시 파일에 다 쓴 뒤 바꿔치기해서, 읽던 파일에 다시 써도 되고 중간에 실패해도 반쪽 파일이 남지 않습니다.
	 * </pre>
	 */
	public static void writeAll(File file, List<Finding> findings) throws IOException {
		File temporary = new File(file.getAbsolutePath() + ".tmp");
		try (Writer writer = writer(temporary)) {
			for (Finding finding : findings) {
				writer.write(finding);
			}
		}
		Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
	}

	/**
	 * <pre>
	 * 한 건씩 이어 쓰는 객체입니다.
	 * </pre>
	 */
	public static final class Writer implements Closeable {
		private final BufferedWriter out;

		private Writer(BufferedWriter out) {
			this.out = out;
		}

		public void write(Finding finding) throws IOException {
			out.write(MAPPER.writeValueAsString(finding));
			out.write('\n');
		}

		@Override
		public void close() throws IOException {
			out.close();
		}
	}

	/**
	 * <pre>
	 * 한 건씩 읽는 객체입니다. 더 없으면 next()가 null을 돌려줍니다. 빈 줄은 건너뜁니다.
	 * </pre>
	 */
	public static final class Reader implements Closeable {
		private final BufferedReader in;

		private Reader(BufferedReader in) {
			this.in = in;
		}

		public Finding next() throws IOException {
			String text = in.readLine();
			while (text != null && text.isBlank()) {
				text = in.readLine();
			}
			return text == null ? null : MAPPER.readValue(text, Finding.class);
		}

		@Override
		public void close() throws IOException {
			in.close();
		}
	}

}
