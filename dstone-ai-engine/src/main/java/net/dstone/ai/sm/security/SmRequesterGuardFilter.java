package net.dstone.ai.sm.security;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import net.dstone.common.web.console.ConsoleLoginFilter;
import net.dstone.common.web.console.SessionUser;
import net.dstone.common.web.console.management.ConsoleManagementService;

/**
 * <pre>
 * 업무 요청만 쓰는 사용자(현업)를 막는 필터입니다.
 * 볼 수 있는 메뉴가 SM_REQ_*뿐인 사용자는 /api/ai/**(Workflow, 정의, 프로젝트, 채팅 API)를 부를 수 없고,
 * 첫 화면을 열면 업무 요청 목록으로 갑니다.
 * </pre>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 5)
public class SmRequesterGuardFilter extends OncePerRequestFilter {

	private static final String REQUESTER_MENU_PREFIX = "SM_REQ";
	private static final String HOME = "/ai/index.html";
	private static final String REQUESTER_HOME = "/ai/sm/request-list.html";

	@Autowired
	private ConsoleManagementService consoleManagementService;

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		String path = pathOf(request);
		return !path.startsWith("/api/ai/") && !HOME.equals(path) && !"/".equals(path);
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
		SessionUser user = ConsoleLoginFilter.currentUser(request);
		if (user == null || user.isAdmin() || !this.isRequesterOnly(user.getUserId())) {
			chain.doFilter(request, response);
			return;
		}
		if (!pathOf(request).startsWith("/api/")) {
			response.sendRedirect(request.getContextPath() + REQUESTER_HOME);
			return;
		}
		response.setStatus(HttpServletResponse.SC_FORBIDDEN);
		response.setContentType("application/json;charset=UTF-8");
		response.getWriter().write("{\"status\":403,\"message\":\"이 기능을 쓸 권한이 없습니다.\"}");
	}

	private boolean isRequesterOnly(String userId) {
		List<Map<String, Object>> menus = this.consoleManagementService.menusOf(userId);
		boolean requester = false;
		for (Map<String, Object> menu : menus) {
			String url = (String) menu.get("url");
			if (url == null || url.isEmpty()) {
				continue;
			}
			if (!String.valueOf(menu.get("menuId")).startsWith(REQUESTER_MENU_PREFIX)) {
				return false;
			}
			requester = true;
		}
		return requester;
	}

	private static String pathOf(HttpServletRequest request) {
		return request.getRequestURI().substring(request.getContextPath().length());
	}

}
