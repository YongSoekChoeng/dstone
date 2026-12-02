package net.dstone.knowledge.api.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.util.ReflectionTestUtils;

import net.dstone.knowledge.analysis.common.EncodingDetector;
import net.dstone.knowledge.api.dao.RelationDao;
import net.dstone.knowledge.common.exception.ApiException;
import net.dstone.knowledge.common.util.HashText;

/**
 * 원문 API(SourceService)를 DB 없이 봅니다. 파일 정보는 DAO 대역이 돌려줍니다.
 */
class SourceServiceTest {

	@TempDir
	Path dir;

	private RelationDao relationDao;

	private SourceService service;

	@BeforeEach
	void setUp() {
		this.relationDao = mock(RelationDao.class);
		this.service = new SourceService();
		ReflectionTestUtils.setField(this.service, "relationDao", this.relationDao);
		ReflectionTestUtils.setField(this.service, "encodingDetector", new EncodingDetector());
	}

	private Map<String, Object> file(String path, String checksum) {
		Map<String, Object> row = new HashMap<String, Object>();
		row.put("path", path);
		row.put("checksum", checksum);
		row.put("encoding", "UTF-8");
		row.put("localPath", this.dir.toString());
		return row;
	}

	@Test
	void 줄_범위만_돌려주고_바뀌지_않았으면_changed는_false() throws Exception {
		String text = "a\nb\nc\nd\n";
		Files.write(this.dir.resolve("A.java"), text.getBytes(StandardCharsets.UTF_8));
		when(this.relationDao.selectSourceFileByPath(anyLong(), anyString())).thenReturn(file("A.java", HashText.sha256(text.getBytes(StandardCharsets.UTF_8))));

		Map<String, Object> result = this.service.getSource(1L, "A.java", 2, 3);
		assertThat(result.get("available")).isEqualTo(Boolean.TRUE);
		assertThat(result.get("changed")).isEqualTo(Boolean.FALSE);
		assertThat(result.get("text")).isEqualTo("b\nc\n");
		assertThat(result.get("from")).isEqualTo(2);
	}

	@Test
	void 분석한_뒤_바뀐_파일은_읽되_changed로_알린다() throws Exception {
		Files.write(this.dir.resolve("A.java"), "x\n".getBytes(StandardCharsets.UTF_8));
		when(this.relationDao.selectSourceFileByPath(anyLong(), anyString())).thenReturn(file("A.java", "0000"));

		Map<String, Object> result = this.service.getSource(1L, "A.java", 0, 0);
		assertThat(result.get("available")).isEqualTo(Boolean.TRUE);
		assertThat(result.get("changed")).isEqualTo(Boolean.TRUE);
		assertThat((String) result.get("text")).startsWith("x\n");
	}

	@Test
	void 프로젝트_폴더_밖을_가리키는_경로는_읽지_않는다() throws Exception {
		Path outside = this.dir.getParent().resolve("outside-secret.txt");
		Files.write(outside, "secret".getBytes(StandardCharsets.UTF_8));
		try {
			when(this.relationDao.selectSourceFileByPath(anyLong(), anyString())).thenReturn(file("../outside-secret.txt", null));
			Map<String, Object> result = this.service.getSource(1L, "../outside-secret.txt", 0, 0);
			assertThat(result.get("available")).isEqualTo(Boolean.FALSE);
			assertThat(result).doesNotContainKey("text");
		} finally {
			Files.deleteIfExists(outside);
		}
	}

	@Test
	void 그_리비전에_없는_파일은_찾을_수_없다고_답한다() {
		when(this.relationDao.selectSourceFileByPath(anyLong(), anyString())).thenReturn(null);
		assertThatThrownBy(new org.assertj.core.api.ThrowableAssert.ThrowingCallable() {
			@Override
			public void call() {
				service.getSource(1L, "none.java", 0, 0);
			}
		}).isInstanceOf(ApiException.class);
	}
}
