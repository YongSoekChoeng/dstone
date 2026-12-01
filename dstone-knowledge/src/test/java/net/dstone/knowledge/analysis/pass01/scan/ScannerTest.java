package net.dstone.knowledge.analysis.pass01.scan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import org.junit.jupiter.api.Test;
import net.dstone.knowledge.analysis.common.EncodingDetector;

/**
 * <pre>
 * SCAN 단계의 판단 로직(인코딩 감지, 파일 분류, 패키지/소스 루트 찾기)을 확인합니다.
 * DB나 Spring 없이 도는 테스트입니다.
 * </pre>
 */
public class ScannerTest {

	private static final String LEGACY_APP = "src/test/resources/samples/legacy-app/";

	private final EncodingDetector encodingDetector = new EncodingDetector();
	private final FileClassifier fileClassifier = new FileClassifier();
	private final ScanPass scanPass = new ScanPass();

	@Test
	public void 경로로_적은_제외_폴더는_패키지_폴더를_빼지_않는다() {
		java.util.Set<String> excludes = new java.util.HashSet<String>(java.util.Arrays.asList("target", "src/test"));
		assertTrue(scanPass.isExcluded("target", excludes));
		assertTrue(scanPass.isExcluded("module-a/target", excludes));
		assertTrue(scanPass.isExcluded("src/test", excludes));
		assertTrue(scanPass.isExcluded("module-a/src/test", excludes));
		assertFalse(scanPass.isExcluded("src/main/java/com/test", excludes));
		assertFalse(scanPass.isExcluded("mysrc/test", excludes));
	}

	@Test
	public void 표본의_EUC_KR_파일을_알아보고_한글이_깨지지_않는다() throws Exception {
		byte[] bytes = Files.readAllBytes(Paths.get(LEGACY_APP + "WEB-INF/src/com/legacy/order/dao/OrderDAO.java"));
		EncodingDetector.Result result = encodingDetector.detect(bytes, "JAVA", null);
		assertEquals("EUC-KR", result.encoding);
		assertTrue(result.confident);
		String text = encodingDetector.decode(bytes, result);
		// 깨진 글자가 있으면 U+FFFD(대체 문자)가 들어간다.
		assertFalse(text.indexOf('�') >= 0);
		assertEquals("com.legacy.order.dao", scanPass.packageOf(text));
	}

	@Test
	public void 인코딩을_종류별로_가려낸다() {
		assertEquals("US-ASCII", encodingDetector.detect("class A {}".getBytes(StandardCharsets.US_ASCII), "JAVA", null).encoding);
		assertEquals("UTF-8", encodingDetector.detect("// 한글".getBytes(StandardCharsets.UTF_8), "JAVA", null).encoding);
		assertEquals("EUC-KR", encodingDetector.detect("// 한글".getBytes(Charset.forName("EUC-KR")), "JAVA", null).encoding);
		// '똠'은 EUC-KR에 없고 MS949에만 있는 글자다.
		assertEquals("MS949", encodingDetector.detect("// 똠방각하".getBytes(Charset.forName("x-windows-949")), "JAVA", null).encoding);

		byte[] withBom = new byte[] { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'a' };
		EncodingDetector.Result bom = encodingDetector.detect(withBom, "JAVA", null);
		assertEquals("UTF-8", bom.encoding);
		assertEquals("a", encodingDetector.decode(withBom, bom));

		// 어떤 인코딩으로도 읽히지 않는 바이트: 읽기는 하되 "확신 없음"으로 표시한다.
		EncodingDetector.Result broken = encodingDetector.detect(new byte[] { 'a', (byte) 0xFF, (byte) 0xFF, 'b' }, "JAVA", null);
		assertEquals("ISO-8859-1", broken.encoding);
		assertFalse(broken.confident);
	}

	@Test
	public void 확장자와_맨_위_요소로_파일을_분류한다() {
		assertEquals("JAVA", fileClassifier.languageOf("OrderDAO.java"));
		assertEquals("JSP", fileClassifier.languageOf("list.JSP"));
		assertEquals("GRADLE", fileClassifier.languageOf("build.gradle.kts"));
		assertNull(fileClassifier.languageOf("logo.png"));
		// 화면 공통 스크립트. 공통 함수가 여는 화면을 찾으려고 목록에 올린다.
		assertEquals("SCRIPT", fileClassifier.languageOf("com_lib.js"));
		assertEquals("SCRIPT", fileClassifier.languageOf("lib.xjs"));
		assertEquals("SCRIPT", fileClassifier.fileTypeOf("SCRIPT", "com_lib.js", "var a;"));
		assertNull(fileClassifier.languageOf("OrderDAO.class"));

		String prolog = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!-- 주석 <beans> -->\n";
		assertEquals("MYBATIS_MAPPER", fileClassifier.fileTypeOf("XML", "OrderDao.xml"
				, prolog + "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n<mapper namespace=\"a\">"));
		assertEquals("IBATIS_MAPPER", fileClassifier.fileTypeOf("XML", "Order.xml", prolog + "<sqlMap namespace=\"a\">"));
		assertEquals("SPRING_XML", fileClassifier.fileTypeOf("XML", "context.xml", prolog + "<beans:beans xmlns:beans=\"x\">"));
		assertEquals("WEB_XML", fileClassifier.fileTypeOf("XML", "web.xml", prolog + "<web-app>"));
		assertEquals("BUILD", fileClassifier.fileTypeOf("XML", "pom.xml", null));
		assertEquals("XML", fileClassifier.fileTypeOf("XML", "data.xml", prolog + "<items/>"));
		assertEquals("CONFIG", fileClassifier.fileTypeOf("XML", "globals.xml", prolog + "<properties><entry key=\"a\">b</entry></properties>"));
		assertEquals("XML", fileClassifier.fileTypeOf("XML", "props.xml", prolog + "<properties><item/></properties>"));

		// 리치클라이언트 화면: WebSquare는 네임스페이스로, Nexacro / X-Platform은 맨 위 요소로 알아본다.
		assertEquals("WEBSQUARE", fileClassifier.fileTypeOf("XML", "OrderList.xml"
				, prolog + "<html xmlns=\"http://www.w3.org/1999/xhtml\" xmlns:w2=\"http://www.inswave.com/websquare\">"));
		assertEquals("XML", fileClassifier.fileTypeOf("XML", "page.xml", prolog + "<html xmlns=\"http://www.w3.org/1999/xhtml\">"));
		assertEquals("XML", fileClassifier.languageOf("OrderList.xfdl"));
		assertEquals("NEXACRO", fileClassifier.fileTypeOf("XML", "OrderList.xfdl", prolog + "<FDL version=\"2.1\">"));
		assertEquals("NEXACRO_APP", fileClassifier.fileTypeOf("XML", "App.xadl", prolog + "<ADL version=\"2.0\">"));

		// 쿼리 XML: 맨 위가 document 이고 안에 id와 statement가 있다. 그냥 document 인 XML은 아니다.
		assertEquals("QUERY_XML", fileClassifier.fileTypeOf("XML", "OrderD.xml", prolog + "<document><query id=\"a\"><statement>SELECT 1</statement></query></document>"));
		assertEquals("XML", fileClassifier.fileTypeOf("XML", "doc.xml", prolog + "<document><title>a</title></document>"));
	}

	@Test
	public void 패키지_선언으로_소스_루트를_거꾸로_찾는다() {
		assertEquals("a.b", scanPass.packageOf("/* package wrong; */\n// package wrong2;\npackage a . b ;\nclass A {}"));
		assertEquals("", scanPass.packageOf("class A {}"));

		assertEquals("WEB-INF/src", scanPass.sourceRootOf("WEB-INF/src/com/legacy/order/dao/OrderDAO.java", "com.legacy.order.dao"));
		assertEquals("src/main/java", scanPass.sourceRootOf("src/main/java/a/b/A.java", "a.b"));
		assertEquals(".", scanPass.sourceRootOf("a/b/A.java", "a.b"));
		assertEquals("src", scanPass.sourceRootOf("src/A.java", ""));
		// 폴더 구조가 패키지와 맞지 않으면 찾지 못한다.
		assertNull(scanPass.sourceRootOf("src/x/A.java", "a.b"));
	}


	@Test
	public void Vue_React_화면을_가린다() {
		assertEquals("SCRIPT", fileClassifier.languageOf("BoardList.vue"));
		assertEquals("SCRIPT", fileClassifier.languageOf("boardService.ts"));
		assertEquals("VUE", fileClassifier.fileTypeOf("SCRIPT", "BoardList.vue", "<template><div/></template>"));
		assertEquals("REACT", fileClassifier.fileTypeOf("SCRIPT", "BoardListPage.tsx", "export default function A() { return <div/> }"));
		assertEquals("SCRIPT", fileClassifier.fileTypeOf("SCRIPT", "boardService.ts", "export const a = () => apiClient.get<Board>('/a')"));
		// .js 는 react 를 가져오고 JSX 가 있을 때만 화면이다
		assertEquals("REACT", fileClassifier.fileTypeOf("SCRIPT", "App.js"
				, "import React from 'react';\nexport default function App() {\n  return (<Layout><h1>Hi</h1></Layout>);\n}"));
		assertEquals("SCRIPT", fileClassifier.fileTypeOf("SCRIPT", "useBoards.js", "import { useState } from 'react';\nexport function useBoards() { return a < b; }"));
		assertEquals("SCRIPT", fileClassifier.fileTypeOf("SCRIPT", "com_lib.js", "var a = '</div>';"));
	}
}
