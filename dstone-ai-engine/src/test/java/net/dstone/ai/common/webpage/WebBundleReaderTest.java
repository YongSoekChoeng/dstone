package net.dstone.ai.common.webpage;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * <pre>
 * 첨부한 화면(HTML, zip)의 기능 요약을 확인합니다(Spring 컨텍스트 없음).
 * 테스트용 화면과 zip 은 여기서 만듭니다.
 * </pre>
 */
public class WebBundleReaderTest {

	@TempDir
	File temp;

	private static final String LIST_HTML = String.join("\n",
			"<html><head><title>주문 목록</title>",
			"<script src=\"js/jquery-3.7.1.min.js\"></script>",
			"<script src=\"js/common.js\"></script>",
			"<script src=\"./js/list.js?v=3\"></script>",
			"</head><body>",
			"<h1>주문 조회</h1>",
			"<table><tr><th>주문일자</th><td><input type=\"date\" name=\"orderDate\" required></td></tr>",
			"<tr><th>거래처</th><td><select name=\"custCd\" id=\"custCd\"><option>A상사</option><option>B물산</option></select></td></tr></table>",
			"<label for=\"memo\">비고</label><textarea id=\"memo\" name=\"memo\"></textarea>",
			"<input type=\"hidden\" name=\"tranId\" value=\"ORD0100\">",
			"<button id=\"btnSearch\" type=\"button\">조회</button>",
			"<button id=\"btnDetail\" type=\"button\">상세</button>",
			"<table><thead><tr><th>주문번호</th><th>거래처</th><th>금액</th></tr></thead><tbody></tbody></table>",
			"<a href=\"help.html\">도움말</a>",
			"</body></html>");

	private static final String LIST_JS = String.join("\n",
			"$(function () {",
			"  fnInit();",
			"  $('#btnSearch').on('click', fnSearch);",
			"  $('#btnDetail').click(function () { location.href = 'order/detail.html'; });",
			"  $('#custCd').change(function () { gfnAjax('/order/custInfo.do'); });",
			"});",
			"function fnInit() { gfnAjax('/order/codes.do'); }",
			"function fnSearch() {",
			"  if (!$('[name=orderDate]').val()) { alert('주문일자를 입력하세요.'); return; }",
			"  // gfnAjax('/order/oldList.do');",
			"  gfnAjax('/order/list.do', { type: type });",
			"  var url = '/order/' + type + '.do';",
			"}");

	private static final String COMMON_JS = String.join("\n",
			"var comLib = {};",
			"function gfnAjax(url, param) {",
			"  return $.ajax({ url: url, data: param, type: 'POST' });",
			"}");

	private static final String DETAIL_HTML = String.join("\n",
			"<html><head><title>주문 상세</title>",
			"<script src=\"/js/common.js\"></script>",
			"<script>",
			"document.getElementById('btnSave').addEventListener('click', function () {",
			"  if (!confirm('저장하시겠습니까?')) { return; }",
			"  document.getElementById('frmOrder').submit();",
			"});",
			"</script></head><body>",
			"<form id=\"frmOrder\" action=\"/order/save.do\" method=\"post\">",
			"<input type=\"text\" name=\"amount\" placeholder=\"금액\" maxlength=\"10\">",
			"<input type=\"radio\" name=\"payType\" value=\"C\">현금 <input type=\"radio\" name=\"payType\" value=\"K\">카드",
			"<button id=\"btnSave\" type=\"button\">저장</button>",
			"<button>보내기</button>",
			"</form>",
			"<a href=\"javascript:fnBack()\">뒤로</a>",
			"</body></html>");

	@Test
	void summarizesSingleHtmlWithInlineScript() {
		String html = String.join("\n",
				"<html><head><title>사원 등록</title><script src=\"js/emp.js\"></script>",
				"<script>",
				"function fnSave() { if (confirm('등록할까요?')) { $.post('/emp/save.do'); } }",
				"</script></head>",
				"<body><input type=\"text\" id=\"empNm\" name=\"empNm\" title=\"사원명\">",
				"<input type=\"button\" value=\"등록\" onclick=\"fnSave()\">",
				"</body></html>");

		String summary = WebBundleReader.summarizeHtml("emp.html", html.getBytes(StandardCharsets.UTF_8), 6000);

		assertThat(summary).startsWith("[emp.html] 사원 등록");
		assertThat(summary).contains("- 사원명 (empNm, 글)");
		assertThat(summary).contains("[등록] 버튼 클릭 → fnSave() · 주소 /emp/save.do · 확인 \"등록할까요?\"");
		assertThat(summary).contains("같이 올리지 않은 스크립트(HTML과 스크립트를 zip으로 묶어 올리면 함께 읽음): js/emp.js");
	}

	@Test
	void followsButtonsAcrossScriptFilesInZip() throws IOException {
		Map<String, byte[]> files = new LinkedHashMap<String, byte[]>();
		files.put("myapp/order/list.html", utf8(LIST_HTML));
		files.put("myapp/order/js/list.js", utf8(LIST_JS));
		files.put("myapp/order/js/common.js", utf8(COMMON_JS));
		files.put("myapp/order/js/jquery-3.7.1.min.js", utf8("/*! jQuery */ (function(){})();"));
		files.put("myapp/order/detail.html", utf8(DETAIL_HTML));
		files.put("myapp/js/common.js", utf8(COMMON_JS));
		files.put("myapp/css/app.css", utf8("body { color: red; }"));
		files.put("myapp/img/logo.png", new byte[] { 1, 2, 3 });
		files.put("myapp/inner.zip", new byte[] { 1 });
		File zip = this.zip("screens.zip", files, StandardCharsets.UTF_8);

		String summary = WebBundleReader.summarizeZip(zip, 6000);

		assertThat(summary).startsWith("화면 묶음(zip): HTML 2개, 스크립트 4개, CSS 1개, 그림 1개");
		assertThat(summary).contains("그림(내용은 읽지 않음): img/logo.png");
		assertThat(summary).contains("건너뛴 항목 1개");
		// 목록 화면
		assertThat(summary).contains("[order/list.html] 주문 목록 / 주문 조회");
		assertThat(summary).contains("읽은 스크립트: order/js/common.js, order/js/list.js");
		assertThat(summary).contains("라이브러리(읽지 않음): jquery-3.7.1.min.js");
		assertThat(summary).contains("화면을 열 때: → fnInit() [order/js/list.js] · 부름 gfnAjax() [order/js/common.js] · 주소 /order/codes.do");
		assertThat(summary).contains("- 주문일자 (orderDate, 날짜, 필수)");
		assertThat(summary).contains("- 거래처 (custCd, 고름, 선택: A상사/B물산)");
		assertThat(summary).contains("- 비고 (memo, 여러 줄 글)");
		assertThat(summary).contains("숨은 값: tranId=ORD0100");
		assertThat(summary).contains("- [조회] 버튼(#btnSearch) 클릭 → fnSearch() [order/js/list.js] · 부름 gfnAjax() [order/js/common.js] · 주소 /order/list.do"
				+ " · 알림 \"주문일자를 입력하세요.\"");
		assertThat(summary).contains("- [상세] 버튼(#btnDetail) 클릭 → 화면 이동 order/detail.html");
		assertThat(summary).contains("- 거래처 칸(custCd) 값 바꿈 → gfnAjax() [order/js/common.js] · 주소 /order/custInfo.do");
		assertThat(summary).contains("- 주문번호 | 거래처 | 금액");
		assertThat(summary).contains("링크: 도움말 → help.html");
		// 주석 속 주소, 조립한 주소, 다른 이벤트의 주소는 열 때 하는 일에 섞이지 않는다
		assertThat(summary).doesNotContain("/order/oldList.do");
		assertThat(summary).doesNotContain("'/order/'");
		assertThat(summary).doesNotContain("주소 /order/codes.do, /order/custInfo.do");
		// 상세 화면
		assertThat(summary).contains("[order/detail.html] 주문 상세");
		assertThat(summary).contains("읽은 스크립트: js/common.js");
		assertThat(summary).contains("- [저장] 버튼(#btnSave) 클릭 → 폼 제출 frmOrder(POST /order/save.do) · 확인 \"저장하시겠습니까?\"");
		assertThat(summary).contains("- [보내기] 버튼 클릭 → 폼 제출 frmOrder(POST /order/save.do)");
		assertThat(summary).contains("- payType (하나 고름, 선택: 현금/카드)");
		assertThat(summary).contains("- 금액 (amount, 글, 최대 10자)");
		assertThat(summary).contains("- [뒤로] 링크 클릭 → 정의를 찾지 못한 함수 fnBack()");
	}

	@Test
	void readsScriptDrawnScreens() {
		String html = "<html><body><button onclick=\"fnOpen()\">열기</button><script>\n"
				+ "const list = items.map(x => `<tr><td>${x.ok ? `<b>세금계산서</b>` : ''}</td></tr>`).join('');\n"
				+ "const row = `<div>${items.map(x => `<i>${x.name}</i>`).join('')}'</div>`;\n"
				+ "function fnOpen(){ document.addEventListener('keydown', e => e.preventDefault()); alert('배송지를 고르세요'); }\n"
				+ "</script></body></html>";

		String summary = WebBundleReader.summarizeHtml("a.html", utf8(html), 6000);

		// 템플릿 문자열 안에 템플릿 문자열이 있어도 뒤의 함수를 찾는다
		assertThat(summary).contains("- [열기] 버튼 클릭 → fnOpen() · 알림 \"배송지를 고르세요\"");
		// 지역 변수에 붙은 호출은 정의를 찾지 못한 함수가 아니다
		assertThat(summary).doesNotContain("preventDefault");
		// 스크립트가 그리는 화면의 글
		assertThat(summary).contains("스크립트에 있는 화면 문구: 세금계산서 / 배송지를 고르세요");
	}

	@Test
	void cutsScriptTextLineInsteadOfDroppingIt() {
		String html = "<html><body><script>const t = ['세금계산서', '거래명세서', '결제 방법', '희망 납기일', '설치 장소'];</script></body></html>";

		String summary = WebBundleReader.summarizeHtml("a.html", utf8(html), 60);

		assertThat(summary).contains("스크립트에 있는 화면 문구: 세금계산서").endsWith("…(나머지는 생략)");
	}

	@Test
	void readsKoreanEntryNamesWrittenAsCp949() throws IOException {
		Map<String, byte[]> files = new LinkedHashMap<String, byte[]>();
		files.put("화면/주문.html", "<html><head><title>주문</title></head><body><button onclick=\"alert('준비 중')\">확인</button></body></html>"
				.getBytes(Charset.forName("MS949")));
		File zip = this.zip("korean.zip", files, Charset.forName("MS949"));

		String summary = WebBundleReader.summarizeZip(zip, 6000);

		assertThat(summary).contains("[주문.html] 주문");
		assertThat(summary).contains("- [확인] 버튼 클릭 → 알림 \"준비 중\"");
	}

	@Test
	void skipsTooLargeScriptsAndUnsafePaths() throws IOException {
		byte[] big = new byte[3 * 1024 * 1024];
		Arrays.fill(big, (byte) 'a');
		Map<String, byte[]> files = new LinkedHashMap<String, byte[]>();
		files.put("index.html", utf8("<html><head><script src=\"big.js\"></script></head><body></body></html>"));
		files.put("big.js", big);
		files.put("../evil.html", utf8("<html><title>evil</title></html>"));
		File zip = this.zip("big.zip", files, StandardCharsets.UTF_8);

		String summary = WebBundleReader.summarizeZip(zip, 6000);

		assertThat(summary).contains("묶음에 없는 스크립트: big.js(너무 큼)");
		assertThat(summary).contains("HTML 1개");
		assertThat(summary).doesNotContain("evil");
	}

	@Test
	void keepsWithinCharacterLimit() throws IOException {
		Map<String, byte[]> files = new LinkedHashMap<String, byte[]>();
		for (int i = 0; i < 20; i++) {
			files.put("page" + i + ".html", utf8(LIST_HTML.replace("주문 목록", "화면" + i)));
		}
		File zip = this.zip("many.zip", files, StandardCharsets.UTF_8);

		String summary = WebBundleReader.summarizeZip(zip, 3000);

		assertThat(summary.length()).isLessThanOrEqualTo(3000);
		assertThat(summary).contains("…나머지 화면");
	}

	@Test
	void safePathRejectsTraversal() {
		assertThat(WebBundleReader.safePath("a/../b.js")).isNull();
		assertThat(WebBundleReader.safePath("/etc/passwd")).isNull();
		assertThat(WebBundleReader.safePath("C:/x.js")).isNull();
		assertThat(WebBundleReader.safePath("./a\\b.js")).isEqualTo("a/b.js");
	}

	private static byte[] utf8(String text) {
		return text.getBytes(StandardCharsets.UTF_8);
	}

	private File zip(String name, Map<String, byte[]> files, Charset charset) throws IOException {
		File file = new File(this.temp, name);
		try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(file), charset)) {
			for (Map.Entry<String, byte[]> entry : files.entrySet()) {
				out.putNextEntry(new ZipEntry(entry.getKey()));
				out.write(entry.getValue());
				out.closeEntry();
			}
		}
		return file;
	}
}
