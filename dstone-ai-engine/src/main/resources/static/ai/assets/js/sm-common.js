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
		CONFIRMED: ["확정되었습니다. 설계를 준비합니다", "설계 시작 필요", "ok", "전산 담당자", 1], // [설계 시작] 전이라 아직 검토·확정 단계
		DESIGN: ["설계 중입니다", "설계 중", "info", "설계자", 2],
		DEVELOP: ["개발 중입니다", "개발 중", "info", "개발자", 3],
		DONE: ["완료되었습니다", "완료", "ok", "-", 4],
		REJECTED: ["진행하지 않습니다", "반려", "off", "-", -1],
		CANCELED: ["취소했습니다", "취소", "off", "-", -1]
	};

	/** 진행 단계마다 [이름, 누가 · 어느 메뉴에서] */
	var STAGES = [["작성", "현업 · 요청목록"], ["검토·확정", "전산 담당 · 현업요청 검토"], ["설계", "설계자 · 설계"], ["개발", "개발자 · 개발"], ["완료", ""]];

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
	/**
	 * 리뷰 불통과 이유를 지적 목록으로 읽습니다. 리뷰 Agent는 "1. 제목" 아래에 "- 요청·답변: / - 지금 명세: / - 고칠 방법:"을 적습니다.
	 * 그 모양이 아니면(옛 실행, 모델이 다르게 쓴 답) 빈 목록을 돌려주고, 화면은 원문을 그대로 보입니다.
	 */
	function parseReview(reason) {
		var items = [];
		var item = null;
		String(reason || "").split(/\r?\n/).forEach(function (raw) {
			var line = raw.replace(/\*\*/g, "").trim();
			var head = /^(?:#+\s*)?\d+[.)]\s+(.+)$/.exec(line);
			var field = /^(?:[-*]\s*)?(요청·답변|지금 명세|고칠 방법)\s*[:：]\s*(.*)$/.exec(line);
			if (head) {
				item = { title: head[1], fields: [] };
				items.push(item);
			} else if (field && item) {
				item.fields.push({ name: field[1], text: field[2] });
			} else if (line && item && item.fields.length) {
				item.fields[item.fields.length - 1].text += " " + line;
			}
		});
		return items.every(function (one) { return one.fields.length; }) ? items : [];
	}

	/**
	 * 리뷰 불통과 카드입니다. 무엇이 걸렸는지와, 결정할 수 있는 사람에게는 단추 세 개를 보입니다.
	 * run: 요청의 실행 한 건(reviewReason, reviewFixDecision, canAct), hooks: {write: [직접 의견 쓰기]를 누르면, sent: 결정을 보낸 뒤}
	 */
	var reviewNotes = {};

	function reviewBox(run, sent) {
		var items = parseReview(run.reviewReason);
		var box = el("section", { "class": "sm-review-fail", "aria-label": "리뷰 불통과" }, [
			el("h4", { text: "✕ 분석 리뷰 불통과" + (items.length ? " · 고칠 것 " + items.length + "건" : "") })]);
		if (items.length) {
			box.appendChild(el("ol", {}, items.map(function (one) {
				return el("li", {}, [el("b", { text: one.title }), el("dl", {}, one.fields.reduce(function (all, field) {
					return all.concat([el("dt", { text: field.name }), el("dd", { text: field.text })]);
				}, []))]);
			})));
		} else {
			box.appendChild(el("div", { "class": "sm-review-raw" }, [markdown(run.reviewReason)]));
		}
		if (!run.canAct) {
			return box;
		}
		// 적던 말은 화면을 다시 그려도 남게 둔다
		var note = el("textarea", { rows: 2, maxlength: 4000, placeholder: "더 고칠 것이나 참고할 말이 있으면 적어 주세요.", value: reviewNotes[run.executionId] || "" });
		note.oninput = function () { reviewNotes[run.executionId] = note.value; };
		box.appendChild(el("label", { "class": "sm-review-note" }, [el("span", { text: "덧붙일 말 (선택)" }), note]));
		function send(decision, comment, lines) {
			confirmBox("결정 보내기", lines, "보내기").then(function (ok) {
				if (!ok) {
					return;
				}
				return DstoneConsole.session().then(function (session) {
					return api("POST", "/api/ai/workflow/executions/" + encodeURIComponent(run.executionId) + "/decision", { decision: decision, approver: session.userId, comment: comment });
				}).then(function () {
					delete reviewNotes[run.executionId];
					toast("결정을 보냈습니다. 이어서 실행합니다.");
					sent();
				}).catch(fail);
			});
		}
		var fix = button("고치기", function () {
			var more = note.value.trim();
			send(run.reviewFixDecision, "리뷰가 짚은 곳을 고쳐 주세요.\n\n" + run.reviewReason + (more ? "\n\n담당자가 덧붙인 말:\n" + more : ""),
				[el("p", { text: (items.length ? "위 '고칠 방법'대로" : "리뷰가 적은 대로") + (more ? ", 덧붙인 말까지 반영해" : "") + " 요구 명세를 고칩니다." }),
					el("p", { "class": "sm-muted", text: "고친 뒤 리뷰를 다시 받고, 통과하면 영향도 분석으로 이어집니다." })]);
		});
		var go = button("그대로 진행", function () {
			send("그대로 진행", note.value.trim() || null, [el("p", { text: "리뷰가 짚은 곳을 고치지 않고 영향도 분석으로 넘어갑니다." })]);
		}, "plain");
		box.appendChild(el("div", { "class": "sm-actions" }, [go, fix]));
		return box;
	}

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

	/** 단추. kind: "plain"(흰 바탕), "optional"(흰 바탕 + '선택' 표시), "link"(글자만), 없으면 대표 색 */
	function button(label, action, kind, disabled) {
		var cls = kind === "plain" ? "kn-plain" : kind === "optional" ? "kn-plain sm-opt" : kind === "link" ? "sm-link" : kind === "danger" ? "sm-danger" : null;
		var node = el("button", { type: "button", onclick: action, disabled: disabled, "class": cls });
		if (kind === "optional") {
			node.appendChild(el("span", { "class": "sm-opt-badge", text: "선택" }));
			node.appendChild(document.createTextNode(label));
		} else {
			node.textContent = label;
		}
		return node;
	}

	/**
	 * <pre>
	 * "지금 할 일" 카드. 이 화면 상태에서 할 일을 한 곳에 모읍니다.
	 * spec: { title(필수), text, primary(단추 하나 또는 배열), alternative({button, text}), extra([노드]),
	 *         optional([{button, when, minutes}]), rare([단추]) }
	 * 대표 단추는 상태마다 하나만 넘깁니다. optional의 단추는 kind "optional"로 만든 것을 넘깁니다.
	 * </pre>
	 */
	function todoCard(spec) {
		var card = el("section", { "class": "sm-todo", "aria-label": "지금 할 일" }, [
			el("div", { "class": "sm-todo-title", text: "지금 할 일 · " + spec.title })]);
		if (spec.text) {
			card.appendChild(el("p", { "class": "sm-todo-text", text: spec.text }));
		}
		var main = [].concat(spec.extra || [], spec.primary || []);
		if (spec.alternative) {
			main.push(el("span", { "class": "sm-muted", text: spec.alternative.text || "또는" }));
			main.push(spec.alternative.button);
		}
		if (main.length) {
			card.appendChild(el("div", { "class": "sm-todo-main" }, main));
		}
		if (spec.optional && spec.optional.length) {
			card.appendChild(el("div", { "class": "sm-todo-optional" }, [
				el("div", { "class": "sm-todo-sub", text: "필요할 때만" })].concat(spec.optional.map(function (one) {
				var when = one.when || "";
				if (one.minutes) {
					when += (when ? " · " : "") + one.minutes;
				}
				return el("div", { "class": "sm-todo-line" }, [one.button, when ? el("span", { "class": "sm-muted", text: when }) : null]);
			}))));
		}
		if (spec.rare && spec.rare.length) {
			card.appendChild(el("div", { "class": "sm-todo-rare" }, spec.rare));
		}
		return card;
	}

	/** 다른 화면의 의견 칸으로 가져갈 글을 맡겨 둔다(이 탭에서만). 실행 화면이 takeOpinion으로 한 번 꺼내 쓴다 */
	function carryOpinion(executionId, opinion) {
		try {
			sessionStorage.setItem("sm-opinion|" + executionId, JSON.stringify(opinion));
		} catch (e) {
			// 맡기지 못하면 화면만 옮겨 간다. 글은 점검 결과에 그대로 있다
		}
	}

	function takeOpinion(executionId) {
		try {
			var carried = JSON.parse(sessionStorage.getItem("sm-opinion|" + executionId));
			sessionStorage.removeItem("sm-opinion|" + executionId);
			return carried;
		} catch (e) {
			return null;
		}
	}

	function statusTag(status, forStaff) {
		var info = STATUS[status] || [status, status, "off"];
		return el("span", { "class": "sm-tag sm-tag-" + info[2], text: info[forStaff ? 1 : 0], title: status });
	}

	function turnOf(status) {
		return STATUS[status] ? STATUS[status][3] : "-";
	}

	/** 진행 단계. 지난 단계는 체크, 지금 단계는 강조한다. 반려·취소는 단계 대신 그 사실만 보인다 */
	function stageBar(status) {
		var now = STATUS[status] ? STATUS[status][4] : -1;
		if (now < 0) {
			return el("div", { "class": "sm-steps" }, el("span", { "class": "sm-off", text: STATUS[status] ? STATUS[status][1] : status }));
		}
		return steps(STAGES, now);
	}

	/** 순서가 있는 단계 표시. 번호 index 앞은 지난 단계, index는 지금 단계다. 이름은 글자 또는 [이름, 덧붙이는 말] */
	function steps(names, now) {
		return el("ol", { "class": "sm-steps", "aria-label": "진행 단계" }, names.map(function (name, index) {
			var pair = [].concat(name);
			return el("li", { "class": index < now ? "sm-done" : index === now ? "sm-on" : null, "aria-current": index === now ? "step" : null },
				[el("span", { "class": "sm-step-name" }, [pair[0], pair[1] ? el("small", { text: pair[1] }) : null])]);
		}));
	}

	/** 지금 누구 차례인지 한 줄. 차례인 사람이 없으면(완료·반려·취소) null */
	function turnNote(request) {
		var turn = turnOf(request.status);
		var who = { "작성자": request.requesterName, "전산 담당자": request.opsName, "설계자": request.architectName, "개발자": request.developerName }[turn];
		return turn === "-" ? null : el("div", { "class": "sm-turn", text: "지금은 " + turn + (who ? "(" + who + ")" : "") + "의 차례입니다" });
	}

	/** 요청 하나의 전체 흐름: 단계 막대와 지금 차례 */
	function flow(request) {
		return el("div", { "class": "sm-flow" }, [stageBar(request.status), turnNote(request)]);
	}

	/**
	 * 화면 맨 위의 "지금 할 일" 한 줄. tone은 "warn"(내 차례), "info"(진행 중), "ok"(할 일 없음).
	 * action은 { text, onclick 또는 href }이고 없으면 단추 없이 글만 보인다.
	 */
	function nextUp(tone, title, detail, action) {
		var button_ = null;
		if (action) {
			button_ = action.href ? el("a", { "class": "cs-btn", href: action.href, text: action.text })
				: el("button", { type: "button", text: action.text, onclick: action.onclick });
		}
		return el("section", { "class": "sm-next sm-next-" + tone, role: "status" }, [
			el("div", {}, [el("b", { text: title }), detail ? el("span", { "class": "sm-muted", text: detail }) : null]), button_]);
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
		confirmBox("요청 삭제", ["'" + title + "' 요청을 삭제합니다.", "대화와 첨부 파일도 함께 지워지며 되돌릴 수 없습니다."], "삭제", true).then(function (ok) {
			if (!ok) {
				return;
			}
			api("DELETE", requestPath(requestId)).then(function () {
				toast("삭제했습니다.");
				setTimeout(done, 600);
			}).catch(function (error) {
				fail(error);
				setTimeout(done, 1500);
			});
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
	 * <pre>
	 * 브라우저 기본 확인 창(confirm) 대신 쓰는 확인 창입니다. 무엇이 일어나는지 줄마다 보여 주고 [취소]와 [okText]를 둡니다.
	 * lines의 항목은 글이나 화면 요소입니다. 누른 쪽을 Promise로 돌려줍니다(확인 true, 취소·닫기 false).
	 * </pre>
	 */
	function confirmBox(title, lines, okText, danger) {
		return new Promise(function (resolve) {
			var answered = false;
			var dialog = modal(title, function () {
				if (!answered) {
					answered = true;
					resolve(false);
				}
			});
			var ok = button(okText || "확인", function () {
				answered = true;
				dialog.close();
				resolve(true);
			}, danger ? "danger" : null);
			fill(dialog.body, [el("div", { "class": "sm-confirm-lines" }, (lines || []).filter(function (line) { return line; }).map(function (line) {
				return typeof line === "string" ? el("p", { text: line }) : line;
			})), el("div", { "class": "sm-actions" }, [button("취소", dialog.close, "plain"), ok])]);
			ok.focus();
		});
	}

	/**
	 * <pre>
	 * 브라우저 기본 입력 창(prompt) 대신 쓰는 사유 입력 창입니다. 비워 두면 보낼 수 없습니다.
	 * 적은 글을 Promise로 돌려줍니다(취소·닫기는 null).
	 * </pre>
	 */
	function promptBox(title, lines, placeholder, okText) {
		return new Promise(function (resolve) {
			var answered = false;
			var dialog = modal(title, function () {
				if (!answered) {
					answered = true;
					resolve(null);
				}
			});
			var area = el("textarea", { rows: 4, maxlength: 1000, placeholder: placeholder || "", "aria-label": title });
			var ok = button(okText || "확인", function () {
				if (!area.value.trim()) {
					toast("사유를 적어 주십시오.");
					area.focus();
					return;
				}
				answered = true;
				dialog.close();
				resolve(area.value.trim());
			});
			fill(dialog.body, [el("div", { "class": "sm-confirm-lines" }, (lines || []).filter(function (line) { return line; }).map(function (line) {
				return typeof line === "string" ? el("p", { text: line }) : line;
			})), area, el("div", { "class": "sm-actions" }, [button("취소", dialog.close, "plain"), ok])]);
			area.focus();
		});
	}

	/**
	 * <pre>
	 * 보조 칸을 제목 한 줄로 접었다 펼 수 있게 합니다. block의 첫 자식이 제목 줄이고, 나머지가 접히는 내용입니다.
	 * SM 화면에서는 그 화면의 주된 일이 있는 칸만 펼쳐 두고 나머지는 접어 둡니다. 무엇을 해야 하는지 첫눈에 보이게 하려는 것입니다.
	 * 접어도 할 일을 놓치지 않게, 접힌 동안 제목 옆에 stateOf()의 {text: 지금 상태, need: 할 일이 남았는지}를 보입니다.
	 * onChange(closed)는 접거나 펼 때 부릅니다. 돌려주는 set(closed)로 화면이 직접 펼 수 있고, say()는 상태 글을 다시 씁니다.
	 * </pre>
	 */
	function foldable(block, closed, stateOf, onChange) {
		var head = block.firstChild;
		var body = el("div", {});
		while (head.nextSibling) {
			body.appendChild(head.nextSibling);
		}
		block.appendChild(body);
		var state = el("span", { "class": "sm-fold-state" });
		var toggle = button("펼치기", function () { set(!closed); }, "link");
		toggle.classList.add("sm-fold-toggle");
		head.classList.add("sm-fold-head");
		head.appendChild(state);
		head.appendChild(toggle);
		// 제목 줄 어디를 눌러도 접고 편다. 그 안의 단추와 링크는 제 일을 한다
		head.addEventListener("click", function (event) {
			if (!event.target.closest("button, a")) {
				set(!closed);
			}
		});
		function say() {
			var now = closed && stateOf() || {};
			state.textContent = now.text || "";
			state.classList.toggle("sm-fold-need", !!now.need);
		}
		function draw() {
			body.hidden = closed;
			block.classList.toggle("sm-folded", closed);
			toggle.textContent = closed ? "펼치기" : "접기";
			toggle.setAttribute("aria-expanded", String(!closed));
			toggle.setAttribute("aria-label", block.getAttribute("aria-label") + " " + toggle.textContent);
			say();
		}
		function set(next) {
			closed = next;
			if (onChange) {
				onChange(closed);
			}
			draw();
		}
		draw();
		return { set: set, say: say };
	}

	/** 화면 위의 "이 화면에서 하실 일". 접어 두고, 사람이 펼치면 그 화면에서는 펼친 대로 기억한다 */
	function guide(key, steps, tip) {
		var stored = "sm-guide-v5|" + key;
		var open = false;
		try {
			open = localStorage.getItem(stored) === "open";
		} catch (e) {
			// 기억하지 못하면 접어 둔다
		}
		// toggle 이벤트는 펼친 채로 그리기만 해도 나므로, 사용자가 누른 것만 기억한다
		var node = el("details", { "class": "sm-guide", open: open }, [
			el("summary", { text: "이 화면에서 하실 일", onclick: function () {
				try {
					localStorage.setItem(stored, node.open ? "closed" : "open");
				} catch (e) {
					// 기억하지 못해도 화면은 그대로 쓴다
				}
			} }),
			el("ol", {}, steps.map(function (step) { return el("li", { text: step }); })),
			tip ? el("p", { "class": "sm-muted", text: tip }) : null]);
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
		foldable: foldable,
		pager: pager,
		api: api,
		requestPath: requestPath,
		el: el,
		fill: fill,
		button: button,
		todoCard: todoCard,
		carryOpinion: carryOpinion,
		takeOpinion: takeOpinion,
		statusTag: statusTag,
		turnOf: turnOf,
		stageBar: stageBar,
		flow: flow,
		steps: steps,
		nextUp: nextUp,
		time: time,
		markdown: markdown,
		reviewBox: reviewBox,
		toast: toast,
		fail: fail,
		removeDraft: removeDraft,
		modal: modal,
		confirmBox: confirmBox,
		promptBox: promptBox
	};
})();
