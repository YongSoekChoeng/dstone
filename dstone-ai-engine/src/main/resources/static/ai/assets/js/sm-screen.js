/**
 * 글자로 그린 화면 모습을 실제 화면처럼 그리고, 확정하기 전에 보는 '이렇게 만듭니다'를 만듭니다.
 * 현업요청 검토, 현업의 확정(요청 목록), 요구 명세 승인이 함께 씁니다.
 */
var DstoneSmScreen = (function () {

	var Sm = DstoneSm;
	var el = Sm.el;

	/** 줄 하나를 칸으로 나누는 기호. 앞의 것부터 본다. min은 표로 볼 칸 수 */
	var SPLITS = [{ by: /\s*\|\s*/, min: 2 }, { by: /\s+\/\s+/, min: 3 }, { by: /\s{2,}/, min: 3 }];

	/**
	 * 글자 그림을 그린다. 읽을 수 없는 줄도 버리지 않고 글 그대로 보인다.
	 * buttons: 그 화면의 단추 이름. [ ]가 단추인지 입력 칸인지 가린다
	 */
	function draw(text, buttons) {
		var lines = String(text || "").replace(/\t/g, "    ").split(/\r?\n/);
		var box = el("div", { "class": "sm-draw" });
		var body = null;
		for (var at = 0; at < lines.length;) {
			var title = titleAt(lines, at, buttons);
			if (title || !body) {
				body = el("div", { "class": "sm-draw-body" });
				box.appendChild(el("div", { "class": "sm-draw-window" }, [title ? el("div", { "class": "sm-draw-title", text: title }) : null, body]));
			}
			if (title) {
				at += 1;
				continue;
			}
			var table = tableAt(lines, at);
			if (table) {
				body.appendChild(tableOf(table, buttons));
				at += table.rows.length;
				continue;
			}
			if (lines[at].trim()) {
				body.appendChild(lineOf(lines[at], buttons));
			}
			at += 1;
		}
		return box;
	}

	/** [화면 이름]만 있는 줄이면 그 이름. 맨 앞이나 빈 줄 다음에 오고, 바로 아래에 [ ]가 아닌 내용이 이어져야 한다 */
	function titleAt(lines, at, buttons) {
		var found = /^\s*\[([^\[\]]+)\]\s*$/.exec(lines[at]);
		var next = lines[at + 1] || "";
		var first = at === 0 || !lines[at - 1].trim();
		return found && first && next.trim() && !/^\s*\[/.test(next) && !isButton(found[1], buttons) ? found[1].trim() : null;
	}

	/** 이 줄부터 같은 기호로 같은 수만큼 나뉘는 줄이 두 줄 이상이면 표다. {rows: [{depth, cells}]} */
	function tableAt(lines, at) {
		for (var i = 0; i < SPLITS.length; i++) {
			var rows = [];
			for (var n = at; n < lines.length && lines[n].trim(); n++) {
				var cells = lines[n].trim().split(SPLITS[i].by);
				if (cells.length < SPLITS[i].min || rows.length && cells.length !== rows[0].cells.length) {
					break;
				}
				rows.push({ depth: /^\s*/.exec(lines[n])[0].length, cells: cells });
			}
			if (rows.length > 1) {
				return { rows: rows };
			}
		}
		return null;
	}

	function tableOf(table, buttons) {
		var rows = table.rows;
		// 첫 줄에는 숫자가 없고 아래에는 있으면 첫 줄이 머리글이다
		var head = !/\d/.test(rows[0].cells.join("")) && rows.slice(1).every(function (row) { return /\d/.test(row.cells.join("")); });
		var data = head ? rows.slice(1) : rows;
		var amount = rows[0].cells.map(function (cell, i) {
			return data.some(function (row) { return /,\d{3}/.test(row.cells[i]); }) && data.every(function (row) { return /^[\d,.]*$/.test(row.cells[i]); });
		});
		return el("div", { "class": "sm-draw-table" }, el("table", {}, [
			head ? el("thead", {}, el("tr", {}, rows[0].cells.map(function (cell, i) { return el("th", { "class": amount[i] ? "sm-draw-amount" : null, text: cell }); }))) : null,
			el("tbody", {}, data.map(function (row) {
				return el("tr", {}, row.cells.map(function (cell, i) {
					return el("td", { "class": amount[i] ? "sm-draw-amount" : null, style: i === 0 && row.depth ? "padding-left:" + (13 + row.depth * 7) + "px" : null }, pieces(cell, buttons, true));
				}));
			}))]));
	}

	function lineOf(line, buttons) {
		var depth = /^\s*/.exec(line)[0].length;
		return el("div", { "class": "sm-draw-line", style: depth ? "padding-left:" + depth * 7 + "px" : null }, pieces(line.trim(), buttons, false));
	}

	/** 글 속의 [ ]를 단추나 입력 칸으로 바꾼다 */
	function pieces(text, buttons, inTable) {
		return (text.match(/\[[^\[\]]*\]|[^\[]+|\[/g) || []).map(function (part) {
			if (!/^\[[^\[\]]*\]$/.test(part)) {
				return el("span", { text: part.trim() });
			}
			var label = part.slice(1, -1).trim();
			var input = !isButton(label, buttons) && !(inTable && label) && /^_*$|\d{2}|▼|입력$|\.\.\.$|…$/.test(label);
			return el("span", { "class": input ? "sm-draw-input" : "sm-draw-button", text: label.replace(/^_+$/, "") });
		});
	}

	function isButton(label, buttons) {
		return (buttons || []).indexOf(label.trim()) >= 0;
	}

	/* ---------- 이렇게 만듭니다 ---------- */

	/** 서버에서 읽는다. 지금 내용을 본 분석이 없으면 null */
	function plan(requestId) {
		return Sm.api("GET", Sm.requestPath(requestId, "/plan")).then(function (result) {
			return result && result.screens && result.screens.length ? result : null;
		});
	}

	/** help: 요청서에 없던 것의 안내. action: {label, run(글)}이면 그 줄마다 단추를 단다 */
	function panels(plan, help, action) {
		return el("div", { "class": "sm-plan-box" }, [
			el("section", { "class": "ai-panel", "aria-label": "이렇게 만듭니다" }, [el("h3", { text: "이렇게 만듭니다" })].concat(plan.screens.map(screenOf), [
				el("p", { "class": "sm-muted", text: "그림은 놓이는 것과 차례를 보이는 예시입니다. 색과 글꼴, 안의 자료는 실제와 다릅니다." })])),
			plan.assumed.length ? el("section", { "class": "ai-panel", "aria-label": "말씀하지 않으셔서 이렇게 정했습니다" }, [
				el("h3", { text: "요청서에 없어 이렇게 정했습니다 " + plan.assumed.length + "건" }),
				el("p", { "class": "sm-muted", text: help }),
				el("ul", { "class": "sm-assumed" }, plan.assumed.map(function (one) {
					return el("li", {}, [el("span", { "class": "sm-pre", text: one.text }),
						action ? Sm.button(action.label, function () { action.run(one.text); }, "plain") : null]);
				}))]) : null]);
	}

	function screenOf(screen) {
		return el("div", { "class": "sm-make" }, [
			el("div", {}, [el("h4", { text: screen.name }),
				screen.said.length ? el("div", { "class": "sm-todo-sub", text: "부탁한 말" }) : null].concat(screen.said.map(function (said) {
				return el("blockquote", { text: said });
			}))),
			el("div", { "class": "sm-make-views" }, screen.views.map(function (view) { return draw(view.text, view.buttons); }).concat([
				el("details", { open: !screen.views.length }, [el("summary", { text: "하는 일 " + screen.does.length + "가지" }),
					el("ul", {}, screen.does.map(function (one) {
						return el("li", {}, [el("b", { text: one.when }), el("div", { text: one.then })]);
					}))])]))]);
	}

	return { draw: draw, plan: plan, panels: panels };
})();
