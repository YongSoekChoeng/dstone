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
	 * options: {news: 지금 화면에 없던 이름 [](새로 생김 표시), pick(어디)(화면 이름, 칸, 단추를 누르면 부른다)}
	 */
	function draw(text, buttons, options) {
		var settings = options || {};
		var news = settings.news || [];
		var lines = String(text || "").replace(/\t/g, "    ").split(/\r?\n/);
		var box = el("div", { "class": "sm-draw" });
		var body = null;
		var look = null;   // 지금 그리는 화면: {buttons, screen, news, pick}
		for (var at = 0; at < lines.length;) {
			var title = titleAt(lines, at, buttons);
			if (title || !body) {
				body = el("div", { "class": "sm-draw-body" });
				// 화면 자체가 새것이면 그 안의 칸마다 표시하지 않는다
				var whole = title && news.indexOf(title.name) >= 0;
				look = { buttons: buttons, screen: title ? title.name : "", news: whole ? [] : news, pick: settings.pick };
				box.appendChild(el("div", { "class": "sm-draw-window" }, [title ? el("div", { "class": "sm-draw-title" }, [
					named(title.name, null, look), whole ? el("span", { "class": "sm-tag sm-tag-info", text: "새 화면" }) : null,
					title.note ? el("span", { "class": "sm-muted", text: title.note }) : null]) : null, body]));
			}
			if (title) {
				at += 1;
				continue;
			}
			var table = tableAt(lines, at);
			if (table) {
				body.appendChild(tableOf(table, look));
				at += table.rows.length;
				continue;
			}
			if (lines[at].trim()) {
				body.appendChild(lineOf(lines[at], look));
			}
			at += 1;
		}
		return box;
	}

	/** [화면 이름]이나 [화면 이름] (언제 보이는지)만 있는 줄이면 {name, note}. 맨 앞이나 빈 줄 다음에 오고, 바로 아래에 [ ]가 아닌 내용이 이어져야 한다 */
	function titleAt(lines, at, buttons) {
		var found = /^\s*\[([^\[\]]+)\]\s*(\([^()]*\))?\s*$/.exec(lines[at]);
		var next = lines[at + 1] || "";
		var first = at === 0 || !lines[at - 1].trim();
		return found && first && next.trim() && !/^\s*\[/.test(next) && !isButton(found[1], buttons) ? { name: found[1].trim(), note: found[2] } : null;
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

	function tableOf(table, look) {
		var rows = table.rows;
		// 첫 줄에는 숫자가 없고 아래에는 있으면 첫 줄이 머리글이다
		var head = !/\d/.test(rows[0].cells.join("")) && rows.slice(1).every(function (row) { return /\d/.test(row.cells.join("")); });
		var data = head ? rows.slice(1) : rows;
		var amount = rows[0].cells.map(function (cell, i) {
			return data.some(function (row) { return /,\d{3}/.test(row.cells[i]); }) && data.every(function (row) { return /^([\d,.]+ ?[^\d\s]{0,2})?$/.test(row.cells[i]); });
		});
		return el("div", { "class": "sm-draw-table" }, el("table", {}, [
			head ? el("thead", {}, el("tr", {}, rows[0].cells.map(function (cell, i) { return el("th", { "class": amount[i] ? "sm-draw-amount" : null }, cell ? named(cell, null, look) : null); }))) : null,
			el("tbody", {}, data.map(function (row) {
				return el("tr", {}, row.cells.map(function (cell, i) {
					return el("td", { "class": amount[i] ? "sm-draw-amount" : null, style: i === 0 && row.depth ? "padding-left:" + (13 + row.depth * 7) + "px" : null }, pieces(cell, look, true));
				}));
			}))]));
	}

	function lineOf(line, look) {
		var depth = /^\s*/.exec(line)[0].length;
		if (/^\s*\([^()]*\)\s*$/.test(line)) {
			return el("div", { "class": "sm-muted", text: line.trim() });
		}
		return el("div", { "class": "sm-draw-line", style: depth ? "padding-left:" + depth * 7 + "px" : null }, pieces(line.trim(), look, false));
	}

	/** 글 속의 [ ]를 단추나 입력 칸으로 바꾼다 */
	function pieces(text, look, inTable) {
		var parts = text.match(/\[[^\[\]]*\]|[^\[]+|\[/g) || [];
		return parts.map(function (part, i) {
			if (!/^\[[^\[\]]*\]$/.test(part)) {
				// 바로 뒤에 [ ]가 오면 그 칸의 이름이다
				return !inTable && i + 1 < parts.length && parts[i + 1].length > 1 ? named(part.trim(), null, look) : el("span", { text: part.trim() });
			}
			var label = part.slice(1, -1).trim();
			var input = !isButton(label, look.buttons) && !(inTable && label) && /^_*$|\d{2}|▼|입력$|선택$|\.\.\.$|…$/.test(label);
			return input ? el("span", { "class": "sm-draw-input", text: label.replace(/^_+$/, "") }) : named(label, "sm-draw-button", look);
		});
	}

	/** 화면, 칸, 단추의 이름. 새로 생긴 것이면 표시하고, 고칠 수 있는 곳이면 눌러서 고를 수 있게 한다 */
	function named(text, cls, look) {
		var name = text.replace(/\s*:$/, "");
		var fresh = name !== look.screen && look.news.indexOf(name) >= 0;
		var node = el("span", { "class": [cls, fresh ? "sm-draw-new" : null, look.pick ? "sm-draw-pick" : null].filter(Boolean).join(" ") || null, text: text,
			title: fresh ? "새로 생김" : null });
		if (look.pick) {
			var where = (look.screen ? "[" + look.screen + "] 화면" : "그림") + (name === look.screen ? "" : "의 '" + name + "'");
			node.setAttribute("role", "button");
			node.tabIndex = 0;
			node.onclick = function () { look.pick(where); };
			node.onkeydown = function (event) {
				if (event.key === "Enter" || event.key === " ") {
					event.preventDefault();
					look.pick(where);
				}
			};
		}
		return node;
	}

	/**
	 * 글 속의 화면 모습. 서버(SmContent.drawing)와 같은 규칙이다: 첫 빈 줄 다음부터, 화면 이름이 더 먼저면 화면 이름부터.
	 * 그림이 없으면 빈 글
	 */
	function drawingOf(text) {
		var screen = /^[ \t]*(?:\[[^\[\]\r\n]{2,60}\]|<[^<>\r\n]{2,60}>)[ \t]*$/m.exec(text || "");
		if (!screen) {
			return "";
		}
		var blank = /\r?\n[ \t]*\r?\n/.exec(text);
		var start = blank && blank.index + blank[0].length < screen.index ? blank.index + blank[0].length : screen.index;
		return text.slice(start).replace(/\s+$/, "");
	}

	/** 글 속의 그림만 화면처럼 바꿔 보인다. drawing이 글에 없으면 null */
	function inText(text, drawing, options) {
		var at = drawing ? text.indexOf(drawing) : -1;
		if (at < 0) {
			return null;
		}
		var before = text.slice(0, at).trim();
		var after = text.slice(at + drawing.length).trim();
		return [before ? el("div", { "class": "sm-pre", text: before }) : null, draw(drawing, null, options),
			options && options.news && options.news.length ? el("p", { "class": "sm-muted sm-draw-legend" }, [el("span", { "class": "sm-draw-new", text: "이 표시" }), "는 새로 생기는 것입니다."]) : null,
			after ? el("div", { "class": "sm-pre", text: after }) : null];
	}

	function isButton(label, buttons) {
		return (buttons || []).indexOf(label.trim()) >= 0;
	}

	/**
	 * 요청서와 분석 문서(마크다운)를 그리되, 화면 모습은 글 대신 그림으로 보인다. 그림으로 읽을 수 없는 글은 그대로 둔다.
	 * 마크다운이 빈칸을 줄여 표를 가를 수 없게 되므로, 그리기 전에 그 자리를 표시로 바꿔 두었다가 그림을 넣는다
	 */
	function inDocument(text, options) {
		var drawings = [];
		function mark(drawing) {
			drawings.push(drawing);
			return "SMDRAWING" + (drawings.length - 1) + "END";
		}
		// 요구 명세: '… 보이는 모습' 제목 아래의 글 상자
		var source = String(text || "").replace(/\r\n/g, "\n").replace(/^(#{1,6} .*보이는 모습[ \t]*\n+)```[a-z]*\n([\s\S]*?)\n```[ \t]*$/gm, function (all, heading, drawing) {
			return heading + mark(drawing);
		});
		// 요청서: '- **칸 이름**: 글'과 그 아래 두 칸 들여 쓴 줄
		source = source.replace(/^(- \*\*[^\n]+?\*\*: )([^\n]*(?:\n(?:  [^\n]*|[ \t]*(?=\n  )))*)/gm, function (all, label, value) {
			var plain = value.replace(/\n  /g, "\n");
			var drawing = drawingOf(plain);
			return drawing ? label + plain.slice(0, plain.indexOf(drawing)).trim().replace(/\n/g, "\n  ") + "\n\n  " + mark(drawing) : all;
		});
		var box = Sm.markdown(source);
		Array.prototype.forEach.call(box.querySelectorAll("p, li"), function (node) {
			var found = /^\s*SMDRAWING(\d+)END\s*$/.exec(node.textContent);
			if (found && drawings[found[1]] !== undefined) {
				node.textContent = "";
				node.parentNode.replaceChild(draw(drawings[found[1]], null, options), node);
			}
		});
		return box;
	}

	/* ---------- 이렇게 만듭니다 ---------- */

	/** 서버에서 읽는다. 지금 내용을 본 분석이 없으면 null */
	function plan(requestId) {
		return Sm.api("GET", Sm.requestPath(requestId, "/plan")).then(function (result) {
			return result && result.screens && result.screens.length ? result : null;
		});
	}

	/** help: 요청서에 없던 것의 안내. action: {label, run(글), pick(어디)}이면 그 줄마다 단추를 달고, 그림에서 고칠 곳을 누를 수 있다 */
	function panels(plan, help, action) {
		return el("div", { "class": "sm-plan-box" }, [
			el("section", { "class": "ai-panel", "aria-label": "이렇게 만듭니다" }, [el("h3", { text: "이렇게 만듭니다" })].concat(plan.screens.map(function (screen) { return screenOf(screen, action); }), [
				el("p", { "class": "sm-muted", text: (action ? "그림에서 다른 곳이 있으면 그곳을 눌러 적어 주세요. " : "") + "그림은 놓이는 것과 차례를 보이는 예시입니다. 색과 글꼴, 안의 자료는 실제와 다릅니다." })])),
			plan.assumed.length ? el("section", { "class": "ai-panel", "aria-label": "말씀하지 않으셔서 이렇게 정했습니다" }, [
				el("h3", { text: "요청서에 없어 이렇게 정했습니다 " + plan.assumed.length + "건" }),
				el("p", { "class": "sm-muted", text: help }),
				el("ul", { "class": "sm-assumed" }, plan.assumed.map(function (one) {
					return el("li", {}, [el("span", { "class": "sm-pre", text: one.text }),
						action ? Sm.button(action.label, function () { action.run(one.text); }, "plain") : null]);
				}))]) : null]);
	}

	function screenOf(screen, action) {
		return el("div", { "class": "sm-make" }, [
			el("div", {}, [el("h4", { text: screen.name }),
				screen.said.length ? el("div", { "class": "sm-todo-sub", text: "부탁한 말" }) : null].concat(screen.said.map(function (said) {
				return el("blockquote", { text: said });
			}))),
			el("div", { "class": "sm-make-views" }, screen.views.map(function (view) { return draw(view.text, view.buttons, { pick: action ? action.pick : null }); }).concat([
				el("details", { open: !screen.views.length }, [el("summary", { text: "하는 일 " + screen.does.length + "가지" }),
					el("ul", {}, screen.does.map(function (one) {
						return el("li", {}, [el("b", { text: one.when }), el("div", { text: one.then })]);
					}))])]))]);
	}

	return { draw: draw, drawingOf: drawingOf, inText: inText, inDocument: inDocument, plan: plan, panels: panels };
})();
