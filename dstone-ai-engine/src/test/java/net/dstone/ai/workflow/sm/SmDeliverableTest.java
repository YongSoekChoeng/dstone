package net.dstone.ai.workflow.sm;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import net.dstone.ai.api.controller.WorkFlowExecutionController;
import net.dstone.ai.api.dto.WorkFlowDeliverable;
import net.dstone.ai.api.dto.WorkFlowDeliverableUploadRequest;
import net.dstone.ai.api.service.WorkFlowDeliverableService;
import net.dstone.ai.support.WorkflowStepper;
import net.dstone.ai.support.WorkflowTestBase;

/**
 * <pre>
 * 승인 step의 approval.deliverable로 개발 결과를 내려받는 기능을 sm-workflow의 개발 승인(step19)에서 확인합니다(LLM 없음).
 * - 승인 대기 중에는 바뀐 파일, 삭제 목록, 원본 비교 해시를 주고 ZIP에는 문서도 담는다.
 * - 줄바꿈만 다른 파일은 해시가 같다. 원본 폴더 밖을 가리키는 삭제 줄은 버린다.
 * - 승인하고 끝난 실행에서도 받을 수 있고, 승인 step에 오기 전에는 받을 것이 없다.
 * - 아이템 확인(step269)에서는 로컬에서 고친 파일을 올릴 수 있다. 하나라도 받을 수 없으면 아무것도 쓰지 않는다.
 * </pre>
 */
public class SmDeliverableTest extends WorkflowTestBase {

	private static final String NOW = "20261128-1500";

	@Autowired
	private WorkFlowDeliverableService deliverableService;

	@Autowired
	private WorkFlowExecutionController controller;

	@TempDir
	Path workDir;

	private WorkflowStepper flow;

	@Test
	void 개발_승인에서_바뀐_파일과_삭제_목록을_내려받는다() throws IOException {
		Path source = this.workDir.resolve("source");
		this.write(source.resolve("src/A.java"), "class A {\r\n}\r\n");
		this.write(source.resolve("src/Old.java"), "class Old {}");
		Path folder = this.workDir.resolve(NOW);
		this.write(folder.resolve("01.customer_requirement.md"), "# 요구사항");
		Path dev = folder.resolve("dev-resources");
		this.write(dev.resolve("src/A.java"), "class A {\n\tint x;\n}\n");
		this.write(dev.resolve("src/main/webapp/b.jsp"), "<p/>");
		this.write(dev.resolve("_delete-files.txt"), "# 설명\nsrc/Old.java\n../outside.txt\n/etc/../passwd\nC:/x.txt\n");

		WorkflowStepper flow = this.stepper("sm-workflow", this.workDir.toString().replace("\\", "/"));
		flow.put("now", NOW).put("projectId", "myApp").put("projectRevision", Map.of("sourceRoot", source.toString().replace("\\", "/")));
		flow.jumpTo("step19");
		assertThat(this.deliverableService.describe(flow.execution().executionId(), false).available()).isFalse();

		flow.step("step19");
		String executionId = flow.execution().executionId();
		WorkFlowDeliverable data = this.deliverableService.describe(executionId, true);

		assertThat(data.available()).as(data.reason()).isTrue();
		assertThat(data.key()).isEqualTo("myApp");
		assertThat(data.documentCount()).isEqualTo(1);
		assertThat(data.files()).extracting(WorkFlowDeliverable.Item::path).containsExactly("src/A.java", "src/main/webapp/b.jsp");
		assertThat(data.deletes()).extracting(WorkFlowDeliverable.Deletion::path).containsExactly("src/Old.java");
		assertThat(data.deletes().get(0).baseHash()).isNotNull();
		// 원본(CRLF)과 같은 내용을 LF로 쓴 파일의 해시가 원본 해시와 같아야 로컬에서 '수정'으로 판단합니다.
		this.write(dev.resolve("src/A.java"), "class A {\n}\n");
		WorkFlowDeliverable same = this.deliverableService.describe(executionId, true);
		assertThat(same.files().get(0).hash()).isEqualTo(same.files().get(0).baseHash());
		assertThat(data.files().get(1).baseHash()).isNull();

		assertThat(this.zipNames(this.deliverableService.zip(executionId)))
			.containsExactly("source/src/A.java", "source/src/main/webapp/b.jsp", "delete-files.txt", "documents/01.customer_requirement.md");

		ResponseEntity<Object> response = this.controller.deliverableZip(executionId, new MockHttpServletRequest());
		assertThat(response.getStatusCode().value()).isEqualTo(200);
		assertThat(response.getHeaders().getContentDisposition().getFilename()).isEqualTo("deliverable-" + executionId + ".zip");
		assertThat(this.controller.deliverable("none", false, new MockHttpServletRequest()).getStatusCode().value()).isEqualTo(404);

		flow.decide("승인(완료)", "");
		assertThat(this.deliverableService.describe(executionId, false).available()).isTrue();
	}

	@Test
	void 로컬에서_고친_파일을_결과_폴더에_올린다() throws IOException {
		String executionId = this.waitingItem();
		WorkFlowDeliverable before = this.deliverableService.describe(executionId, true);
		assertThat(before.files()).extracting(WorkFlowDeliverable.Item::path).containsExactly("src/A.java");
		// 이번 아이템의 파일인데 결과에 없는 것은 로컬에서 고쳤는지 함께 봅니다(원본에 있으면 원본 해시도 준다).
		assertThat(before.watch()).extracting(WorkFlowDeliverable.Watch::path).containsExactly("src/B.java", "src/New.java");
		assertThat(before.watch().get(0).baseHash()).isNotNull();
		assertThat(before.watch().get(1).baseHash()).isNull();

		ResponseEntity<Object> response = this.upload(executionId, this.item("src/A.java", "class A {\n\tint y;\n}\n", before.files().get(0).hash()),
			this.item("src/B.java", "class B {\n\tint z;\n}\n", null), this.item("src/New.java", "class New {\n}\n", null));

		assertThat(response.getStatusCode().value()).as("" + response.getBody()).isEqualTo(200);
		assertThat(response.getBody()).isEqualTo(Map.of("saved", List.of("src/A.java", "src/B.java", "src/New.java")));
		// 줄바꿈은 있던 파일에 맞춥니다. A는 결과 파일(LF), B는 원본(CRLF), 새 파일은 올린 그대로입니다.
		assertThat(this.dev("src/A.java")).hasContent("class A {\n\tint y;\n}\n");
		assertThat(Files.readString(this.dev("src/B.java"))).isEqualTo("class B {\r\n\tint z;\r\n}\r\n");
		assertThat(Files.readString(this.dev("src/New.java"))).isEqualTo("class New {\n}\n");
		// 다음에 AI가 고칠 때 사람이 고친 줄을 알아보게, 고치기 전과 뒤를 남깁니다.
		Path record = this.workDir.resolve(NOW).resolve("dev-person/0001");
		assertThat(record.resolve("before/src/A.java")).hasContent("class A {\n\tint x;\n}\n");
		assertThat(record.resolve("after/src/A.java")).hasContent("class A {\n\tint y;\n}\n");
		assertThat(record.resolve("before/src/B.java")).exists();
		assertThat(record.resolve("before/src/New.java")).doesNotExist();
		WorkFlowDeliverable after = this.deliverableService.describe(executionId, true);
		assertThat(after.files()).hasSize(3);
		assertThat(after.watch()).isEmpty();
	}

	@Test
	void 받을_수_없는_파일이_섞이면_아무것도_쓰지_않는다() throws IOException {
		String executionId = this.waitingItem();
		String hash = this.deliverableService.describe(executionId, true).files().get(0).hash();
		WorkFlowDeliverableUploadRequest.Item good = this.item("src/B.java", "class B { int z; }", null);

		assertThat(this.upload(executionId, good, this.item("src/Other.java", "x", null)).getStatusCode().value()).isEqualTo(400);
		assertThat(this.upload(executionId, good, this.item("../outside.txt", "x", null)).getStatusCode().value()).isEqualTo(400);
		assertThat(this.upload(executionId, good, this.item("_delete-files.txt", "src/A.java", null)).getStatusCode().value()).isEqualTo(400);
		assertThat(this.upload(executionId, good, good).getStatusCode().value()).isEqualTo(400);
		assertThat(this.upload(executionId, good, new WorkFlowDeliverableUploadRequest.Item("src/A.java", "%%%", hash)).getStatusCode().value()).isEqualTo(400);
		assertThat(this.upload(executionId).getStatusCode().value()).isEqualTo(400);
		// 비교한 뒤에 서버 파일이 바뀌었으면(해시가 다르면) 받지 않습니다.
		assertThat(this.upload(executionId, good, this.item("src/A.java", "x", "old-hash")).getStatusCode().value()).isEqualTo(409);
		assertThat(this.upload(executionId, good, this.item("src/A.java", "x", null)).getStatusCode().value()).isEqualTo(409);

		assertThat(this.dev("src/B.java")).doesNotExist();
		assertThat(this.workDir.resolve(NOW).resolve("outside.txt")).doesNotExist();
		assertThat(this.dev("src/A.java")).hasContent("class A {\n\tint x;\n}\n");
	}

	@Test
	void 결정을_기다리지_않거나_기능을_끄면_올리지_못한다() throws IOException {
		String executionId = this.waitingItem();
		WorkFlowDeliverableUploadRequest.Item good = this.item("src/B.java", "class B { int z; }", null);
		Object environment = ReflectionTestUtils.getField(this.deliverableService, "environment");
		ReflectionTestUtils.setField(this.deliverableService, "environment", new MockEnvironment());
		try {
			assertThat(this.upload(executionId, good).getStatusCode().value()).isEqualTo(403);
		} finally {
			ReflectionTestUtils.setField(this.deliverableService, "environment", environment);
		}
		this.flow.decide("직접 고쳤음, 다시 확인", "");
		assertThat(this.upload(executionId, good).getStatusCode().value()).isEqualTo(409);
		assertThat(this.dev("src/B.java")).doesNotExist();
	}

	/** 아이템 확인을 기다리는 실행입니다. A만 개발했고 B와 New는 이번 아이템의 파일인데 결과에 없습니다. */
	private String waitingItem() throws IOException {
		Path source = this.workDir.resolve("source");
		this.write(source.resolve("src/A.java"), "class A {\r\n}\r\n");
		this.write(source.resolve("src/B.java"), "class B {\r\n}\r\n");
		this.write(this.dev("src/A.java"), "class A {\n\tint x;\n}\n");
		this.flow = this.stepper("sm-workflow", this.workDir.toString().replace("\\", "/"));
		this.flow.put("now", NOW).put("projectId", "myApp").put("projectRevision", Map.of("sourceRoot", source.toString().replace("\\", "/")))
			.put("devBatch", Map.of("files", List.of("src/A.java", "src/B.java", "src/New.java")));
		this.flow.jumpTo("step269");
		this.flow.step("step269");
		return this.flow.execution().executionId();
	}

	private Path dev(String path) {
		return this.workDir.resolve(NOW).resolve("dev-resources").resolve(path);
	}

	private WorkFlowDeliverableUploadRequest.Item item(String path, String text, String hash) {
		return new WorkFlowDeliverableUploadRequest.Item(path, Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8)), hash);
	}

	private ResponseEntity<Object> upload(String executionId, WorkFlowDeliverableUploadRequest.Item... items) {
		return this.controller.uploadDeliverable(executionId, new WorkFlowDeliverableUploadRequest(List.of(items)), new MockHttpServletRequest());
	}

	private void write(Path path, String text) throws IOException {
		Files.createDirectories(path.getParent());
		Files.writeString(path, text, StandardCharsets.UTF_8);
	}

	private List<String> zipNames(byte[] bytes) throws IOException {
		List<String> names = new ArrayList<String>();
		try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8)) {
			ZipEntry entry = zip.getNextEntry();
			while (entry != null) {
				names.add(entry.getName());
				entry = zip.getNextEntry();
			}
		}
		return names;
	}

}
