/**
 * SM 업무 요청 화면(ai/sm/*.html)이 같이 쓰는 도우미입니다. API는 /console/sm/** (SmController)입니다.
 * 화면에 넣는 글은 모두 textContent로 넣고, Markdown만 DOMPurify로 걸러 HTML로 보여 줍니다.
 */
var DstoneSm = (function () {

	var BASE = "/console/sm";

	/** 상태마다 [작성자에게 보이는 말, 담당자에게 보이는 말, 색, 다음 차례, 진행 단계(0~4)] */
	var STATUS = {
		DRAFT: ["작성 중입니다", "작성 중", "info", "작성자", 0],
		REVIEW: ["전산팀에서 검토 중입니다", "검토 필요", "info", "전산 담당자", 1],
		FEEDBACK: ["답변이 필요합니다", "현업 답변 대기", "warn", "작성자", 1],
		CONFIRM_WAIT: ["확정이 필요합니다", "현업 확정 대기", "warn", "작성자", 1],
		CONFIRMED: ["확정되었습니다. 설계를 준비합니다", "설계 시작 필요", "ok", "전산 담당자", 2],
		DESIGN: ["설계 중입니다", "설계 중", "info", "설계자", 2],
		DEVELOP: ["개발 중입니다", "개발 중", "info", "개발자", 3],
		DONE: ["완료되었습니다", "완료", "ok", "-", 4],
		REJECTED: ["진행하지 않습니다", "반려", "off", "-", -1],
		CANCELED: ["취소했습니다", "취소", "off", "-", -1]
	};

	var STAGES = ["작성", "검토·확정", "설계", "개발", "완료"];

	/** 서버를 부른다. 실패하면 서버가 준 사유를 담은 Error(status 포함)를 돌려준다. body가 FormData면 그대로 보낸다 */
	function api(method, path, body) {
		var init = { method: method, headers: { "Accept": "application/json" } };
		if (body instanceof FormData) {
			init.body = body;
		} else if (body !== undefined && body !== null) {
			init.headers["Content-Type"] = "application/json";
			init.body = JSON.stringify(body);
		}
		return fetch(path.charAt(0) === "/" ? path : BASE + "/" + path, init).then(function (response) {
			if (response.status === 401) {
				location.href = "/ai/login.html?next=" + encodeURIComponent(location.pathname + location.search);
			}
			return response.text().then(function (raw) {
				var parsed = null;
				try {
					parsed = raw ? JSON.parse(raw) : null;
				} catch (e) {
					parsed = null;
				}
				if (!response.ok) {
					var error = new Error((parsed && (parsed.message || parsed.error)) || "처리하지 못했습니다(" + response.status + ").");
					error.status = response.status;
					throw error;
				}
				return parsed;
			});
		});
	}

	function requestPath(requestId, suffix) {
		return "requests/" + encodeURIComponent(requestId) + (suffix || "");
	}

	/** 요소를 만든다. attrs의 text는 글자, on…은 이벤트, 값이 null·false면 넣지 않는다 */
	function el(tag, attrs, children) {
		var node = document.createElement(tag);
		Object.keys(attrs || {}).forEach(function (key) {
			var value = attrs[key];
			if (value === null || value === undefined || value === false) {
				return;
			}
			if (key === "text") {
				node.textContent = value;
			} else if (key.indexOf("on") === 0) {
				node[key] = value;
			} else if (key === "value") {
				node.value = value;
			} else {
				node.setAttribute(key, value === true ? "" : value);
			}
		});
		append(node, children);
		return node;
	}

	function append(node, children) {
		[].concat(children === undefined ? [] : children).forEach(function (child) {
			if (child !== null && child !== undefined && child !== false) {
				node.appendChild(typeof child === "string" ? document.createTextNode(child) : child);
			}
		});
		return node;
	}

	/** 자식을 모두 바꾼다 */
	function fill(node, children) {
		node.textContent = "";
		return append(node, children);
	}

	/** 단추. kind: "plain"(흰 바탕), "link"(글자만), 없으면 대표 색 */
	function button(label, action, kind, disabled) {
		return el("button", { type: "button", text: label, onclick: action, disabled: disabled,
			"class": kind === "plain" ? "kn-plain" : kind === "link" ? "sm-link" : null });
	}

	function statusTag(status, forStaff) {
		var info = STATUS[status] || [status, status, "off"];
		return el("span", { "class": "sm-tag sm-tag-" + info[2], text: info[forStaff ? 1 : 0], title: status });
	}

	function turnOf(status) {
		return STATUS[status] ? STATUS[status][3] : "-";
	}

	function stageBar(status) {
		var now = STATUS[status] ? STATUS[status][4] : -1;
		return el("div", { "class": "sm-steps" }, STAGES.map(function (name, index) {
			return el("span", { "class": index === now ? "sm-on" : null, text: name, "aria-current": index === now ? "step" : null });
		}));
	}

	function time(value) {
		var date = value ? new Date(value) : null;
		if (!date || isNaN(date.getTime())) {
			return "-";
		}
		function two(n) {
			return (n < 10 ? "0" : "") + n;
		}
		return (date.getMonth() + 1) + "월 " + date.getDate() + "일 " + two(date.getHours()) + ":" + two(date.getMinutes());
	}

	/** Markdown 문서. 그림·입력 요소는 넣지 않는다. 라이브러리가 없으면 원문을 보여 준다 */
	function markdown(text) {
		if (!window.marked || !window.DOMPurify) {
			return el("pre", { "class": "sm-pre", text: text || "" });
		}
		var box = el("div", { "class": "markdown-body sm-markdown" });
		box.innerHTML = DOMPurify.sanitize(marked.parse(text || "", { gfm: true, breaks: true }),
			{ FORBID_TAGS: ["img", "style", "form", "input", "button"] });
		Array.prototype.forEach.call(box.querySelectorAll("a"), function (link) {
			link.target = "_blank";
			link.rel = "noopener noreferrer";
		});
		return box;
	}

	function toast(message) {
		var box = document.getElementById("sm-toast");
		if (!box) {
			box = document.body.appendChild(el("div", { id: "sm-toast", "class": "sm-toast", role: "status" }));
		}
		box.textContent = message;
		box.hidden = false;
		clearTimeout(box.timer);
		box.timer = setTimeout(function () { box.hidden = true; }, 4000);
	}

	function fail(error) {
		toast(error.message);
	}

	/** 작성 중인(보낸 적 없는) 요청을 확인받고 지운다. done은 지운 뒤에, 실패해도(이미 보냈거나 지운 경우) 부른다 */
	function removeDraft(requestId, title, done) {
		if (!confirm("'" + title + "' 요청을 삭제하시겠습니까?\n대화와 첨부 파일도 함께 지워지며 되돌릴 수 없습니다.")) {
			return;
		}
		api("DELETE", requestPath(requestId)).then(function () {
			toast("삭제했습니다.");
			setTimeout(done, 600);
		}).catch(function (error) {
			fail(error);
			setTimeout(done, 1500);
		});
	}

	/** 창을 띄운다. 돌려주는 객체의 body를 채우고 close()로 닫는다. canClose가 false를 돌려주면 닫지 않는다 */
	function modal(title, onClose, canClose) {
		var body = el("div", {});
		var back;
		function close() {
			if (!back.parentNode || canClose && !canClose()) {
				return;
			}
			back.parentNode.removeChild(back);
			document.removeEventListener("keydown", onKey);
			if (onClose) {
				onClose();
			}
		}
		function onKey(event) {
			if (event.key === "Escape") {
				close();
			}
		}
		var closeButton = button("닫기", close, "plain");
		var card = el("div", { "class": "ai-panel sm-modal-card", role: "dialog", "aria-modal": "true", "aria-label": title }, [
			el("div", { "class": "sm-between" }, [el("h3", { text: title }), closeButton]), body]);
		back = el("div", { "class": "sm-modal", onclick: function (event) {
			if (event.target === back) {
				close();
			}
		} }, card);
		document.body.appendChild(back);
		document.addEventListener("keydown", onKey);
		closeButton.focus();
		return { body: body, close: close };
	}

	/**
	 * 화면 맨 위의 안내 상자 "이 화면에서 하실 일". steps는 순서대로 할 일입니다.
	 * 처음에는 접혀 있고, 펼친 것은 key마다 이 브라우저에 기억합니다.
	 */
	function guide(key, steps, tip) {
		var stored = "sm-guide-v2|" + key;
		var opened = false;
		try {
			opened = localStorage.getItem(stored) === "open";
		} catch (e) {
			opened = false;
		}
		var node = el("details", { "class": "sm-guide", open: opened }, [
			el("summary", { text: "이 화면에서 하실 일" }),
			el("ol", {}, steps.map(function (step) { return el("li", { text: step }); })),
			tip ? el("p", { "class": "sm-muted", text: tip }) : null]);
		node.ontoggle = function () {
			try {
				localStorage.setItem(stored, node.open ? "open" : "closed");
			} catch (e) {
				// 기억하지 못해도 화면은 그대로 쓴다
			}
		};
		return node;
	}

	/** 목록 아래의 쪽 이동. 한 쪽뿐이면 null */
	function pager(page, pages, go) {
		if (pages <= 1) {
			return null;
		}
		return el("nav", { "class": "sm-pager", "aria-label": "쪽 이동" }, [
			button("이전", function () { go(page - 1); }, "plain", page <= 1),
			el("span", { text: page + " / " + pages }),
			button("다음", function () { go(page + 1); }, "plain", page >= pages)]);
	}

	return {
		guide: guide,
		pager: pager,
		api: api,
		requestPath: requestPath,
		el: el,
		fill: fill,
		button: button,
		statusTag: statusTag,
		turnOf: turnOf,
		stageBar: stageBar,
		time: time,
		markdown: markdown,
		toast: toast,
		fail: fail,
		removeDraft: removeDraft,
		modal: modal
	};
})();
