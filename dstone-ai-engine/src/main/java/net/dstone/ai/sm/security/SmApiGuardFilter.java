package net.dstone.ai.sm.security;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import net.dstone.ai.sm.common.SmStore;
import net.dstone.common.web.console.ConsoleLoginFilter;
import net.dstone.common.web.console.SessionUser;
import net.dstone.common.web.console.management.ConsoleManagementService;

/**
 * <pre>
 * SM 업무만 하는 사용자가 /api/ai/**를 직접 불러 업무 밖의 일을 하지 못하게 막는 필터입니다. 관리자와 로그인 없는 호출(API 키)은 지나갑니다.
 * - 현업(볼 수 있는 화면이 SM_REQ_*뿐): /api/ai/**를 부를 수 없고, 첫 화면을 열면 업무 요청 목록으로 갑니다.
 * - 전산·설계·개발(볼 수 있는 화면이 SM_*, 개요, 채팅뿐): 읽기와 채팅은 되고, 바꾸는 호출은 업무 요청에 딸린 실행에만 할 수 있습니다.
 *   그 실행에서 누가 무엇을 하는지는 SmAccessPolicy가 정합니다.
 * 관리자 메뉴(Workflow 실행관리 등)를 받은 사용자는 막지 않습니다.
 * </pre>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 5)
public class SmApiGuardFilter extends OncePerRequestFilter {

	private static final String SM_MENU_PREFIX = "SM_";
	private static final String REQUESTER_MENU_PREFIX = "SM_REQ";
	/** SM 담당자도 함께 보는 공통 화면 */
	private static final List<String> COMMON_MENUS = List.of("HOME", "CHAT");
	private static final String HOME = "/ai/index.html";
	private static final String REQUESTER_HOME = "/ai/sm/request-list.html";
	private static final String CHAT_API = "/api/ai/chat";
	private static final Pattern EXECUTION_API = Pattern.compile("^/api/ai/workflow/executions/([^/;]+)/[^;]+$");

	private enum Kind {
		REQUESTER, STAFF, OTHER
	}

	@Autowired
	private ConsoleManagementService consoleManagementService;
	@Autowired
	private SmStore store;

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		String path = pathOf(request);
		return !path.startsWith("/api/ai/") && !HOME.equals(path) && !"/".equals(path);
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
		SessionUser user = ConsoleLoginFilter.currentUser(request);
		Kind kind = user == null || user.isAdmin() ? Kind.OTHER : this.kindOf(user.getUserId());
		String path = pathOf(request);
		if (kind == Kind.REQUESTER && !path.startsWith("/api/")) {
			response.sendRedirect(request.getContextPath() + REQUESTER_HOME);
			return;
		}
		if (kind == Kind.OTHER || (kind == Kind.STAFF && this.isAllowedForStaff(request.getMethod(), path))) {
			chain.doFilter(request, response);
			return;
		}
		response.setStatus(HttpServletResponse.SC_FORBIDDEN);
		response.setContentType("application/json;charset=UTF-8");
		response.getWriter().write("{\"status\":403,\"message\":\"이 기능을 쓸 권한이 없습니다.\"}");
	}

	private boolean isAllowedForStaff(String method, String path) {
		if (!path.startsWith("/api/") || "GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method)) {
			return true;
		}
		if (CHAT_API.equals(path) || path.startsWith(CHAT_API + "/")) {
			return true;
		}
		Matcher matcher = EXECUTION_API.matcher(path);
		return matcher.matches() && this.store.one("selectRunOwner", SmStore.params("executionId", matcher.group(1))) != null;
	}

	private Kind kindOf(String userId) {
		List<Map<String, Object>> menus = this.consoleManagementService.menusOf(userId);
		boolean sm = false;
		boolean requesterOnly = true;
		for (Map<String, Object> menu : menus) {
			String url = (String) menu.get("url");
			String menuId = String.valueOf(menu.get("menuId"));
			if (url == null || url.isEmpty()) {
				continue;
			}
			if (menuId.startsWith(SM_MENU_PREFIX)) {
				sm = true;
				requesterOnly = requesterOnly && menuId.startsWith(REQUESTER_MENU_PREFIX);
			} else if (COMMON_MENUS.contains(menuId)) {
				requesterOnly = false;
			} else {
				return Kind.OTHER;
			}
		}
		if (!sm) {
			return Kind.OTHER;
		}
		return requesterOnly ? Kind.REQUESTER : Kind.STAFF;
	}

	private static String pathOf(HttpServletRequest request) {
		return request.getRequestURI().substring(request.getContextPath().length());
	}

}
