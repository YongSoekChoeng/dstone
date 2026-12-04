/**
 * dstone-ai-engine, dstone-knowledge 화면이 같이 쓰는 도우미입니다. 두 앱(ai/assets, knowledge/assets)에 하나씩 있으니 고칠 때 둘 다 맞춥니다.
 *
 * 하는 일:
 *   - 왼쪽 메뉴를 그린다. 메뉴는 서버가 정한 "이 사람이 볼 수 있는 메뉴"다(GET /console/session 의 menus, 사용자 관리의 메뉴·권한).
 *     URL 이 없는 메뉴는 묶음이다. 누르면 아래 메뉴가 접히고 펴지며, 접은 묶음은 브라우저에 기억한다. 맨 아래에 사용자 이름, [비밀번호 변경], [로그아웃]을 둔다.
 *   - 세션 정보(GET /console/session)를 한 번 받아 둔다. 로그인이 끊겼으면(401) 로그인 화면으로 보낸다.
 *   - 다른 앱으로 가는 링크(data-app-link="knowledge:/knowledge/search/search.html")의 주소를 채운다.
 *     앱마다 로그인이 따로라, 다른 앱 화면에서는 그 앱에 다시 로그인한다.
 *
 * 쓰는 법(화면 HTML):
 *   <aside id="header-wrapper" class="cs-sidebar"></aside>
 *   <script src="/knowledge/assets/js/console.js"></script>
 *   <script src="/knowledge/assets/js/knowledge-menu.js"></script>   ← DstoneConsole.sidebar({brand, mark, home}) 를 부른다
 */
var DstoneConsole = (function () {

	/** 아이콘(선으로 그린 24x24 SVG 경로). 외부 아이콘 글꼴을 쓰지 않아 폐쇄망에서도 그대로 보인다 */
	var ICONS = {
		home: "<path d='M3 10.5 12 3l9 7.5V20a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z'/>",
		chat: "<path d='M21 12a8 8 0 0 1-11.6 7.1L4 21l1.9-5.4A8 8 0 1 1 21 12z'/>",
		play: "<circle cx='12' cy='12' r='9'/><path d='m10 8.5 5.5 3.5-5.5 3.5z'/>",
		list: "<path d='M8 6h13M8 12h13M8 18h13'/><circle cx='4' cy='6' r='1'/><circle cx='4' cy='12' r='1'/><circle cx='4' cy='18' r='1'/>",
		flow: "<rect x='3' y='3' width='7' height='6' rx='1.5'/><rect x='14' y='15' width='7' height='6' rx='1.5'/><path d='M6.5 9v3.5a2 2 0 0 0 2 2H17.5V15'/>",
		dashboard: "<rect x='3' y='3' width='8' height='10' rx='1.5'/><rect x='13' y='3' width='8' height='6' rx='1.5'/><rect x='13' y='11' width='8' height='10' rx='1.5'/><rect x='3' y='15' width='8' height='6' rx='1.5'/>",
		folder: "<path d='M3 6.5A1.5 1.5 0 0 1 4.5 5H9l2 2.5h8.5A1.5 1.5 0 0 1 21 9v9.5a1.5 1.5 0 0 1-1.5 1.5h-15A1.5 1.5 0 0 1 3 18.5z'/>",
		search: "<circle cx='11' cy='11' r='7'/><path d='m20 20-3.5-3.5'/>",
		impact: "<circle cx='12' cy='12' r='2.5'/><circle cx='12' cy='12' r='6'/><circle cx='12' cy='12' r='9.5'/>",
		graph: "<circle cx='5' cy='6' r='2'/><circle cx='19' cy='6' r='2'/><circle cx='12' cy='18' r='2'/><path d='M7 6h10M6.2 7.7l4.6 8.6M17.8 7.7l-4.6 8.6'/>",
		diff: "<path d='M7 3v12M3 7h8M17 21V9M13 17h8'/>",
		book: "<path d='M4 4.5A1.5 1.5 0 0 1 5.5 3H20v15H5.5A1.5 1.5 0 0 0 4 19.5z'/><path d='M4 19.5A1.5 1.5 0 0 0 5.5 21H20'/>",
		back: "<path d='M15 18 9 12l6-6'/>",
		user: "<circle cx='12' cy='8' r='4'/><path d='M4 21a8 8 0 0 1 16 0'/>",
		tool: "<path d='M14.7 6.3a4 4 0 0 0-5.4 5.4L3 18v3h3l6.3-6.3a4 4 0 0 0 5.4-5.4l-2.5 2.5-2.5-.5-.5-2.5z'/>"
	};

	var sessionPromise = null;

	/** 이 화면이 속한 앱의 로그인 화면(/ai/login.html, /knowledge/login.html) */
	function loginPage() {
		var parts = location.pathname.split("/");
		return "/" + (parts[1] || "") + "/login.html";
	}

	/** 세션 정보. 한 화면에서 한 번만 묻는다. 로그인이 끊겼으면 로그인 화면으로 보낸다 */
	function session() {
		if (!sessionPromise) {
			sessionPromise = fetch("/console/session", { headers: { "Accept": "application/json" } }).then(function (response) {
				if (response.status === 401) {
					location.href = loginPage() + "?next=" + encodeURIComponent(location.pathname + location.search);
					return {};
				}
				return response.ok ? response.json() : {};
			}).catch(function () {
				return {};
			}).then(function (info) {
				info.urls = info.urls || {};
				info.menus = info.menus || [];
				return info;
			});
		}
		return sessionPromise;
	}

	/** 다른 앱 화면의 주소. 같은 앱이면 path 그대로. 갈 주소를 모르면 null */
	function appUrl(info, app, path) {
		if (!app || app === info.app) {
			return path;
		}
		return info.urls[app] ? info.urls[app] + path : null;
	}

	function escapeHtml(text) {
		return String(text == null ? "" : text).replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");
	}

	function icon(name) {
		return "<svg viewBox=\"0 0 24 24\" aria-hidden=\"true\">" + (ICONS[name] || "") + "</svg>";
	}

	/** 접어 둔 묶음의 menuId 를 담아 두는 곳. 앱마다 따로 기억한다 */
	function closedKey() {
		return "dstone.menu.closed:" + (location.pathname.split("/")[1] || "");
	}

	/** 접어 둔 묶음 목록. 저장소를 못 쓰는 브라우저에서는 모두 펼친다 */
	function readClosed() {
		try {
			var list = JSON.parse(localStorage.getItem(closedKey()));
			return Array.isArray(list) ? list : [];
		} catch (e) {
			return [];
		}
	}

	function saveClosed(menuId, closed) {
		var list = readClosed().filter(function (id) {
			return id !== menuId;
		});
		if (closed) {
			list.push(menuId);
		}
		try {
			localStorage.setItem(closedKey(), JSON.stringify(list));
		} catch (e) {
			// 기억하지 못해도 접고 펴기는 된다
		}
	}

	/**
	 * 메뉴 목록을 parentId 에 따라 트리로 그린다. 지금 화면이 들어 있는 묶음은 접어 두었어도 펼친다.
	 * 목록은 서버가 트리 순서(부모 다음에 자식)로 준다.
	 */
	function menuTree(menus, current) {
		var byId = {};
		var children = {};
		menus.forEach(function (menu) {
			byId[menu.menuId] = menu;
		});
		menus.forEach(function (menu) {
			var parent = byId[menu.parentId] ? menu.parentId : "";
			(children[parent] = children[parent] || []).push(menu);
		});

		var onPath = {};
		menus.forEach(function (menu) {
			if (menu.url === current) {
				for (var up = byId[menu.parentId]; up && !onPath[up.menuId]; up = byId[up.parentId]) {
					onPath[up.menuId] = true;
				}
			}
		});
		var closed = readClosed();

		function draw(parentId, depth) {
			var html = "";
			(children[parentId] || []).forEach(function (menu) {
				var indent = " style=\"--cs-depth:" + depth + "\"";
				if (menu.url) {
					var on = current === menu.url;
					html += "<a href=\"" + escapeHtml(menu.url) + "\" class=\"cs-nav-item" + (on ? " cs-nav-on" : "") + "\"" + indent + (on ? " aria-current=\"page\"" : "") + ">"
						+ icon(menu.icon) + "<span>" + escapeHtml(menu.menuName) + "</span></a>" + draw(menu.menuId, depth + 1);
					return;
				}
				var open = onPath[menu.menuId] || closed.indexOf(menu.menuId) < 0;
				html += "<button type=\"button\" class=\"cs-nav-group\" data-menu-id=\"" + escapeHtml(menu.menuId) + "\" aria-expanded=\"" + (open ? "true" : "false") + "\"" + indent + ">"
					+ "<span>" + escapeHtml(menu.menuName) + "</span><i class=\"cs-nav-caret\" aria-hidden=\"true\"></i></button>"
					+ "<div class=\"cs-nav-children\">" + draw(menu.menuId, depth + 1) + "</div>";
			});
			return html;
		}
		return draw("", 0);
	}

	/**
	 * 왼쪽 메뉴를 그린다.
	 * options: {brand: "AI", mark: "AI", home: "/ai/index.html"}. 메뉴 목록은 서버가 준다(session().menus).
	 */
	function sidebar(options) {
		var aside = document.getElementById("header-wrapper");
		if (!aside) {
			return;
		}
		aside.innerHTML = "<a class=\"cs-brand\" href=\"" + escapeHtml(options.home) + "\">"
			+ "<span class=\"cs-brand-mark\" aria-hidden=\"true\">" + escapeHtml(options.mark) + "</span>"
			+ "<span class=\"cs-brand-text\"><b>Dstone</b> " + escapeHtml(options.brand) + "</span></a>"
			+ "<nav class=\"cs-nav\" id=\"cs-nav\" aria-label=\"" + escapeHtml(options.brand) + " 메뉴\"></nav>"
			+ "<div class=\"cs-nav-user\" id=\"cs-nav-user\" hidden>" + icon("user") + "<span class=\"cs-nav-user-name\"></span>"
			+ "<span class=\"cs-nav-user-actions\"><a href=\"" + escapeHtml(loginPage()) + "?change=1\">비밀번호 변경</a>"
			+ "<button type=\"button\" id=\"cs-logout\">로그아웃</button></span></div>";

		session().then(function (info) {
			// 메뉴에 없는 화면은 <body data-menu="메뉴 주소">로 어느 메뉴에 속하는지 알린다
			var current = document.body.getAttribute("data-menu") || location.pathname;
			document.getElementById("cs-nav").innerHTML = menuTree(info.menus, current);
			if (info.userId) {
				var user = document.getElementById("cs-nav-user");
				user.querySelector(".cs-nav-user-name").textContent = info.userName || info.userId;
				user.title = "로그인 id: " + info.userId + (info.admin ? " · 관리자" : "");
				user.hidden = false;
			}
		});
		aside.addEventListener("click", function (event) {
			var group = event.target.closest ? event.target.closest("button.cs-nav-group") : null;
			if (group) {
				var open = group.getAttribute("aria-expanded") !== "true";
				group.setAttribute("aria-expanded", open ? "true" : "false");
				saveClosed(group.getAttribute("data-menu-id"), !open);
				return;
			}
			if (event.target && event.target.id === "cs-logout") {
				fetch("/console/logout", { method: "POST" }).then(function () {
					location.href = loginPage();
				});
			}
		});
	}

	/** data-app-link="앱:경로" 가 붙은 링크의 주소를 채운다. 갈 수 없으면 링크를 숨긴다 */
	function bindAppLinks() {
		var links = document.querySelectorAll("a[data-app-link]");
		if (!links.length) {
			return;
		}
		session().then(function (info) {
			Array.prototype.forEach.call(links, function (link) {
				var value = link.getAttribute("data-app-link");
				var at = value.indexOf(":");
				var url = appUrl(info, value.substring(0, at), value.substring(at + 1));
				if (url) {
					link.href = url;
				} else {
					link.hidden = true;
				}
			});
		});
	}

	if (document.readyState === "loading") {
		document.addEventListener("DOMContentLoaded", bindAppLinks);
	} else {
		bindAppLinks();
	}

	return {
		session: session,
		sidebar: sidebar,
		appUrl: function (app, path) {
			return session().then(function (info) {
				return appUrl(info, app, path);
			});
		},
		escapeHtml: escapeHtml
	};
})();
