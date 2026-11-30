package net.dstone.ai.sm.security;

import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * <pre>
 * SM 화면을 쓰는 사람입니다. 할 수 있는 일은 볼 수 있는 메뉴(권한관리)로 정합니다. 관리자는 전부 할 수 있습니다.
 * </pre>
 *
 * @param userId 로그인 아이디
 * @param admin  관리자인지
 * @param menus  볼 수 있는 메뉴 id
 */
public record SmUser(String userId, boolean admin, Set<String> menus) {

	public static final String MENU_WRITE = "SM_REQ_WRITE";
	public static final String MENU_REVIEW = "SM_OPS_REVIEW";
	public static final String MENU_DESIGN = "SM_OPS_DESIGN";
	public static final String MENU_DEVELOP = "SM_DEV_WORK";

	public boolean can(String menuId) {
		return this.admin || this.menus.contains(menuId);
	}

	/** 이 메뉴 권한이 없으면 403 */
	public void require(String menuId) {
		if (!this.can(menuId)) {
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "이 작업을 할 권한이 없습니다.");
		}
	}

}
