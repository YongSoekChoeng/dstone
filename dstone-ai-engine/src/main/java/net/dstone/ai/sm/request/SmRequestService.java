package net.dstone.ai.sm.request;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.FileSystemUtils;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import net.dstone.ai.sm.common.SmStore;
import net.dstone.ai.sm.security.SmUser;
import net.dstone.common.core.BaseObject;
import net.dstone.common.utils.StringUtil;

/**
 * <pre>
 * 업무 요청의 작성, 전달, 질문과 답, 확정까지의 흐름을 맡습니다. 상태 전이는 SmStatus를 따릅니다.
 * 요청의 원본은 DB이고, 내용이 바뀔 때마다 요청 폴더의 00.request.md를 다시 만듭니다.
 * </pre>
 */
@Service
public class SmRequestService extends BaseObject {

	public static final String REQUEST_FILE = "00.request.md";

	private static final String GREETING = "안녕하십니까. 요청하실 내용을 편하게 말씀해 주십시오. 화면 캡처나 문서를 함께 올리셔도 됩니다.\n"
		+ "정해진 순서 없이 직접 쓰시려면 요청서에서 [자유 작성]을 선택하십시오.";

	/** 작성자가 내용을 고칠 수 있는 상태 */
	/** 목록 한 쪽의 요청 수 */
	private static final int PAGE_SIZE = 10;
	private static final List<String> EDITABLE = List.of(SmStatus.DRAFT, SmStatus.REVIEW, SmStatus.FEEDBACK, SmStatus.CONFIRM_WAIT);

	private final ObjectMapper objectMapper = new ObjectMapper();

	@Autowired
	private SmStore store;
	@Autowired
	private SmAttachmentService attachmentService;
	@Autowired
	private DataSource dataSource;

	/* ============================== 조회 ============================== */

	/** 요청 행. 볼 수 없는 사람이면 403 */
	public Map<String, Object> require(String requestId, SmUser user) {
		Map<String, Object> request = this.store.one("selectRequest", SmStore.params("requestId", requestId));
		if (request == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "요청을 찾을 수 없습니다: " + requestId);
		}
		boolean mine = isRequester(request, user) || user.userId().equals(request.get("opsId")) || user.userId().equals(request.get("architectId"))
			|| user.userId().equals(request.get("developerId"));
		if (!user.admin() && !mine) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "이 요청을 볼 권한이 없습니다.");
		}
		return request;
	}

	public Map<String, Object> contentOf(Map<String, Object> request) {
		try {
			return this.objectMapper.readValue(SmContent.text(request.get("contentJson")), new TypeReference<LinkedHashMap<String, Object>>() {
			});
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("요청 내용을 읽지 못했습니다: " + request.get("requestId"), e);
		}
	}

	/** 화면에 보여 줄 요청 하나의 전부 */
	public Map<String, Object> view(String requestId, SmUser user) {
		Map<String, Object> request = this.require(requestId, user);
		Map<String, Object> view = new LinkedHashMap<String, Object>();
		view.put("content", this.contentOf(request));
		request.remove("contentJson");
		view.put("request", request);
		Map<String, Object> key = SmStore.params("requestId", requestId);
		List<Map<String, Object>> messages = this.store.list("selectMessageList", key);
		for (Map<String, Object> message : messages) {
			message.put("choices", this.listOf((String) message.remove("choicesJson")));
		}
		view.put("messages", messages);
		view.put("attachments", this.attachmentService.list(requestId));
		view.put("feedback", this.store.list("selectFeedbackList", key));
		view.put("history", this.store.list("selectHistoryList", key));
		view.put("editable", Boolean.valueOf(isRequester(request, user) && EDITABLE.contains(request.get("status"))));
		view.put("requester", Boolean.valueOf(isRequester(request, user)));
		view.put("ops", Boolean.valueOf(user.admin() || user.userId().equals(request.get("opsId"))));
		return view;
	}

	/**
	 * <pre>
	 * 목록 한 쪽을 {rows, page, pages, total, waiting}으로 돌려줍니다.
	 * 관리자는 모든 요청을, 나머지는 자기 요청만 받습니다. 행의 requester는 내가 쓴 요청인지입니다.
	 * 쪽 번호가 범위를 벗어나면(마지막 쪽의 요청을 지운 경우 등) 가까운 쪽을 보여 줍니다.
	 * </pre>
	 */
	public Map<String, Object> list(String who, SmUser user, List<String> statuses, int page) {
		Map<String, Object> param = SmStore.params("who", who, "userId", user.admin() ? null : user.userId(), "me", user.userId(), "statuses", statuses);
		Map<String, Object> count = this.store.one("selectRequestCount", param);
		long total = ((Number) count.get("total")).longValue();
		int pages = (int) Math.max(1, (total + PAGE_SIZE - 1) / PAGE_SIZE);
		int current = Math.min(Math.max(page, 1), pages);
		param.put("size", Integer.valueOf(PAGE_SIZE));
		param.put("offset", Integer.valueOf((current - 1) * PAGE_SIZE));
		List<Map<String, Object>> rows = this.store.list("selectRequestList", param);
		for (Map<String, Object> row : rows) {
			Map<String, Object> content = this.contentOf(row);
			row.remove("contentJson");
			row.put("requester", Boolean.valueOf(isRequester(row, user)));
			row.put("itemCount", Integer.valueOf(SmContent.items(content).size()));
		}
		Map<String, Object> result = new LinkedHashMap<String, Object>();
		result.put("rows", rows);
		result.put("page", Integer.valueOf(current));
		result.put("pages", Integer.valueOf(pages));
		result.put("total", Long.valueOf(total));
		result.put("waiting", count.get("waiting"));
		return result;
	}

	/** 지금 내용으로 만든 00.request.md */
	public String document(Map<String, Object> request) {
		String requestId = SmContent.text(request.get("requestId"));
		return SmDocumentWriter.write(SmContent.text(request.get("projectId")), SmContent.text(request.get("title")), this.contentOf(request),
			this.attachmentService.list(requestId), this.store.list("selectFeedbackList", SmStore.params("requestId", requestId)));
	}

	/** 요청 폴더의 00.request.md를 다시 만듭니다. */
	public File writeDocument(String requestId) {
		Map<String, Object> request = this.store.one("selectRequest", SmStore.params("requestId", requestId));
		File folder = this.attachmentService.folderOf(SmContent.text(request.get("projectId")), requestId);
		File file = new File(folder, REQUEST_FILE);
		try {
			Files.createDirectories(folder.toPath());
			File temp = File.createTempFile("request", ".tmp", folder);
			Files.writeString(temp.toPath(), this.document(request), StandardCharsets.UTF_8);
			Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			throw new IllegalStateException("요청서 파일을 쓰지 못했습니다: " + file + " (" + e.getMessage() + ")", e);
		}
		return file;
	}

	/* ============================== 작성 ============================== */

	/**
	 * <pre>
	 * 이 사람이 요청서를 쓸 수 있는 시스템 목록입니다. 프로젝트에 연결된 그룹이 없으면 모두에게, 있으면 그 그룹 사람에게만 보입니다.
	 * 관리자는 모두 봅니다. 전산 담당·설계자·개발자 지정에는 쓰지 않습니다.
	 * </pre>
	 */
	public List<Map<String, Object>> projectOptions(SmUser user) {
		return this.store.list("selectProjectOptions", SmStore.params("me", user.userId(), "admin", Boolean.valueOf(user.admin())));
	}

	/** 이 사람이 요청서를 쓸 수 있는 시스템인지 확인합니다. 아니면 400입니다. */
	private void requireWritableProject(SmUser user, String projectId) {
		boolean known = false;
		for (Map<String, Object> project : this.projectOptions(user)) {
			known = known || project.get("projectId").equals(projectId);
		}
		if (!known) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "대상 시스템을 선택해 주십시오.");
		}
	}

	/**
	 * <pre>
	 * 보내기 전(작성 중)에 대상 시스템을 바꿉니다. 요청 폴더가 프로젝트별로 나뉘어 있어서 첨부 파일이 든 폴더를 새 시스템 쪽으로 옮깁니다.
	 * 옮긴 뒤 DB를 바꾸지 못하면 폴더를 되돌립니다.
	 * </pre>
	 */
	public void changeProject(String requestId, SmUser user, String projectId) {
		Map<String, Object> request = this.require(requestId, user);
		requireRequester(request, user);
		requireStatus(request, List.of(SmStatus.DRAFT));
		this.requireWritableProject(user, projectId);
		String before = SmContent.text(request.get("projectId"));
		if (projectId.equals(before)) {
			return;
		}
		File from = this.attachmentService.folderOf(before, requestId);
		File to = this.attachmentService.folderOf(projectId, requestId);
		if (to.exists()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "새 시스템 쪽에 같은 요청 폴더가 이미 있습니다: " + to);
		}
		boolean moved = false;
		try {
			if (from.isDirectory()) {
				Files.createDirectories(to.getParentFile().toPath());
				Files.move(from.toPath(), to.toPath());
				moved = true;
			}
			if (this.store.write("updateProject", SmStore.params("requestId", requestId, "projectId", projectId)) == 0) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 보낸 요청은 대상 시스템을 바꿀 수 없습니다.");
			}
		} catch (IOException e) {
			throw new IllegalStateException("요청 폴더를 옮기지 못했습니다: " + from + " → " + to + " (" + e.getMessage() + ")", e);
		} catch (RuntimeException e) {
			if (moved) {
				try {
					Files.move(to.toPath(), from.toPath());
				} catch (IOException back) {
					this.info("요청 폴더를 되돌리지 못했습니다: " + to + " → " + from + " (" + back.getMessage() + ")");
				}
			}
			throw e;
		}
		this.history(requestId, SmStatus.DRAFT, "대상 시스템 변경: " + before + " → " + projectId, user.userId());
		this.writeDocument(requestId);
	}

	public String create(SmUser user, String projectId, String title, String mode) {
		user.require(SmUser.MENU_WRITE);
		this.requireWritableProject(user, projectId);
		String prefix = "REQ-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + "-";
		String contentJson = this.json(SmContent.create(mode));
		String requestId = null;
		// 같은 번호를 두 사람이 동시에 받으면 다시 매깁니다.
		for (int attempt = 0; requestId == null && attempt < 5; attempt++) {
			String last = this.store.text("selectMaxRequestId", SmStore.params("prefix", prefix));
			int next = last == null ? 1 : Integer.parseInt(last.substring(prefix.length())) + 1;
			String candidate = prefix + String.format("%03d", Integer.valueOf(next));
			try {
				this.store.write("insertRequest", SmStore.params("requestId", candidate, "title", SmContent.cut(StringUtil.isEmpty(title) ? "새 요청" : title.trim(), 200),
					"projectId", projectId, "status", SmStatus.DRAFT, "requesterId", user.userId(), "contentJson", contentJson));
				requestId = candidate;
			} catch (DuplicateKeyException e) {
				this.info("요청 번호가 겹쳐 다시 매깁니다: " + candidate);
			}
		}
		if (requestId == null) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "요청 번호를 만들지 못했습니다. 잠시 뒤에 다시 시도해 주십시오.");
		}
		this.addMessage(requestId, "assistant", null, null, GREETING, null);
		this.history(requestId, SmStatus.DRAFT, "작성 시작", user.userId());
		this.writeDocument(requestId);
		return requestId;
	}

	/** 작성자가 고칠 수 있는 요청 행. 아니면 403/409 */
	public Map<String, Object> requireEditable(String requestId, SmUser user) {
		Map<String, Object> request = this.require(requestId, user);
		requireRequester(request, user);
		requireStatus(request, EDITABLE);
		return request;
	}

	/** 화면에서 직접 고친 제목과 내용을 저장합니다. revision이 다르면 409입니다. */
	public void save(String requestId, SmUser user, String title, Map<?, ?> content, int revision) {
		Map<String, Object> request = this.requireEditable(requestId, user);
		Map<String, Object> normalized;
		try {
			normalized = SmContent.normalize(content, this.contentOf(request));
		} catch (IllegalArgumentException e) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
		}
		String newTitle = StringUtil.isEmpty(title) ? SmContent.text(request.get("title")) : SmContent.cut(title.trim(), 200);
		if (!this.saveContent(requestId, newTitle, normalized, revision)) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "다른 곳에서 먼저 저장했습니다. 화면을 새로 읽었습니다. 다시 수정해 주십시오.");
		}
		this.backToReview(request, user);
		this.writeDocument(requestId);
	}

	public boolean saveContent(String requestId, String title, Map<String, Object> content, int revision) {
		return this.store.write("updateContent", SmStore.params("requestId", requestId, "title", title, "contentJson", this.json(content), "revision", Integer.valueOf(revision))) == 1;
	}

	/** 확정을 기다리던 요청을 작성자가 고치면 다시 검토로 돌립니다. */
	public void backToReview(Map<String, Object> request, SmUser user) {
		if (SmStatus.CONFIRM_WAIT.equals(request.get("status"))) {
			this.move(request, SmStatus.REVIEW, "확정 전에 내용을 수정함", user.userId(), null);
		}
	}

	/** 전산 담당자에게 보냅니다. */
	public void send(String requestId, SmUser user, String opsId, String reason) {
		Map<String, Object> request = this.require(requestId, user);
		requireRequester(request, user);
		requireStatus(request, List.of(SmStatus.DRAFT));
		this.requireAssignable(opsId, SmUser.MENU_REVIEW, "전산 담당자를 선택해 주십시오.");
		boolean missing = false;
		for (Map<String, Object> item : SmContent.items(this.contentOf(request))) {
			if (SmContent.isBlank(item)) {
				throw new ResponseStatusException(HttpStatus.BAD_REQUEST, item.get("id") + " 항목에 내용이 없습니다. 작성하거나 삭제해 주십시오.");
			}
			missing = missing || !SmContent.remaining(item).isEmpty();
		}
		if (missing && StringUtil.isEmpty(reason)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "작성하지 않은 내용이 있습니다. 이대로 보내시려면 사유를 적어 주십시오.");
		}
		this.move(request, SmStatus.REVIEW, "전산팀에 보냄", user.userId(),
			SmStore.params("opsId", opsId, "sendReason", missing ? SmContent.cut(reason.trim(), 1000) : null));
		this.writeDocument(requestId);
	}

	/* ============================== 질문과 확정 ============================== */

	public void ask(String requestId, SmUser user, String itemId, String question) {
		Map<String, Object> request = this.requireOps(requestId, user);
		requireUnlocked(request, user);
		requireStatus(request, List.of(SmStatus.REVIEW, SmStatus.FEEDBACK, SmStatus.CONFIRM_WAIT));
		if (StringUtil.isEmpty(question) || question.trim().isEmpty()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "질문을 입력해 주십시오.");
		}
		this.store.write("insertFeedback", SmStore.params("requestId", requestId, "itemId", itemId, "question", SmContent.cut(question.trim(), 4000), "askedBy", user.userId()));
		if (!SmStatus.FEEDBACK.equals(request.get("status"))) {
			this.move(request, SmStatus.FEEDBACK, "전산팀이 질문함", user.userId(), null);
		}
		this.writeDocument(requestId);
	}

	public void answer(String requestId, SmUser user, long feedbackId, String answer) {
		Map<String, Object> request = this.requireEditable(requestId, user);
		if (StringUtil.isEmpty(answer) || answer.trim().isEmpty()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "답변을 입력해 주십시오.");
		}
		if (this.store.write("updateAnswer", SmStore.params("requestId", requestId, "feedbackId", Long.valueOf(feedbackId), "answer", SmContent.cut(answer.trim(), 4000))) != 1) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "질문을 찾을 수 없습니다.");
		}
		boolean open = false;
		for (Map<String, Object> one : this.store.list("selectFeedbackList", SmStore.params("requestId", requestId))) {
			open = open || one.get("answer") == null;
		}
		if (!open && SmStatus.FEEDBACK.equals(request.get("status"))) {
			this.move(request, SmStatus.REVIEW, "질문에 모두 답함", user.userId(), null);
		}
		this.writeDocument(requestId);
	}

	/** @param note 분석 없이 보내는 사유 등 이력에 덧붙일 말(없으면 null). 분석 상태 확인은 SmRunService.requestConfirm이 합니다. */
	public void requestConfirm(String requestId, SmUser user, String note) {
		Map<String, Object> request = this.requireOps(requestId, user);
		requireStatus(request, List.of(SmStatus.REVIEW));
		this.move(request, SmStatus.CONFIRM_WAIT, "전산팀이 확정을 요청함" + (note == null ? "" : " (" + note + ")"), user.userId(), null);
	}

	public void confirm(String requestId, SmUser user, int revision) {
		Map<String, Object> request = this.require(requestId, user);
		requireRequester(request, user);
		requireStatus(request, List.of(SmStatus.CONFIRM_WAIT));
		if (((Number) request.get("revision")).intValue() != revision) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "화면을 연 뒤에 내용이 바뀌었습니다. 다시 확인해 주십시오.");
		}
		this.move(request, SmStatus.CONFIRMED, "작성자가 확정함", user.userId(), SmStore.params("confirmedDocument", this.document(request)));
		this.writeDocument(requestId);
	}

	/** 작성자가 확정 대신 더 고치겠다고 알립니다. */
	public void revise(String requestId, SmUser user, String note) {
		Map<String, Object> request = this.require(requestId, user);
		requireRequester(request, user);
		requireStatus(request, List.of(SmStatus.CONFIRM_WAIT));
		this.move(request, SmStatus.REVIEW, StringUtil.isEmpty(note) ? "수정할 내용이 있음" : note, user.userId(), null);
	}

	public void reject(String requestId, SmUser user, String note) {
		Map<String, Object> request = this.requireOps(requestId, user);
		requireUnlocked(request, user);
		requireStatus(request, List.of(SmStatus.REVIEW, SmStatus.FEEDBACK, SmStatus.CONFIRM_WAIT, SmStatus.CONFIRMED));
		if (StringUtil.isEmpty(note) || note.trim().isEmpty()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "진행하지 않는 사유를 적어 주십시오.");
		}
		this.move(request, SmStatus.REJECTED, note.trim(), user.userId(), null);
	}

	public void cancel(String requestId, SmUser user) {
		Map<String, Object> request = this.require(requestId, user);
		requireRequester(request, user);
		requireStatus(request, EDITABLE);
		this.move(request, SmStatus.CANCELED, "작성자가 취소함", user.userId(), null);
	}

	/**
	 * <pre>
	 * 작성 중인(전산팀에 보낸 적 없는) 요청을 지웁니다. 대화, 첨부, 이력과 요청 폴더도 함께 지웁니다.
	 * 보낸 뒤의 요청은 지우지 않고 취소(cancel)로 이력을 남깁니다.
	 * </pre>
	 */
	public void delete(String requestId, SmUser user) {
		Map<String, Object> request = this.require(requestId, user);
		requireRequester(request, user);
		requireStatus(request, List.of(SmStatus.DRAFT));
		final Map<String, Object> param = SmStore.params("requestId", requestId);
		new TransactionTemplate(new DataSourceTransactionManager(this.dataSource)).executeWithoutResult(new Consumer<TransactionStatus>() {
			@Override
			public void accept(TransactionStatus status) {
				// 요청 행을 먼저 지운다. 그 사이에 보냈으면 0건이라 딸린 것도 두고 끝낸다
				if (store.write("deleteDraftRequest", param) != 1) {
					throw new ResponseStatusException(HttpStatus.CONFLICT, "지금 상태에서는 할 수 없습니다. 화면을 새로 읽어 주십시오.");
				}
				store.write("deleteMessages", param);
				store.write("deleteAttachments", param);
				store.write("deleteHistories", param);
			}
		});
		File folder = this.attachmentService.folderOf(SmContent.text(request.get("projectId")), requestId);
		try {
			FileSystemUtils.deleteRecursively(folder.toPath());
		} catch (IOException e) {
			this.warn("삭제한 요청의 폴더를 지우지 못했습니다: " + folder + " (" + e.getMessage() + ")");
		}
	}

	/* ============================== 공통 ============================== */

	public Map<String, Object> requireOps(String requestId, SmUser user) {
		user.require(SmUser.MENU_REVIEW);
		Map<String, Object> request = this.require(requestId, user);
		if (!user.admin() && !user.userId().equals(request.get("opsId"))) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "이 요청의 전산 담당자만 할 수 있습니다.");
		}
		return request;
	}

	public void requireAssignable(String userId, String menuId, String message) {
		for (Map<String, Object> one : this.store.list("selectUsersByMenu", SmStore.params("menuId", menuId))) {
			if (one.get("userId").equals(userId)) {
				return;
			}
		}
		throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
	}

	/** 상태를 바꾸고 이력을 남깁니다. 그 사이 상태가 바뀌었으면 409입니다. */
	public void move(Map<String, Object> request, String status, String note, String actorId, Map<String, Object> more) {
		Map<String, Object> param = SmStore.params("requestId", request.get("requestId"), "status", status, "expected", request.get("status"),
			"opsId", null, "architectId", null, "developerId", null, "sendReason", null, "confirmedDocument", null);
		if (more != null) {
			param.putAll(more);
		}
		if (this.store.write("updateStatus", param) != 1) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "요청 상태가 그사이 바뀌었습니다. 화면을 새로 읽어 주십시오.");
		}
		request.put("status", status);
		this.history(SmContent.text(request.get("requestId")), status, note, actorId);
	}

	private void history(String requestId, String status, String note, String actorId) {
		this.store.write("insertHistory", SmStore.params("requestId", requestId, "status", status, "note", SmContent.cut(note, 1000), "actorId", actorId));
	}

	public void addMessage(String requestId, String role, String authorId, String itemId, String body, List<?> choices) {
		this.store.write("insertMessage", SmStore.params("requestId", requestId, "role", role, "authorId", authorId, "itemId", itemId, "body", body,
			"choicesJson", choices == null || choices.isEmpty() ? null : this.json(choices)));
	}

	private List<Object> listOf(String json) {
		if (StringUtil.isEmpty(json)) {
			return new ArrayList<Object>();
		}
		try {
			return this.objectMapper.readValue(json, new TypeReference<List<Object>>() {
			});
		} catch (JsonProcessingException e) {
			return new ArrayList<Object>();
		}
	}

	private String json(Object value) {
		try {
			return this.objectMapper.writeValueAsString(value);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("저장할 값을 JSON으로 바꾸지 못했습니다.", e);
		}
	}

	private static boolean isRequester(Map<String, Object> request, SmUser user) {
		return user.userId().equals(request.get("requesterId"));
	}

	private static void requireRequester(Map<String, Object> request, SmUser user) {
		if (!isRequester(request, user)) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "작성자만 할 수 있습니다.");
		}
	}

	/** 현업의 답이나 확정을 기다리는 동안에는 전산 쪽의 변경을 409로 거절합니다. 현업이 응답하지 않을 때 처리할 수 있게 관리자는 통과합니다. */
	public static void requireUnlocked(Map<String, Object> request, SmUser user) {
		String reason = SmStatus.lockReason(request.get("status"));
		if (reason != null && !user.admin()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, reason);
		}
	}

	private static void requireStatus(Map<String, Object> request, List<String> allowed) {
		if (!allowed.contains(request.get("status"))) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "지금 상태에서는 할 수 없습니다. 화면을 새로 읽어 주십시오.");
		}
	}

}
