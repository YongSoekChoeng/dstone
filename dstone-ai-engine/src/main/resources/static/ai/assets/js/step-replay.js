/*
 * step 재현 테스트 팝업(실행 관리 > 진행 기록 > [재현테스트])
 * - open(executionId, 진행 기록 한 줄) : 당시 IN/OUT/과정을 보여 주고, [재현 실행]으로 그 step 하나를 격리 사본에서 다시 돌린다
 * - 재현 결과는 휘발성이다. 팝업을 닫으면 엔진에서도 지운다
 * API: /api/ai/replay/executions/{id} (GET 당시 기록, POST 재현), /api/ai/replay/jobs/{replayId} (GET, DELETE)
 * 서버가 준 글은 모두 textContent로 넣는다.
 */
window.DstoneAiStepReplay = (function () {
	"use strict";

	var TABS = [["in", "IN"], ["flow", "과정"], ["out", "OUT"], ["replay", "재현"]];
	var STATUS = { created: "새 파일", modified: "수정", deleted: "삭제" };
	var POLL_MS = 2000;
	/** diff를 계산할 줄 수의 곱 상한. 넘으면 앞뒤 내용을 그대로 보여 준다 */
	var MAX_DIFF_CELLS = 4000000;

	var modalEl;
	var st; // 지금 열린 팝업의 상태

	/* ---------- 열기, 닫기 ---------- */

	function open(executionId, history) {
		close();
		st = { executionId: executionId, history: history, tab: "in", detail: null, replayId: null, replay: null, timer: null };
		build();
		body().appendChild(el("p", "sr-empty", "당시 기록을 읽는 중입니다."));
		var mine = st;
		DstoneAi.api("GET", url() + "?stepId=" + encodeURIComponent(history.stepId) + "&executedAt=" + encodeURIComponent(history.executedAt))
			.then(function (detail) {
				if (st === mine) {
					st.detail = detail;
					render();
				}
			})
			.catch(function (err) {
				if (st === mine) {
					body().textContent = "";
					body().appendChild(el("p", "sr-error", "당시 기록을 읽지 못했습니다: " + err.message));
				}
			});
	}

	function close() {
		if (!st) {
			return;
		}
		clearTimeout(st.timer);
		discard(st.replayId);
		st = null;
		if (modalEl) {
			modalEl.hidden = true;
		}
		document.removeEventListener("keydown", onKey);
	}

	function discard(replayId) {
		if (replayId) {
			DstoneAi.api("DELETE", "/api/ai/replay/jobs/" + encodeURIComponent(replayId)).catch(function () { /* 보관 시간이 지나면 지워진다 */ });
		}
	}

	function onKey(event) {
		if (event.key === "Escape") {
			close();
		}
	}

	function url() {
		return "/api/ai/replay/executions/" + encodeURIComponent(st.executionId);
	}

	/* ---------- 틀 ---------- */

	function build() {
		if (!modalEl) {
			modalEl = el("div", "sr-modal");
			document.body.appendChild(modalEl);
		}
		modalEl.textContent = "";
		modalEl.hidden = false;
		var box = add(modalEl, el("div", "sr-box"));
		box.setAttribute("role", "dialog");
		box.setAttribute("aria-modal", "true");
		var head = add(box, el("div", "sr-head"));
		var titles = add(head, el("div", "sr-titles"));
		add(titles, el("div", "sr-title", "재현테스트 · " + st.history.stepId));
		add(titles, el("div", "sr-sub", "실행 " + st.executionId));
		var tabs = add(head, el("div", "sr-tabs"));
		TABS.forEach(function (tab) {
			var button = add(tabs, el("button", tab[0] === st.tab ? "on" : "", tab[1]));
			button.type = "button";
			button.setAttribute("data-tab", tab[0]);
			button.addEventListener("click", function () {
				st.tab = tab[0];
				render();
			});
		});
		var closeButton = add(head, el("button", "kn-plain", "닫기"));
		closeButton.type = "button";
		closeButton.addEventListener("click", close);
		add(box, el("div", "sr-body"));
		document.addEventListener("keydown", onKey);
		closeButton.focus();
	}

	function body() {
		return modalEl.querySelector(".sr-body");
	}

	function render() {
		if (!st || !st.detail) {
			return;
		}
		Array.prototype.forEach.call(modalEl.querySelectorAll("[data-tab]"), function (button) {
			button.className = button.getAttribute("data-tab") === st.tab ? "on" : "";
		});
		var title = modalEl.querySelector(".sr-title");
		var definition = st.detail.definition;
		title.textContent = "재현테스트 · " + (definition && definition.name ? definition.name + " (" + st.detail.history.stepId + ")" : st.detail.history.stepId);
		var target = body();
		var top = target.scrollTop;
		var sameTab = target.getAttribute("data-shown") === st.tab;
		target.textContent = "";
		target.setAttribute("data-shown", st.tab);
		({ "in": renderIn, flow: renderFlow, out: renderOut, replay: renderReplay })[st.tab](target);
		target.scrollTop = sameTab ? top : 0;
	}

	/* ---------- IN ---------- */

	function renderIn(target) {
		var detail = st.detail;
		var history = detail.history;
		var definition = detail.definition || {};
		var facts = add(target, el("dl", "sr-facts"));
		fact(facts, "종류", DstoneAi.stepTypeLabel(history.stepType) + " " + (history.ref || ""));
		if (definition.description) {
			fact(facts, "하는 일(지금 정의)", definition.description);
		}
		if (definition.tools && definition.tools.length) {
			fact(facts, "쓸 수 있는 Tool", definition.tools.join(", "));
		}
		var record = detail.record;
		if (!record) {
			noRecord(target);
			return;
		}
		section(target, "입력 값");
		values(target, record.input);

		var prompts = (record.trace || []).filter(function (item) { return item.kind === "prompt"; });
		if (prompts.length) {
			section(target, "LLM에게 보낸 프롬프트");
			prompts.forEach(function (item) { fold(target, item.agent + " · " + item.role, item.text); });
		}
		if (record.inputs && record.inputs.length) {
			section(target, "입력이 가리키는 폴더·파일(step 시작 때)");
			var list = add(target, el("ul", "sr-list"));
			record.inputs.forEach(function (item) {
				add(list, el("li", "", item.key + " : " + item.path + (item.copied ? " (사본 있음" + (item.fileCount ? ", 파일 " + item.fileCount + "개" : "") + ")" : " (" + item.reason + ")")));
			});
		}
		if (record.reads && record.reads.length) {
			section(target, "읽은 파일 " + record.reads.length + "개(당시 내용)");
			record.reads.forEach(function (item) { fold(target, item.path, item.content != null ? item.content : item.contentNote || "(당시 내용이 없습니다)"); });
		}
	}

	/* ---------- 과정 ---------- */

	function renderFlow(target) {
		var record = st.detail.record;
		if (!record) {
			noRecord(target);
			return;
		}
		if (record.oldFormat) {
			add(target, el("p", "sr-note", "예전 형식의 기록입니다. 프롬프트와 Tool 결과는 남아 있지 않고 인자는 앞부분만 있습니다."));
		}
		trace(target, record.trace);
	}

	function trace(target, items) {
		if (!items || !items.length) {
			add(target, el("p", "sr-empty", "남은 호출이 없습니다."));
			return;
		}
		var order = 0;
		items.forEach(function (item) {
			order++;
			if (item.kind === "prompt") {
				fold(target, order + ". 프롬프트 · " + item.agent + " · " + item.role, item.text);
				return;
			}
			var text = "[인자]\n" + pretty(item.args) + "\n\n[결과]\n" + (item.result === undefined ? "(남아 있지 않습니다)" : pretty(item.result));
			var folded = fold(target, order + ". " + item.name + (item.ok ? "" : " · 실패"), text);
			if (!item.ok) {
				folded.classList.add("sr-failed");
			}
		});
	}

	/* ---------- OUT ---------- */

	function renderOut(target) {
		var history = st.detail.history;
		var record = st.detail.record;
		var facts = add(target, el("dl", "sr-facts"));
		fact(facts, "결과", history.success ? "성공" : "실패");
		fact(facts, "소요", (history.durationMs / 1000).toFixed(1) + "초");
		fact(facts, "끝난 시각", new Date(history.executedAt).toLocaleString());
		if (history.failureReason) {
			section(target, "실패 사유");
			pre(target, history.failureReason).classList.add("sr-error");
		}
		section(target, "출력 값");
		pre(target, pretty(record && record.output != null ? record.output : history.output) || "(없음)");
		if (!record) {
			noRecord(target);
			return;
		}
		section(target, "바뀐 파일 " + (record.changes || []).length + "개");
		changes(target, record.changes);
	}

	function changes(target, list, original) {
		if (!list || !list.length) {
			add(target, el("p", "sr-empty", "바뀐 파일이 없습니다."));
			return;
		}
		list.forEach(function (change) {
			var label = (STATUS[change.status] || change.status) + " · " + change.path;
			if (original) {
				label += " · " + compare(change, original);
			}
			var details = add(target, el("details", "sr-fold"));
			add(details, el("summary", "", label));
			// 펼칠 때 그린다(diff 계산이 길 수 있다)
			details.addEventListener("toggle", function () {
				if (details.open && details.childNodes.length === 1) {
					diff(details, change);
				}
			});
		});
	}

	function compare(change, original) {
		var found = original.filter(function (item) { return item.path === change.path; })[0];
		if (!found) {
			return "당시에는 바뀌지 않음";
		}
		if (change.afterNote || found.afterNote) {
			return "당시 결과와 비교 못 함";
		}
		return found.after === change.after ? "당시 결과와 같음" : "당시 결과와 다름";
	}

	function diff(target, change) {
		var note = change.beforeNote || change.afterNote;
		if (note || (change.status !== "created" && change.before == null) || (change.status !== "deleted" && change.after == null)) {
			add(target, el("p", "sr-note", note || "앞이나 뒤의 내용이 남아 있지 않습니다."));
			if (change.after != null) {
				pre(target, change.after);
			} else if (change.before != null) {
				pre(target, change.before);
			}
			return;
		}
		var a = lines(change.before);
		var b = lines(change.after);
		var head = 0;
		while (head < a.length && head < b.length && a[head] === b[head]) {
			head++;
		}
		var tail = 0;
		while (tail < a.length - head && tail < b.length - head && a[a.length - 1 - tail] === b[b.length - 1 - tail]) {
			tail++;
		}
		var x = a.slice(head, a.length - tail);
		var y = b.slice(head, b.length - tail);
		if (x.length * y.length > MAX_DIFF_CELLS) {
			add(target, el("p", "sr-note", "바뀐 곳이 커서 앞뒤 내용을 그대로 보여 줍니다."));
			add(target, el("div", "sr-label", "바뀌기 전"));
			pre(target, change.before);
			add(target, el("div", "sr-label", "바뀐 뒤"));
			pre(target, change.after);
			return;
		}
		var rows = [];
		a.slice(Math.max(0, head - 3), head).forEach(function (line) { rows.push([" ", line]); });
		lcs(x, y, rows);
		a.slice(a.length - tail, a.length - tail + 3).forEach(function (line) { rows.push([" ", line]); });
		var block = add(target, el("pre", "sr-pre sr-diff"));
		var skipped = 0;
		rows.forEach(function (row, i) {
			// 바뀐 줄에서 3줄보다 먼 같은 줄은 접는다
			if (row[0] === " " && !rows.slice(Math.max(0, i - 3), i + 4).some(function (near) { return near[0] !== " "; })) {
				skipped++;
				return;
			}
			if (skipped) {
				add(block, el("span", "sr-skip", "… 같은 줄 " + skipped + "개"));
				skipped = 0;
			}
			add(block, el("span", row[0] === "+" ? "sr-add" : row[0] === "-" ? "sr-del" : "", row[0] + " " + row[1]));
		});
	}

	function lines(text) {
		return text == null || text === "" ? [] : text.replace(/\r\n/g, "\n").replace(/\n$/, "").split("\n");
	}

	/** 두 줄 목록의 가장 긴 공통 부분을 기준으로 rows에 [" " | "-" | "+", 줄]을 담는다 */
	function lcs(a, b, rows) {
		var width = b.length + 1;
		var table = new Int32Array((a.length + 1) * width);
		var i;
		var j;
		for (i = a.length - 1; i >= 0; i--) {
			for (j = b.length - 1; j >= 0; j--) {
				table[i * width + j] = a[i] === b[j] ? table[(i + 1) * width + j + 1] + 1 : Math.max(table[(i + 1) * width + j], table[i * width + j + 1]);
			}
		}
		i = 0;
		j = 0;
		while (i < a.length || j < b.length) {
			if (i < a.length && j < b.length && a[i] === b[j]) {
				rows.push([" ", a[i]]);
				i++;
				j++;
			} else if (i < a.length && (j >= b.length || table[(i + 1) * width + j] >= table[i * width + j + 1])) {
				rows.push(["-", a[i++]]);
			} else {
				rows.push(["+", b[j++]]);
			}
		}
	}

	/* ---------- 재현 ---------- */

	function renderReplay(target) {
		var possible = st.detail.replay.possible;
		add(target, el("p", "sr-help", "당시 입력으로 이 step 하나를 지금의 정의로 다시 돌립니다. 파일은 당시 모양을 복사한 임시 폴더에만 쓰고, "
			+ "바깥을 바꾸는 Tool은 실행하지 않습니다. 실행 기록과 산출 문서는 바뀌지 않으며, 결과는 팝업을 닫으면 사라집니다."));
		notes(target, "재현할 수 없는 이유", st.detail.replay.reasons, "sr-error");
		notes(target, "알아 둘 점", st.detail.replay.warnings, "sr-note");
		var bar = add(target, el("div", "sr-actions"));
		var running = st.replay && st.replay.status === "RUNNING";
		var run = add(bar, el("button", "", st.replay && !running ? "다시 재현 실행" : "재현 실행"));
		run.type = "button";
		run.disabled = !possible || running;
		run.addEventListener("click", start);
		if (running) {
			var stop = add(bar, el("button", "kn-plain", "중단"));
			stop.type = "button";
			stop.addEventListener("click", function () {
				clearTimeout(st.timer);
				discard(st.replayId);
				st.replayId = null;
				st.replay = null;
				render();
			});
			add(bar, el("span", "sr-note", "실행 중입니다. LLM을 부르는 step은 몇 분 걸릴 수 있습니다."));
		}
		if (st.error) {
			add(target, el("p", "sr-error", st.error));
		}
		var result = st.replay && st.replay.result;
		if (!result) {
			return;
		}
		var record = st.detail.record || {};
		var history = st.detail.history;
		section(target, "출력 비교");
		var columns = add(target, el("div", "sr-columns"));
		column(columns, "당시 · " + (history.success ? "성공" : "실패"), record.output != null ? record.output : history.output, history.failureReason);
		column(columns, "재현 · " + (result.success ? "성공" : "실패") + (result.durationMs != null ? " · " + (result.durationMs / 1000).toFixed(1) + "초" : ""), result.output, result.error);
		section(target, "재현에서 바뀐 파일 " + (result.changes || []).length + "개(임시 폴더에서)");
		changes(target, result.changes, record.changes || []);
		var missed = (record.changes || []).filter(function (item) {
			return !(result.changes || []).some(function (change) { return change.path === item.path; });
		});
		if (missed.length) {
			notes(target, "당시에는 바뀌었지만 재현에서는 바뀌지 않은 파일", missed.map(function (item) { return item.path; }), "sr-note");
		}
		section(target, "재현의 과정");
		trace(target, result.trace);
	}

	function column(target, title, output, error) {
		var box = add(target, el("div", "sr-column"));
		add(box, el("div", "sr-label", title));
		if (error) {
			pre(box, error).classList.add("sr-error");
		}
		pre(box, pretty(output) || "(출력 없음)");
	}

	function start() {
		var mine = st;
		discard(st.replayId);
		st.replayId = null;
		st.error = null;
		st.replay = { status: "RUNNING" };
		render();
		DstoneAi.api("POST", url(), { stepId: st.history.stepId, executedAt: st.history.executedAt })
			.then(function (answer) {
				if (st !== mine) {
					discard(answer.replayId);
					return;
				}
				st.replayId = answer.replayId;
				poll();
			})
			.catch(function (err) { fail(mine, err); });
	}

	function poll() {
		var mine = st;
		var replayId = st.replayId;
		st.timer = setTimeout(function () {
			DstoneAi.api("GET", "/api/ai/replay/jobs/" + encodeURIComponent(replayId))
				.then(function (answer) {
					if (st !== mine || st.replayId !== replayId) {
						return;
					}
					if (answer.status === "RUNNING") {
						poll();
						return;
					}
					st.replay = answer;
					if (st.tab === "replay") {
						render();
					}
				})
				.catch(function (err) { fail(mine, err); });
		}, POLL_MS);
	}

	function fail(mine, err) {
		if (st !== mine) {
			return;
		}
		st.replay = null;
		st.error = "재현하지 못했습니다: " + err.message;
		render();
	}

	/* ---------- 작은 부품 ---------- */

	function noRecord(target) {
		add(target, el("p", "sr-empty", "이 줄의 step 기록이 없어 당시 입력과 과정을 보여 줄 수 없습니다. " + (st.detail.replay.reasons || []).join(" ")));
	}

	function values(target, value) {
		if (value && typeof value === "object" && !Array.isArray(value)) {
			Object.keys(value).forEach(function (key) {
				var text = pretty(value[key]);
				if (text.length < 200 && text.indexOf("\n") < 0) {
					var row = add(target, el("div", "sr-value"));
					add(row, el("b", "", key));
					add(row, el("span", "", text));
				} else {
					fold(target, key + " (" + text.length + "자)", text);
				}
			});
			return;
		}
		pre(target, pretty(value) || "(없음)");
	}

	function pretty(value) {
		if (value == null) {
			return "";
		}
		if (typeof value !== "string") {
			return JSON.stringify(value, null, 2);
		}
		var text = value.trim();
		if (text.charAt(0) === "{" || text.charAt(0) === "[") {
			try {
				return JSON.stringify(JSON.parse(text), null, 2);
			} catch (e) {
				return value;
			}
		}
		return value;
	}

	function notes(target, title, list, className) {
		if (!list || !list.length) {
			return;
		}
		add(target, el("div", "sr-label", title));
		var ul = add(target, el("ul", "sr-list " + className));
		list.forEach(function (text) { add(ul, el("li", "", text)); });
	}

	function fact(list, name, value) {
		var row = add(list, el("div", ""));
		add(row, el("dt", "", name));
		add(row, el("dd", "", value));
	}

	function section(target, title) {
		add(target, el("h4", "sr-section", title));
	}

	function fold(target, title, text) {
		var details = add(target, el("details", "sr-fold"));
		add(details, el("summary", "", title));
		pre(details, text);
		return details;
	}

	function pre(target, text) {
		return add(target, el("pre", "sr-pre", text));
	}

	function el(tag, className, text) {
		var node = document.createElement(tag);
		if (className) {
			node.className = className;
		}
		if (text !== undefined && text !== null) {
			node.textContent = text;
		}
		return node;
	}

	function add(parent, child) {
		parent.appendChild(child);
		return child;
	}

	return { open: open, close: close };
})();
