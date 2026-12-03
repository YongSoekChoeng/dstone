package net.dstone.ai.sm.request;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.ai.content.Media;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.MimeType;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import net.dstone.ai.common.webpage.WebBundleReader;
import net.dstone.ai.sm.chat.SmChatService;
import net.dstone.ai.sm.common.SmSettings;
import net.dstone.ai.sm.common.SmStore;
import net.dstone.common.core.BaseObject;
import net.dstone.common.utils.StringUtil;

/**
 * <pre>
 * 요청에 붙인 파일을 요청 폴더의 attachments에 저장합니다.
 * 문서는 올릴 때 글자를 뽑아 두고, 이미지는 대화 Agent가 읽은 설명을 나중에 적습니다.
 * </pre>
 */
@Service
public class SmAttachmentService extends BaseObject {

	/** 받는 확장자와 파일 종류. 여기에 없는 파일은 받지 않습니다. */
	private static final Map<String, String> TYPES = new LinkedHashMap<String, String>();
	static {
		TYPES.put("png", "image/png");
		TYPES.put("jpg", "image/jpeg");
		TYPES.put("jpeg", "image/jpeg");
		TYPES.put("gif", "image/gif");
		TYPES.put("webp", "image/webp");
		TYPES.put("pdf", "application/pdf");
		TYPES.put("doc", "application/msword");
		TYPES.put("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
		TYPES.put("xls", "application/vnd.ms-excel");
		TYPES.put("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
		TYPES.put("ppt", "application/vnd.ms-powerpoint");
		TYPES.put("pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation");
		TYPES.put("hwp", "application/x-hwp");
		TYPES.put("hwpx", "application/hwp+zip");
		TYPES.put("txt", "text/plain");
		TYPES.put("md", "text/markdown");
		TYPES.put("csv", "text/csv");
		// 화면: HTML 한 장, 또는 HTML·스크립트·CSS·그림을 묶은 zip. 입력 칸·버튼과 버튼이 하는 일을 요약해 둔다
		TYPES.put("html", "text/html");
		TYPES.put("htm", "text/html");
		TYPES.put("zip", "application/zip");
	}

	private static final int MAX_TEXT = 20000;
	private static final int MAX_FILES = 30;

	@Autowired
	private SmStore store;
	@Autowired
	private SmSettings settings;

	/** 요청 폴더({루트}/{프로젝트ID}/{요청 번호}) */
	public File folderOf(String projectId, String requestId) {
		return new File(new File(this.settings.requestRoot(), safeName(projectId)), safeName(requestId));
	}

	public List<Map<String, Object>> list(String requestId) {
		return this.store.list("selectAttachmentList", SmStore.params("requestId", requestId));
	}

	/**
	 * 파일을 저장하고 첨부 행을 돌려줍니다.
	 *
	 * @param projectId 프로젝트ID
	 * @param requestId 요청 번호
	 * @param itemId    연결할 항목(없으면 null)
	 * @param file      올린 파일
	 */
	public Map<String, Object> add(String projectId, String requestId, String itemId, MultipartFile file) {
		String fileName = file.getOriginalFilename() == null ? "" : new File(file.getOriginalFilename().replace('\\', '/')).getName();
		// 붙여 넣은 캡처는 이름이 없을 수 있습니다.
		if (StringUtil.isEmpty(fileName)) {
			fileName = "capture.png";
		}
		String extension = fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
		String mediaType = TYPES.get(extension);
		if (mediaType == null) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "올릴 수 없는 형식입니다. 이미지, PDF, 오피스 문서, 글자 파일, 화면(HTML, zip)만 올릴 수 있습니다.");
		}
		if (file.isEmpty()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "빈 파일입니다.");
		}
		if (this.list(requestId).size() >= MAX_FILES) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "첨부는 요청 하나에 " + MAX_FILES + "개까지입니다.");
		}
		File folder = new File(this.folderOf(projectId, requestId), "attachments");
		String storedName = UUID.randomUUID().toString().substring(0, 8) + "-" + safeName(fileName);
		File target = new File(folder, storedName);
		try {
			Files.createDirectories(folder.toPath());
			file.transferTo(target.getAbsoluteFile());
		} catch (IOException e) {
			throw new IllegalStateException("첨부 파일을 저장하지 못했습니다: " + e.getMessage(), e);
		}
		Map<String, Object> row = SmStore.params("requestId", requestId, "itemId", itemId, "fileName", SmContent.cut(fileName, 300), "storedName", storedName,
			"mediaType", mediaType, "fileSize", Long.valueOf(target.length()), "contentText", mediaType.startsWith("image/") ? null : this.extract(target, mediaType, fileName));
		this.store.write("insertAttachment", row);
		return row;
	}

	public File fileOf(String projectId, String requestId, Map<String, Object> attachment) {
		return new File(new File(this.folderOf(projectId, requestId), "attachments"), safeName(SmContent.text(attachment.get("storedName"))));
	}

	/** 대화 Agent에 함께 보낼 이미지 */
	public Media mediaOf(File file, String mediaType) {
		return new Media(MimeType.valueOf(mediaType), new FileSystemResource(file));
	}

	public void delete(String projectId, String requestId, Map<String, Object> attachment) {
		this.store.write("deleteAttachment", SmStore.params("requestId", requestId, "attachmentId", attachment.get("attachmentId")));
		File file = this.fileOf(projectId, requestId, attachment);
		if (file.isFile() && !file.delete()) {
			this.warn("첨부 파일을 지우지 못했습니다: " + file);
		}
	}

	/**
	 * <pre>
	 * 문서에서 글자를 뽑습니다. 못 읽으면 null(파일은 그대로 둡니다).
	 * 화면(HTML, zip)은 본문 글자 대신 화면별 기능 요약(입력 칸, 버튼 → 함수 → 서버 주소 …)을 만듭니다.
	 * 대화 Agent에는 첨부 하나에 SmChatService.PROMPT_ATTACHMENT_CHARS 까지만 가므로 요약도 그 길이에 맞춥니다.
	 * </pre>
	 */
	private String extract(File file, String mediaType, String fileName) {
		try {
			if ("text/html".equals(mediaType)) {
				return WebBundleReader.summarizeHtml(fileName, Files.readAllBytes(file.toPath()), SmChatService.PROMPT_ATTACHMENT_CHARS);
			}
			if ("application/zip".equals(mediaType)) {
				return WebBundleReader.summarizeZip(file, SmChatService.PROMPT_ATTACHMENT_CHARS);
			}
			StringBuilder text = new StringBuilder();
			for (Document document : new TikaDocumentReader(new FileSystemResource(file)).read()) {
				if (document.getText() != null) {
					text.append(document.getText().strip()).append("\n");
				}
			}
			String result = text.toString().strip();
			if (result.length() > MAX_TEXT) {
				result = result.substring(0, MAX_TEXT) + "\n…(뒷부분 생략)";
			}
			return result.isEmpty() ? null : result;
		} catch (IOException | RuntimeException e) {
			this.warn("첨부에서 글자를 뽑지 못했습니다(" + file.getName() + "): " + e.getMessage());
			return null;
		}
	}

	/** 폴더·파일 이름으로 쓸 수 없는 글자를 _로 바꿉니다. */
	static String safeName(String name) {
		String safe = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
		if (safe.length() > 120) {
			safe = safe.substring(safe.length() - 120);
		}
		return safe.equals(".") || safe.equals("..") || safe.isEmpty() ? "_" : safe;
	}

}
