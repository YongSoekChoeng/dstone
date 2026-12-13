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
				el("a", { "class": "cs-btn", href: "/ai/sm/request-write.html", text: "새 요청 쓰기" })]),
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
				detail(dialog, show, results[0], results[1].text);
			}).catch(function (error) {
				Sm.fill(dialog.body, el("p", { text: error.message }));
			});
		}
		Sm.fill(dialog.body, el("p", { "class": "sm-muted", text: "불러오고 있습니다…" }));
		show();
	}

	function detail(dialog, show, view, text) {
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
			var node = el("div", { "class": one.answer ? "sm-field" : "sm-warn" }, [
				el("div", { "class": "sm-muted", text: (one.itemId ? one.itemId + " 항목 · " : "") + (one.askedByName || one.askedBy) + "의 질문 · " + Sm.time(one.askedAt) }),
				// [Q-01]은 분석이 답을 질문에 잇는 표시라 현업에게는 보이지 않는다(sm-work.js의 SPEC_QUESTION_TAGS)
				el("div", { "class": "sm-pre", text: String(one.question || "").replace(/\[Q-\d+\][ \t]*/g, "") })]);
			if (one.answer) {
				node.appendChild(el("div", { "class": "sm-pre sm-note", text: "답변: " + one.answer }));
			} else if (view.editable) {
				var input = el("textarea", { rows: 3, maxlength: 4000, placeholder: "답변을 적어 주십시오", "aria-label": "답변" });
				node.appendChild(input);
				node.appendChild(el("div", { "class": "sm-actions" }, [
					button("잘 모르겠습니다", function () { act("/feedback/" + one.feedbackId + "/answer", { answer: "잘 모르겠습니다" }, "답변을 보냈습니다."); }, "plain"),
					button("답변 보내기", function () {
						if (!input.value.trim()) {
							Sm.toast("답변을 입력해 주십시오.");
							return;
						}
						act("/feedback/" + one.feedbackId + "/answer", { answer: input.value }, "답변을 보내고 요청서에 반영했습니다.");
					})]));
			}
			parts.push(node);
		});

		parts.push(el("div", { "class": "sm-field sm-scroll" }, Sm.markdown(request.status === "DRAFT" ? text : withoutProject(text))));

		if (view.attachments.length) {
			parts.push(el("div", { "class": "sm-files" }, view.attachments.map(function (file) {
				return el("a", { href: "/console/sm/" + Sm.requestPath(requestId, "/attachments/" + file.attachmentId), target: "_blank", text: "📎 " + file.fileName });
			})));
		}

		if (view.requester && request.status === "CONFIRM_WAIT") {
			var note = el("textarea", { rows: 2, maxlength: 1000, placeholder: "더 고칠 내용이 있으면 적어 주십시오", "aria-label": "수정할 내용" });
			parts.push(el("div", { "class": "sm-warn" }, [
				el("div", { text: "전산팀과 협의가 끝났습니다. 확정하면 이 내용으로 설계를 시작하며, 이후 변경은 전산팀에 다시 요청해야 합니다." }), note,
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
				el("a", { "class": "cs-btn", href: "/ai/sm/request-write.html?id=" + encodeURIComponent(requestId), text: "요청서 수정" })]));
		}
		Sm.fill(dialog.body, parts);
	}

	/** 현업에게 보여 줄 때는 문서의 '## 프로젝트ID' 절을 뺀다 */
	function withoutProject(text) {
		return String(text || "").replace(/^## 프로젝트ID[\s\S]*?(?=^## )/m, "");
	}

})();
