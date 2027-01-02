/**
 * 고객요청서 목록(ai/sm/request-list.html). 내가 쓴 요청(관리자는 모든 요청)을 카드로 보여 주고, 상세 창에서 질문에 답하고 확정합니다.
 * 주소의 ?id=요청번호 는 그 상세를 바로 열고, ?sent=요청번호 는 방금 보냈다는 안내를 보여 줍니다.
 */
(function () {

	var Sm = DstoneSm;
	var el = Sm.el;
	var button = Sm.button;
	var app;
	var page = 1;

	document.addEventListener("DOMContentLoaded", function () {
		app = document.getElementById("sm-app");
		var params = new URLSearchParams(location.search);
		if (params.get("sent")) {
			Sm.toast("전산팀에 보냈습니다. 질문이 오면 이 목록 맨 위에 표시합니다.");
		}
		load().then(function () {
			if (params.get("id")) {
				open(params.get("id"));
			}
		});
		history.replaceState(null, "", location.pathname);
	});

	/* ============================== 전산팀 질문에 답하기 ============================== */

	/**
	 * 질문 번호 표시([Q-01]). 분석이 현업의 답을 요구 명세의 질문에 잇는 데 쓰고 현업에게는 보이지 않는다(sm-work.js의 SPEC_QUESTION_TAGS).
	 * [쉬운 말로 바꾸기]가 굵게(**) 감싸기도 해서 함께 지운다
	 */
	var QUESTION_TAG = /(\*\*|__)?\[(Q-\d+)\](\*\*|__)?[ \t]*/g;

	function hideTags(text) {
		return String(text || "").replace(QUESTION_TAG, "");
	}

	/**
	 * 질문 글을 질문 하나씩 나눈다. 번호 표시가 둘 이상일 때만 빈 줄로 나누고, 아니면 통째로 질문 하나다.
	 * 질문마다 {tag, text, examples, fallback}. examples는 "예: A / B / C"의 고를 것(둘 이상일 때만),
	 * fallback은 "정하지 않으시면 …로 진행합니다"의 제안이다. 둘 다 화면이 단추로 바꾼다
	 */
	function splitQuestion(question) {
		var text = String(question || "");
		var pieces = (text.match(/\[Q-\d+\]/g) || []).length > 1 ? text.split(/\n\s*\n/) : [text];
		return pieces.map(function (piece) { return piece.trim(); }).filter(function (piece) { return piece; }).map(function (piece) {
			var tag = piece.match(/\[Q-\d+\]/);
			var body = hideTags(piece).trim();
			// "예:"가 한 줄로 따로 있으면 줄 끝까지, 문장 안의 "(예: …)"면 닫는 괄호까지 읽는다. 고를 것 안에 괄호가 있어도 된다
			var example = body.match(/^\s*예\s*[:：]\s*(.+)$/m) || body.match(/예\s*[:：]\s*([^)\n]+)/);
			var examples = example ? example[1].split(/\s+\/\s+/).map(function (choice) { return choice.replace(/^["'“‘]|["'”’]$/g, "").trim(); })
				.filter(function (choice) { return choice && choice.length <= 40; }) : [];
			// 제안은 "정하지 않으시면" 뒤로 그 줄 끝까지다. 끝의 "'…'(으)로 진행합니다." 같은 끝맺음과 따옴표는 뗀다
			var line = body.match(/정하지 않으시면\s*([^\n]+)/);
			var fallback = line ? line[1].replace(/\s*[.。]\s*$/, "").replace(/['’"”]?\s*(?:\(으\)|으)?로\s*(?:진행|만들|하겠)[^'’"”]*$/, "")
				.replace(/^['‘"“]|['’"”]$/g, "").trim() : "";
			return { tag: tag ? tag[0] : "", text: body, examples: examples.length > 1 ? examples : [], fallback: fallback };
		});
	}

	/**
	 * 질문마다 답 칸과 고르는 단추를 둔다. 단추를 누르면 그 질문의 답 칸이 채워지고, 고쳐 쓸 수도 있다.
	 * 답하지 않은 질문은 한 번 확인받고 제안대로(제안이 없으면 '잘 모르겠습니다') 보낸다.
	 * 답에는 질문 번호를 붙여, 다음 분석이 어느 질문의 답인지 알게 한다
	 */
	function answerForm(asks, submit) {
		var many = asks.length > 1;
		var areas = [];
		var box = el("div", {});
		asks.forEach(function (ask, i) {
			var area = el("textarea", { rows: 2, maxlength: 2000, placeholder: "답을 적거나 위의 단추를 눌러 주세요", "aria-label": (many ? "질문 " + (i + 1) + " " : "") + "답변" });
			areas.push(area);
			function fill(value) {
				area.value = value;
				area.focus();
			}
			var quick = ask.examples.map(function (choice) { return button(choice, function () { fill(choice); }, "plain"); });
			if (ask.fallback) {
				quick.push(button("제안대로", function () { fill("제안대로 해 주세요: " + ask.fallback); }, "plain"));
			} else if (!ask.examples.length && ask.text.indexOf("아니면") < 0) {
				quick.push(button("네", function () { fill("네"); }, "plain"));
				quick.push(button("아니요", function () { fill("아니요"); }, "plain"));
			}
			quick.push(button("잘 모르겠습니다", function () { fill("잘 모르겠습니다."); }, "plain"));
			box.appendChild(el("div", { "class": "sm-ask" }, [
				many ? el("b", { text: "질문 " + (i + 1) }) : null,
				el("div", { "class": "sm-pre", text: ask.text }),
				el("div", { "class": "sm-quick" }, quick),
				area]));
		});
		var send = button("답변 보내기", function () {
			var empty = 0;
			var answers = asks.map(function (ask, i) {
				var value = areas[i].value.trim();
				if (!value) {
					empty++;
					value = "(답하지 않음) " + (ask.fallback ? "제안대로 해 주세요: " + ask.fallback : "잘 모르겠습니다.");
				}
				return (ask.tag ? ask.tag + " " : many ? "질문 " + (i + 1) + ": " : "") + value;
			});
			if (empty === asks.length) {
				Sm.toast("답을 적거나 단추를 눌러 주세요.");
				return;
			}
			if (!empty) {
				submit(answers.join("\n\n"));
				return;
			}
			Sm.confirmBox("답변 보내기", ["답하지 않은 질문이 " + empty + "개 있습니다.", "그 질문은 제안대로(제안이 없으면 '잘 모르겠습니다'로) 보냅니다."], "보내기").then(function (ok) {
				if (ok) {
					submit(answers.join("\n\n"));
				}
			});
		});
		box.appendChild(el("div", { "class": "sm-actions" }, [send]));
		return box;
	}

	function load() {
		return Sm.api("GET", "requests?scope=mine&page=" + page).then(render).catch(function (error) {
			Sm.fill(app, el("div", { "class": "ai-panel", text: error.message }));
		});
	}

	function go(next) {
		page = next;
		load().then(function () { window.scrollTo(0, 0); });
	}

	/** 요청 하나에서 작성자가 해야 할 일. 없으면 null */
	function todoOf(row) {
		if (!row.requester) {
			return null;
		}
		return row.status === "FEEDBACK" ? "전산팀 질문에 답해 주세요" : row.status === "CONFIRM_WAIT" ? "내용을 확인하고 확정해 주세요"
			: row.status === "DRAFT" ? "작성을 마치고 보내 주세요" : null;
	}

	// 정렬(답변·확정이 필요한 요청 먼저)과 건수는 서버가 정한다
	function render(result) {
		var rows = result.rows;
		page = result.page;
		var first = rows.filter(function (row) { return row.requester && (row.status === "FEEDBACK" || row.status === "CONFIRM_WAIT"); })[0];
		var banner = result.waiting && first
			? Sm.nextUp("warn", "확인이 필요한 요청이 " + result.waiting + "건 있습니다", "전산팀이 기다리고 있습니다. 맨 위 요청부터 처리해 주세요.",
				{ text: "'" + first.title + "' 열기", onclick: function () { open(first.requestId); } })
			: rows.length ? Sm.nextUp("ok", "지금 처리할 요청이 없습니다", "전산팀이 검토하거나 설계·개발하는 중입니다. 질문이 오면 이곳에 알려 드립니다.")
				: Sm.nextUp("info", "아직 보낸 요청이 없습니다", "바꾸고 싶은 일이 있으면 새 요청을 써 주세요.", { text: "새 요청 쓰기", href: "/ai/sm/request-write.html" });
		Sm.fill(app, el("div", {}, [
			el("section", { "class": "cs-page-head sm-between" }, [
				el("div", {}, [el("h2", { text: "요청목록" }), el("p", { text: "전체 " + result.total + "건" })]),
				// 전산팀이 기다리는 요청이 있으면 그것이 지금 할 일이라, 새 요청 쓰기는 흰 바탕으로 물러난다
				el("a", { "class": "cs-btn" + (result.waiting && first ? " sm-nav-link" : ""), href: "/ai/sm/request-write.html", text: "새 요청 쓰기" })]),
			banner,
			Sm.guide("list", [
				"새로 부탁할 일이 있으면 [새 요청 쓰기]를 눌러 주세요.",
				"노란 표시가 있는 요청은 전산팀이 기다리고 있습니다. 먼저 처리해 주세요.",
				"쓰다 만 요청은 [이어서 쓰기]로 마저 작성해 보내 주세요."])
		].concat(rows.map(card), [Sm.pager(result.page, result.pages, go)])));
	}

	function card(row) {
		var todo = todoOf(row);
		var mine = todo && row.status !== "DRAFT";
		var draft = row.requester && row.status === "DRAFT";
		var label = !row.requester ? "보기" : row.status === "FEEDBACK" ? "답변하기" : row.status === "CONFIRM_WAIT" ? "확인 후 확정" : draft ? "이어서 쓰기" : "보기";
		var meta = [row.projectName || row.projectId, row.requester ? null : "작성자 " + (row.requesterName || row.requesterId), "항목 " + row.itemCount + "건",
			Sm.time(row.updatedAt)].filter(function (one) { return one; }).join("  ·  ");
		return el("div", { "class": "ai-panel sm-card" + (mine ? " sm-mine" : "") }, [
			el("div", {}, [
				el("div", { "class": "sm-card-title" }, [el("b", { text: row.title }), todo ? null : Sm.statusTag(row.status)]),
				todo ? el("div", { "class": "sm-card-todo", text: todo }) : null,
				el("div", { "class": "sm-muted", text: meta })]),
			el("div", { "class": "sm-card-actions" }, [
				draft ? button("삭제", function () { Sm.removeDraft(row.requestId, row.title, load); }, "link") : null,
				button(label, function () {
					if (draft) {
						location.href = "/ai/sm/request-write.html?id=" + encodeURIComponent(row.requestId);
					} else {
						open(row.requestId);
					}
				}, mine ? null : "plain")])]);
	}

	function open(requestId) {
		var dialog = Sm.modal("요청 상세", load);
		function show() {
			return Promise.all([Sm.api("GET", Sm.requestPath(requestId)), Sm.api("GET", Sm.requestPath(requestId, "/document"))]).then(function (results) {
				// 확정할 때는 전산팀이 어떻게 만들려고 하는지 함께 본다. 읽지 못하면 모르고 확정하지 않게 오류를 보인다
				return (results[0].request.status === "CONFIRM_WAIT" ? DstoneSmScreen.plan(requestId) : Promise.resolve(null)).then(function (plan) {
					detail(dialog, show, results[0], results[1].text, plan);
				});
			}).catch(function (error) {
				Sm.fill(dialog.body, el("p", { text: error.message }));
			});
		}
		Sm.fill(dialog.body, el("p", { "class": "sm-muted", text: "불러오고 있습니다…" }));
		show();
	}

	/** plan은 확정할 때만 있다(이렇게 만듭니다). 분석 없이 확정을 요청했으면 null이고 요청서만 보인다 */
	function detail(dialog, show, view, text, plan) {
		var request = view.request;
		var requestId = request.requestId;

		/** 서버에 알리고 상세를 다시 그린다. 실패해도 최신 상태를 다시 읽는다 */
		function act(path, body, message) {
			Sm.api("POST", Sm.requestPath(requestId, path), body).then(function () {
				Sm.toast(message);
			}).catch(Sm.fail).then(show);
		}

		var parts = [
			el("h2", { text: request.title }),
			el("div", { "class": "sm-muted" }, [requestId + "  ·  " + (request.projectName || request.projectId) + "  ·  전산 담당: " + (request.opsName || "-") + "  ",
				Sm.statusTag(request.status)]),
			Sm.flow(request)];

		if (request.status === "REJECTED") {
			var rejected = view.history.filter(function (one) { return one.status === "REJECTED"; }).pop();
			parts.push(el("div", { "class": "sm-warn", text: "진행하지 않는 사유: " + (rejected ? rejected.note : "-") }));
		}

		view.feedback.forEach(function (one) {
			var asks = splitQuestion(one.question);
			var node = el("div", { "class": one.answer ? "sm-field" : "sm-warn" }, [
				el("div", { "class": "sm-muted", text: (one.itemId ? one.itemId + " 항목 · " : "") + (one.askedByName || one.askedBy) + "의 질문 · " + Sm.time(one.askedAt)
					+ (asks.length > 1 ? " · 질문 " + asks.length + "개" : "") })]);
			if (!one.answer && view.editable) {
				node.appendChild(answerForm(asks, function (answer) {
					act("/feedback/" + one.feedbackId + "/answer", { answer: answer }, "답변을 보내고 요청서에 반영했습니다.");
				}));
			} else {
				node.appendChild(el("div", { "class": "sm-pre", text: asks.map(function (ask, i) {
					return (asks.length > 1 ? "질문 " + (i + 1) + ". " : "") + ask.text;
				}).join("\n\n") }));
				if (one.answer) {
					node.appendChild(el("div", { "class": "sm-pre sm-note", text: "답변: " + hideTags(one.answer) }));
				}
			}
			parts.push(node);
		});

		var note = el("textarea", { rows: 2, maxlength: 1000, placeholder: "더 고칠 내용이 있으면 적어 주십시오", "aria-label": "수정할 내용" });
		var confirming = view.requester && request.status === "CONFIRM_WAIT";
		dialog.body.parentNode.classList.toggle("sm-modal-wide", !!plan);
		if (plan) {
			var write = function (what) {
				note.value = (note.value ? note.value + "\n" : "") + what + " → 이렇게 바꿔 주세요: ";
				note.scrollIntoView({ behavior: "smooth", block: "center" });
				note.focus();
			};
			parts.push(DstoneSmScreen.panels(plan, "생각과 다른 것만 알려 주세요.", confirming ? { label: "다르게 해 주세요",
				run: function (what) { write("\"" + what.replace(/\n/g, " ") + "\""); }, pick: write } : null));
		}
		var requestText = el("div", { "class": "sm-field sm-scroll" }, DstoneSmScreen.inDocument(request.status === "DRAFT" ? text : withoutProject(text)));
		parts.push(plan ? el("details", {}, [el("summary", { text: "내가 쓴 요청서 보기" }), requestText]) : requestText);

		if (view.attachments.length) {
			parts.push(el("div", { "class": "sm-files" }, view.attachments.map(function (file) {
				return el("a", { href: "/console/sm/" + Sm.requestPath(requestId, "/attachments/" + file.attachmentId), target: "_blank", text: "📎 " + file.fileName });
			})));
		}

		if (confirming) {
			parts.push(el("div", { "class": "sm-warn" }, [
				el("div", { text: (plan ? "위의 '이렇게 만듭니다'가 생각하신 것과 같으면 확정해 주세요. " : "전산팀과 협의가 끝났습니다. ") + "확정하면 이 내용으로 설계를 시작하며, 이후 변경은 전산팀에 다시 요청해야 합니다." }), note,
				el("p", { "class": "sm-muted", text: "둘 중 하나를 눌러 주세요. 고칠 것이 없으면 확정하시면 됩니다." }),
				el("div", { "class": "sm-actions" }, [
					button("수정할 내용이 있습니다", function () { act("/revise", { note: note.value.trim() }, "전산팀에 알렸습니다."); }, "plain"),
					button("이 내용으로 확정", function () { act("/confirm", { revision: request.revision }, "확정했습니다."); })])]));
		}

		parts.push(el("details", {}, [el("summary", { text: "진행 이력" }), el("ul", {}, view.history.map(function (one) {
			return el("li", { text: Sm.time(one.createdAt) + " · " + (one.note || one.status) + (one.actorName ? " (" + one.actorName + ")" : "") });
		}))]));

		if (view.editable) {
			parts.push(el("div", { "class": "sm-actions" }, [
				request.status === "DRAFT" ? button("삭제", function () {
					Sm.removeDraft(requestId, request.title, function () { location.href = "/ai/sm/request-list.html"; });
				}, "link") : button("요청 취소", function () {
					Sm.confirmBox("요청 취소", ["이 요청을 취소합니다. 취소한 요청은 다시 쓸 수 없습니다."], "요청 취소", true).then(function (ok) {
						if (ok) {
							act("/cancel", null, "요청을 취소했습니다.");
						}
					});
				}, "link"),
				el("a", { "class": request.status === "DRAFT" ? "cs-btn" : "cs-btn sm-nav-link", href: "/ai/sm/request-write.html?id=" + encodeURIComponent(requestId), text: "요청서 수정" })]));
		}
		Sm.fill(dialog.body, parts);
	}

	/** 현업에게 보여 줄 때는 문서의 '## 프로젝트ID' 절을 뺀다 */
	function withoutProject(text) {
		return String(text || "").replace(/^## 프로젝트ID[\s\S]*?(?=^## )/m, "");
	}

})();
