package net.dstone.ai.sm.api;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.util.unit.DataSize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import jakarta.servlet.http.HttpServletRequest;
import net.dstone.ai.common.exception.ProviderErrorMessage;
import net.dstone.ai.sm.common.SmSettings;
import net.dstone.ai.sm.assist.SmAssistService;
import net.dstone.ai.sm.chat.SmChatService;
import net.dstone.ai.sm.common.SmStore;
import net.dstone.ai.sm.request.SmAttachmentService;
import net.dstone.ai.sm.request.SmContent;
import net.dstone.ai.sm.request.SmRequestService;
import net.dstone.ai.sm.request.SmStatus;
import net.dstone.ai.sm.run.SmRunService;
import net.dstone.ai.sm.security.SmUser;
import net.dstone.ai.sm.split.SmSplitService;
import net.dstone.common.annotation.NoAspectLog;
import net.dstone.common.core.BaseObject;
import net.dstone.common.web.console.ConsoleLoginFilter;
import net.dstone.common.web.console.SessionUser;
import net.dstone.common.web.console.management.ConsoleManagementService;

/**
 * <pre>
 * SM 업무 요청 화면의 API입니다. /console/** 아래라 로그인해야 쓸 수 있고(ConsoleLoginFilter),
 * 할 수 있는 일은 메뉴 권한(SmUser)과 요청의 담당자로 다시 확인합니다.
 * 거절하면 {status, message}를 돌려줍니다.
 * </pre>
 */
@RestController
@RequestMapping("/console/sm")
@NoAspectLog
public class SmController extends BaseObject {

	@Autowired
	private SmStore store;
	@Autowired
	private SmRequestService requestService;
	@Autowired
	private SmChatService chatService;
	@Autowired
	private SmAssistService assistService;
	@Autowired
	private SmSplitService splitService;
	@Autowired
	private SmRunService runService;
	@Autowired
	private SmSettings smSettings;
	@Autowired
	private SmAttachmentService attachmentService;
	@Autowired
	private ConsoleManagementService consoleManagementService;

	/** 첨부 파일 하나의 크기 상한(spring.servlet.multipart.max-file-size) */
	@Value("${spring.servlet.multipart.max-file-size:20MB}")
	private DataSize maxFileSize;

	/** 화면이 처음 읽는 선택 값(대상 시스템, 담당자, 내가 할 수 있는 일) */
	@GetMapping("/options")
	public Map<String, Object> options(HttpServletRequest servletRequest) {
		SmUser user = this.user(servletRequest);
		Map<String, Object> options = new LinkedHashMap<String, Object>();
		options.put("userId", user.userId());
		options.put("admin", Boolean.valueOf(user.admin()));
		options.put("fields", SmContent.FIELDS);
		options.put("optionalFields", SmContent.OPTIONAL);
		options.put("projects", this.requestService.projectOptions(user));
		options.put("opsUsers", this.usersOf(SmUser.MENU_REVIEW));
		options.put("architects", this.usersOf(SmUser.MENU_DESIGN));
		options.put("developers", this.usersOf(SmUser.MENU_DEVELOP));
		// 화면이 올리기 전에 크기를 확인한다
		options.put("maxFileBytes", Long.valueOf(this.maxFileSize.toBytes()));
		return options;
	}

	/** @param scope mine(내가 쓴 것) / ops(내가 검토) / design(내가 설계) / dev(내가 개발). 관리자는 어느 scope든 담당자와 관계없이 모두 봅니다 */
	@SuppressWarnings("unchecked")
	@GetMapping("/requests")
	public Map<String, Object> requests(@RequestParam(defaultValue = "mine") String scope, @RequestParam(defaultValue = "1") int page, HttpServletRequest servletRequest) {
		SmUser user = this.user(servletRequest);
		String who = "requester";
		List<String> statuses = null;
		if ("ops".equals(scope)) {
			user.require(SmUser.MENU_REVIEW);
			who = "ops";
			statuses = List.of(SmStatus.REVIEW, SmStatus.FEEDBACK, SmStatus.CONFIRM_WAIT, SmStatus.CONFIRMED, SmStatus.DESIGN, SmStatus.DEVELOP, SmStatus.DONE, SmStatus.REJECTED);
		} else if ("design".equals(scope)) {
			user.require(SmUser.MENU_DESIGN);
			who = "architect";
			statuses = List.of(SmStatus.DESIGN, SmStatus.DEVELOP, SmStatus.DONE);
		} else if ("dev".equals(scope)) {
			user.require(SmUser.MENU_DEVELOP);
			who = "developer";
			statuses = List.of(SmStatus.DESIGN, SmStatus.DEVELOP, SmStatus.DONE);
		} else {
			user.require(SmUser.MENU_WRITE);
		}
		Map<String, Object> result = this.requestService.list(who, user, statuses, page);
		List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("rows");
		for (Map<String, Object> row : rows) {
			this.runService.sync(row);
			if (!"requester".equals(who)) {
				List<Map<String, Object>> runs = this.runService.runs((String) row.get("requestId"));
				row.put("run", runs.isEmpty() ? null : this.runService.markActions(runs.subList(0, 1), row.get("status"), user).get(0));
				row.put("assistBusy", Boolean.valueOf(this.assistService.isBusy((String) row.get("requestId"))));
			}
		}
		return result;
	}

	@PostMapping("/requests")
	public Map<String, Object> create(@RequestBody Map<String, Object> body, HttpServletRequest servletRequest) {
		SmUser user = this.user(servletRequest);
		return answer("requestId", this.requestService.create(user, text(body, "projectId"), text(body, "title"), text(body, "mode")));
	}

	@SuppressWarnings("unchecked")
	@GetMapping("/requests/{requestId}")
	public Map<String, Object> detail(@PathVariable String requestId, HttpServletRequest servletRequest) {
		SmUser user = this.user(servletRequest);
		this.runService.sync(this.requestService.require(requestId, user));
		Map<String, Object> view = this.requestService.view(requestId, user);
		// 실행 정보는 전산 쪽 사람에게만 보여 줍니다.
		if (!Boolean.TRUE.equals(view.get("requester")) || user.admin()) {
			Object status = ((Map<String, Object>) view.get("request")).get("status");
			List<Map<String, Object>> runs = this.runService.markActions(this.runService.runs(requestId), status, user);
			view.put("runs", runs);
			view.put("decisionDocuments", this.smSettings.decisionDocuments());
			view.put("hiddenDocuments", this.smSettings.hiddenDocuments());
			view.put("fixGuide", this.smSettings.fixGuide());
			view.put("adminOnlyDecisions", user.admin() ? Collections.emptyMap() : this.smSettings.adminOnlyDecisions());
			view.put("analysis", this.runService.analysisState((Map<String, Object>) view.get("request"), runs));
		}
		return view;
	}

	/** 보내기 전에 대상 시스템을 바꿉니다(첨부 파일도 함께 옮깁니다). */
	@PostMapping("/requests/{requestId}/project")
	public Map<String, Object> changeProject(@PathVariable String requestId, @RequestBody Map<String, Object> body, HttpServletRequest servletRequest) {
		this.requestService.changeProject(requestId, this.user(servletRequest), text(body, "projectId"));
		return answer("ok", Boolean.TRUE);
	}

	@PutMapping("/requests/{requestId}")
	public Map<String, Object> save(@PathVariable String requestId, @RequestBody Map<String, Object> body, HttpServletRequest servletRequest) {
		Object content = body.get("content");
		this.requestService.save(requestId, this.user(servletRequest), text(body, "title"), content instanceof Map<?, ?> map ? map : null, (int) number(body, "revision"));
		return answer("ok", Boolean.TRUE);
	}

	@PostMapping("/requests/{requestId}/messages")
	public Map<String, Object> message(@PathVariable String requestId, @RequestBody Map<String, Object> body, HttpServletRequest servletRequest) {
		List<Long> attachmentIds = new ArrayList<Long>();
		if (body.get("attachmentIds") instanceof List<?> list) {
			for (Object id : list) {
				if (id instanceof Number value) {
					attachmentIds.add(Long.valueOf(value.longValue()));
				}
			}
		}
		return this.chatService.turn(requestId, this.user(servletRequest), text(body, "itemId"), text(body, "text"), attachmentIds);
	}

	@PostMapping("/requests/{requestId}/attachments")
	public Map<String, Object> upload(@PathVariable String requestId, @RequestParam("file") MultipartFile file, @RequestParam(required = false) String itemId, HttpServletRequest servletRequest) {
		Map<String, Object> request = this.requestService.requireEditable(requestId, this.user(servletRequest));
		Map<String, Object> row = this.attachmentService.add((String) request.get("projectId"), requestId, itemId, file);
		this.requestService.writeDocument(requestId);
		return answer("attachmentId", row.get("attachmentId"));
	}

	@GetMapping("/requests/{requestId}/attachments/{attachmentId}")
	public ResponseEntity<Object> download(@PathVariable String requestId, @PathVariable long attachmentId, HttpServletRequest servletRequest) {
		Map<String, Object> request = this.requestService.require(requestId, this.user(servletRequest));
		Map<String, Object> attachment = this.attachmentOf(requestId, attachmentId);
		File file = this.attachmentService.fileOf((String) request.get("projectId"), requestId, attachment);
		if (!file.isFile()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "파일이 없습니다.");
		}
		String mediaType = (String) attachment.get("mediaType");
		// 이미지만 화면에서 바로 보여 주고, 나머지는 내려받게 합니다.
		boolean image = mediaType.startsWith("image/");
		ContentDisposition disposition = (image ? ContentDisposition.inline() : ContentDisposition.attachment())
			.filename((String) attachment.get("fileName"), StandardCharsets.UTF_8).build();
		return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString()).header("X-Content-Type-Options", "nosniff")
			.contentType(image ? MediaType.parseMediaType(mediaType) : MediaType.APPLICATION_OCTET_STREAM).body((Object) new FileSystemResource(file));
	}

	@DeleteMapping("/requests/{requestId}/attachments/{attachmentId}")
	public Map<String, Object> deleteAttachment(@PathVariable String requestId, @PathVariable long attachmentId, HttpServletRequest servletRequest) {
		Map<String, Object> request = this.requestService.requireEditable(requestId, this.user(servletRequest));
		this.attachmentService.delete((String) request.get("projectId"), requestId, this.attachmentOf(requestId, attachmentId));
		this.requestService.writeDocument(requestId);
		return answer("ok", Boolean.TRUE);
	}

	@PostMapping("/requests/{requestId}/check")
	public Map<String, Object> check(@PathVariable String requestId, HttpServletRequest servletRequest) {
		return answer("findings", this.chatService.check(requestId, this.user(servletRequest)));
	}

	@GetMapping("/requests/{requestId}/document")
	public Map<String, Object> document(@PathVariable String requestId, HttpServletRequest servletRequest) {
		return answer("text", this.requestService.document(this.requestService.require(requestId, this.user(servletRequest))));
	}

	@PostMapping("/requests/{requestId}/send")
	public Map<String, Object> send(@PathVariable String requestId, @RequestBody Map<String, Object> body, HttpServletRequest servletRequest) {
		this.requestService.send(requestId, this.user(servletRequest), text(body, "opsId"), text(body, "reason"));
		return answer("ok", Boolean.TRUE);
	}

	@PostMapping("/requests/{requestId}/feedback")
	public Map<String, Object> ask(@PathVariable String requestId, @RequestBody Map<String, Object> body, HttpServletRequest servletRequest) {
		this.runService.requireIdle(requestId, this.user(servletRequest));
		this.requestService.ask(requestId, this.user(servletRequest), text(body, "itemId"), text(body, "question"));
		return answer("ok", Boolean.TRUE);
	}

	@PostMapping("/requests/{requestId}/feedback/polish")
	public Map<String, Object> polish(@PathVariable String requestId, @RequestBody Map<String, Object> body, HttpServletRequest servletRequest) {
		return answer("question", this.chatService.polish(requestId, this.user(servletRequest), text(body, "itemId"), text(body, "question")));
	}

	@PostMapping("/requests/{requestId}/feedback/{feedbackId}/answer")
	public Map<String, Object> reply(@PathVariable String requestId, @PathVariable long feedbackId, @RequestBody Map<String, Object> body, HttpServletRequest servletRequest) {
		this.requestService.answer(requestId, this.user(servletRequest), feedbackId, text(body, "answer"));
		return answer("ok", Boolean.TRUE);
	}

	@PostMapping("/requests/{requestId}/confirm-request")
	public Map<String, Object> requestConfirm(@PathVariable String requestId, @RequestBody(required = false) Map<String, Object> body,
			HttpServletRequest servletRequest) {
		this.runService.requestConfirm(requestId, this.user(servletRequest), body == null ? null : text(body, "reason"));
		return answer("ok", Boolean.TRUE);
	}

	@PostMapping("/requests/{requestId}/confirm")
	public Map<String, Object> confirm(@PathVariable String requestId, @RequestBody Map<String, Object> body, HttpServletRequest servletRequest) {
		this.requestService.confirm(requestId, this.user(servletRequest), (int) number(body, "revision"));
		return answer("ok", Boolean.TRUE);
	}

	@PostMapping("/requests/{requestId}/revise")
	public Map<String, Object> revise(@PathVariable String requestId, @RequestBody Map<String, Object> body, HttpServletRequest servletRequest) {
		this.requestService.revise(requestId, this.user(servletRequest), text(body, "note"));
		return answer("ok", Boolean.TRUE);
	}

	@PostMapping("/requests/{requestId}/reject")
	public Map<String, Object> reject(@PathVariable String requestId, @RequestBody Map<String, Object> body, HttpServletRequest servletRequest) {
		this.runService.requireIdle(requestId, this.user(servletRequest));
		this.requestService.reject(requestId, this.user(servletRequest), text(body, "note"));
		return answer("ok", Boolean.TRUE);
	}

	/** 작성 중인 요청 삭제(작성자만) */
	@DeleteMapping("/requests/{requestId}")
	public Map<String, Object> delete(@PathVariable String requestId, HttpServletRequest servletRequest) {
		this.requestService.delete(requestId, this.user(servletRequest));
		return answer("ok", Boolean.TRUE);
	}

	@PostMapping("/requests/{requestId}/cancel")
	public Map<String, Object> cancel(@PathVariable String requestId, HttpServletRequest servletRequest) {
		this.requestService.cancel(requestId, this.user(servletRequest));
		return answer("ok", Boolean.TRUE);
	}

	@PostMapping("/requests/{requestId}/review-run")
	public Map<String, Object> reviewRun(@PathVariable String requestId, HttpServletRequest servletRequest) {
		return answer("executionId", this.runService.startReview(requestId, this.user(servletRequest)));
	}

	@PostMapping("/requests/{requestId}/main-run")
	public Map<String, Object> mainRun(@PathVariable String requestId, @RequestBody Map<String, Object> body, HttpServletRequest servletRequest) {
		return answer("executionId", this.runService.startMain(requestId, this.user(servletRequest), text(body, "architectId"), text(body, "developerId")));
	}

	/** 가장 최근 실행이 만든 분석·설계 문서. 작성자(현업)에게는 보여 주지 않습니다. */
	@GetMapping("/requests/{requestId}/documents")
	public List<Map<String, Object>> documents(@PathVariable String requestId, HttpServletRequest servletRequest) {
		SmUser user = this.user(servletRequest);
		Map<String, Object> request = this.requestService.require(requestId, user);
		if (!user.admin() && user.userId().equals(request.get("requesterId")) && !user.userId().equals(request.get("opsId"))) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "담당자만 볼 수 있습니다.");
		}
		return this.runService.documents(requestId);
	}

	/** 실행의 결정 목록에 적힌 기본안. 그 실행을 볼 수 있는 사람만 읽습니다 */
	@GetMapping("/requests/{requestId}/runs/{executionId}/decisions")
	public Map<String, Object> decisionDefaults(@PathVariable String requestId, @PathVariable String executionId, HttpServletRequest servletRequest) {
		return this.assistService.decisionDefaults(requestId, executionId, this.user(servletRequest));
	}

	/* ============================== 도우미 ============================== */

	/** 현업요청 검토 화면의 도우미 대화. 읽기만 하고 도우미를 부르지 않습니다 */
	/** 적은 의견이 어느 결정에 해당하는지 추천합니다. 결정을 보내지는 않습니다. */
	@PostMapping("/requests/{requestId}/runs/{executionId}/route-advice")
	public Map<String, Object> routeAdvice(@PathVariable String requestId, @PathVariable String executionId, @RequestBody Map<String, Object> body,
		HttpServletRequest servletRequest) {
		return this.assistService.adviseRoute(requestId, executionId, this.user(servletRequest), text(body, "opinion"));
	}

	@GetMapping("/requests/{requestId}/assist")
	public Map<String, Object> requestAssist(@PathVariable String requestId, HttpServletRequest servletRequest) {
		return this.assistService.view(requestId, null, this.user(servletRequest));
	}

	/** 현업요청 검토 화면에서 도우미에게 말하기. 본문 {message} 또는 {recheck: true}. 실행 화면의 것과 같고 문서는 고치지 않습니다 */
	@PostMapping("/requests/{requestId}/assist")
	public Map<String, Object> requestTalk(@PathVariable String requestId, @RequestBody Map<String, Object> body, HttpServletRequest servletRequest) {
		if (Boolean.TRUE.equals(body.get("recheck"))) {
			return this.assistService.recheck(requestId, null, this.user(servletRequest));
		}
		return this.assistService.talk(requestId, null, this.user(servletRequest), text(body, "message"));
	}

	/** 실행 화면의 도우미 대화. 읽기만 하고 도우미를 부르지 않습니다 */
	@GetMapping("/requests/{requestId}/runs/{executionId}/assist")
	public Map<String, Object> assist(@PathVariable String requestId, @PathVariable String executionId, HttpServletRequest servletRequest) {
		return this.assistService.view(requestId, executionId, this.user(servletRequest));
	}

	/** 도우미에게 말하기. 본문 {message}. 답은 뒤에서 만들고, 화면은 busy가 풀릴 때까지 다시 읽습니다. {recheck: true}면 점검을 합니다 */
	@PostMapping("/requests/{requestId}/runs/{executionId}/assist")
	public Map<String, Object> talk(@PathVariable String requestId, @PathVariable String executionId, @RequestBody Map<String, Object> body,
			HttpServletRequest servletRequest) {
		if (Boolean.TRUE.equals(body.get("recheck"))) {
			return this.assistService.recheck(requestId, executionId, this.user(servletRequest));
		}
		return this.assistService.talk(requestId, executionId, this.user(servletRequest), text(body, "message"));
	}

	/** 도우미의 수정 제안 하나를 반영하거나 무시합니다. 본문 {messageId, index, action: apply|ignore} */
	@PostMapping("/requests/{requestId}/runs/{executionId}/assist/proposal")
	public Map<String, Object> proposal(@PathVariable String requestId, @PathVariable String executionId, @RequestBody Map<String, Object> body,
			HttpServletRequest servletRequest) {
		return this.assistService.decideProposal(requestId, executionId, this.user(servletRequest), number(body, "messageId"), (int) number(body, "index"),
			text(body, "action"));
	}

	/* ============================== 공통 ============================== */

	@GetMapping("/requests/{requestId}/plan")
	public Map<String, Object> plan(@PathVariable String requestId, HttpServletRequest servletRequest) {
		return this.splitService.load(requestId, this.user(servletRequest));
	}

	/** [작업 나누기] 단계표 저장. 본문 {plan, revision} */
	@PutMapping("/requests/{requestId}/plan")
	public Map<String, Object> savePlan(@PathVariable String requestId, @RequestBody Map<String, Object> body, HttpServletRequest servletRequest) {
		if (!(body.get("plan") instanceof Map<?, ?> plan)) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "plan 값이 필요합니다.");
		}
		return this.splitService.save(requestId, this.user(servletRequest), plan, (int) number(body, "revision"));
	}

	/** [작업 나누기] 초안. 저장하지 않습니다. */
	@PostMapping("/requests/{requestId}/split-draft")
	public Map<String, Object> splitDraft(@PathVariable String requestId, @RequestBody Map<String, Object> body, HttpServletRequest servletRequest) {
		return this.splitService.draft(requestId, this.user(servletRequest), text(body, "current"));
	}

	@ExceptionHandler(ResponseStatusException.class)
	public ResponseEntity<Object> rejected(ResponseStatusException e) {
		return errorOf(e.getStatusCode().value(), e.getReason());
	}

	@ExceptionHandler(MaxUploadSizeExceededException.class)
	public ResponseEntity<Object> tooLarge(MaxUploadSizeExceededException e) {
		return errorOf(HttpStatus.BAD_REQUEST.value(), "파일이 너무 큽니다. 파일 하나는 " + this.maxFileSize.toMegabytes() + "MB까지 올릴 수 있습니다.");
	}

	/** LLM 호출 실패 등. 현업 화면에 내부 사정을 보이지 않고, 원인은 로그에 남깁니다. */
	@ExceptionHandler(RuntimeException.class)
	public ResponseEntity<Object> failed(RuntimeException e) {
		this.error("업무 요청 처리 실패: " + ProviderErrorMessage.of(e) + "\n" + ProviderErrorMessage.stackTraceOf(e));
		return errorOf(HttpStatus.INTERNAL_SERVER_ERROR.value(), "처리하지 못했습니다. 입력한 내용은 그대로 두었으니 잠시 뒤에 다시 시도해 주십시오.");
	}

	private SmUser user(HttpServletRequest request) {
		SessionUser session = ConsoleLoginFilter.currentUser(request);
		if (session == null) {
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다.");
		}
		Set<String> menus = new LinkedHashSet<String>();
		for (Map<String, Object> menu : this.consoleManagementService.menusOf(session.getUserId())) {
			menus.add((String) menu.get("menuId"));
		}
		return new SmUser(session.getUserId(), session.isAdmin(), menus);
	}

	private List<Map<String, Object>> usersOf(String menuId) {
		return this.store.list("selectUsersByMenu", SmStore.params("menuId", menuId));
	}

	private Map<String, Object> attachmentOf(String requestId, long attachmentId) {
		for (Map<String, Object> one : this.attachmentService.list(requestId)) {
			if (((Number) one.get("attachmentId")).longValue() == attachmentId) {
				return one;
			}
		}
		throw new ResponseStatusException(HttpStatus.NOT_FOUND, "첨부를 찾을 수 없습니다.");
	}

	private static ResponseEntity<Object> errorOf(int status, String message) {
		Map<String, Object> body = new LinkedHashMap<String, Object>();
		body.put("status", Integer.valueOf(status));
		body.put("message", message);
		return ResponseEntity.status(status).body((Object) body);
	}

	private static Map<String, Object> answer(String key, Object value) {
		Map<String, Object> body = new LinkedHashMap<String, Object>();
		body.put(key, value);
		return body;
	}

	private static String text(Map<String, Object> body, String key) {
		Object value = body.get(key);
		return value == null ? null : String.valueOf(value);
	}

	private static long number(Map<String, Object> body, String key) {
		if (body.get(key) instanceof Number value) {
			return value.longValue();
		}
		throw new ResponseStatusException(HttpStatus.BAD_REQUEST, key + " 값이 필요합니다.");
	}

}
