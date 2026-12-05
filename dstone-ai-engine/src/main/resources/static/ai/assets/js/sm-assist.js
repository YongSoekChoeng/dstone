/**
 * SM 실행 화면(run.html)의 설계 도우미 대화 창입니다. sm-run.js가 init()으로 자리를 주고, 실행을 다시 읽을 때마다 refresh()를 부릅니다.
 *
 * - 영향도 분석 승인·설계 승인에서 기다릴 때만 말할 수 있습니다(어느 승인인지는 서버 설정 dstone.ai.sm.assist-stages).
 *   그 밖의 때에는 지난 대화를 접어서 보여 줍니다.
 * - 도우미는 사람이 부를 때만 일합니다. [문서 검토 요청]은 문서 전체를 소스와 대조하고, [보내기]는 물은 것에 답합니다.
 *   저절로 검토하지 않는 이유: 한 번에 1~5분이 걸려, 승인에 올 때마다 하면 읽지 않는 검토에 시간과 비용을 씁니다.
 *   답은 서버가 뒤에서 만들어 busy가 풀릴 때까지 다시 읽습니다.
 *   다시 읽은 내용이 같으면 다시 그리지 않습니다(그리면 스크롤·펼친 근거·입력 포커스가 풀려 화면이 흔들려 보입니다).
 * - 도우미가 답을 만드는 동안에는 입력창과 [보내기]를 비활성화합니다.
 * - 수정 제안은 [반영]해야 문서가 바뀝니다. 의견 초안은 [의견에 넣기]로 승인 패널의 의견 칸에 붙입니다(결정은 사람이 보냅니다).
 */
var DstoneSmAssist = (function () {

	var Sm = DstoneSm;
	var el = Sm.el;
	var button = Sm.button;

	var STAGES = { impact: "영향도 분석 승인", design: "설계 승인" };
	var POLL_MILLIS = 3000;

	var box, options, view = null, timer = null, draft = "", sending = false;
	var shown = null;   // 마지막으로 그린 대화(JSON). 같으면 다시 그리지 않는다

	/**
	 * @param target  대화 창을 그릴 자리
	 * @param settings {requestId, executionId, onApplied(): 문서가 바뀐 뒤, onOpinion(decision, text): 의견 칸에 붙이기}
	 */
	function init(target, settings) {
		box = target;
		options = settings;
	}

	function path(suffix) {
		return Sm.requestPath(options.requestId, "/runs/" + encodeURIComponent(options.executionId) + "/assist" + (suffix || ""));
	}

	/** 서버에서 다시 읽는다 */
	function refresh() {
		clearTimeout(timer);
		return Sm.api("GET", path()).then(show).catch(function (error) {
			view = null;
			shown = null;
			Sm.fill(box, el("div", { "class": "ai-panel sm-assist", text: "도우미 대화를 읽지 못했습니다: " + error.message }));
			setActive(false);
		});
	}

	function show(next) {
		var text = JSON.stringify(next);
		if (text !== shown) {
			shown = text;
			view = next;
			redraw();
		}
		if (view.busy) {
			timer = setTimeout(refresh, POLL_MILLIS);
		}
	}

	/** 도우미가 붙는 승인에서 기다릴 때만 승인 패널 옆에 나란히 놓는다 */
	function setActive(active) {
		if (options.onLayout) {
			options.onLayout(active);
		}
	}

	/** 대화 목록이 맨 아래였으면 새 말이 보이게 맨 아래로, 아니면 보던 자리를 그대로 둔다 */
	function redraw() {
		var before = box.querySelector(".sm-assist-log");
		var atBottom = !before || before.scrollTop + before.clientHeight >= before.scrollHeight - 30;
		var top = before ? before.scrollTop : 0;
		render();
		var log = box.querySelector(".sm-assist-log");
		if (log) {
			log.scrollTop = atBottom ? log.scrollHeight : top;
		}
	}

	function render() {
		setActive(view.active);
		var messages = view.messages || [];
		if (!view.active) {
			if (!messages.length) {
				Sm.fill(box, []);
				return;
			}
			Sm.fill(box, el("details", { "class": "ai-panel sm-assist-past" }, [
				el("summary", { text: "설계 도우미와 나눈 대화 " + messages.length + "건" }),
				el("div", { "class": "sm-assist-log sm-assist-log-past" }, messages.map(messageNode))]));
			return;
		}
		var head = el("div", { "class": "sm-between" }, [
			el("div", {}, [el("h3", { text: "설계 도우미" }), el("span", { "class": "sm-muted", text: STAGES[view.stage] || view.stage })]),
			view.canTalk ? button("문서 검토 요청", recheck, "plain", view.busy || sending) : null]);
		var log = el("div", { "class": "sm-assist-log", "aria-live": "polite" }, messages.map(messageNode));
		if (view.busy) {
			log.appendChild(el("div", { "class": "sm-msg sm-wait" }, [el("span", { "class": "sm-spinner", "aria-hidden": "true" }),
				"도우미가 문서와 시스템을 확인하고 있습니다… (몇십 초에서 몇 분)"]));
		} else if (!messages.length) {
			log.appendChild(el("p", { "class": "sm-muted", text: view.canTalk
				? "궁금한 것을 아래에 물어보시거나, 문서 전체를 소스와 대조해 보려면 오른쪽 위 [문서 검토 요청]을 누르십시오. 검토는 몇십 초에서 몇 분 걸립니다."
				: "아직 나눈 대화가 없습니다." }));
		}
		Sm.fill(box, el("div", { "class": "ai-panel sm-assist" }, [head,
			el("p", { "class": "sm-muted sm-assist-guide", text: "시스템(분석 결과, 소스, DB)을 조사해 근거와 함께 답합니다. 고칠 곳은 제안만 하며, [반영]해야 문서가 바뀝니다." }),
			log, view.canTalk ? composer() : el("p", { "class": "sm-muted", text: "이 단계의 담당자만 도우미와 대화할 수 있습니다." })]));
	}

	function composer() {
		// 도우미가 답을 만드는 동안에는 말을 받지 않으므로, 입력창부터 막아 기다리라는 뜻을 보여 준다
		var waiting = view.busy || sending;
		var area = el("textarea", { rows: 3, value: draft, "aria-label": "도우미에게 할 말", disabled: waiting,
			placeholder: waiting ? "도우미가 답을 만드는 중입니다. 답이 오면 입력할 수 있습니다."
				: "예: 이 메소드를 부르는 다른 화면이 있나요? / B-03의 설계가 빠진 것 같아요. (Ctrl+Enter로 보내기)",
			oninput: function () { draft = area.value; } });
		var send = button(waiting ? "답 기다리는 중" : "보내기", function () { talk(area.value); }, null, waiting);
		area.onkeydown = function (event) {
			if (event.key === "Enter" && (event.ctrlKey || event.metaKey)) {
				event.preventDefault();
				talk(area.value);
			}
		};
		return el("div", { "class": "sm-composer" + (waiting ? " sm-composer-wait" : "") }, [el("div", { "class": "sm-row" }, [area, send])]);
	}

	function talk(text) {
		if (!text.trim() || view.busy || sending) {
			return;
		}
		sending = true;
		draft = text;
		redraw();
		Sm.api("POST", path(), { message: text }).then(function (next) {
			draft = "";
			sending = false;
			shown = null;
			show(next);
		}).catch(function (error) {
			sending = false;
			shown = null;
			Sm.fail(error);
			refresh();
		});
	}

	function recheck() {
		if (!confirm("도우미가 지금 문서 전체를 소스와 대조해 확인한 것과 걸리는 점을 알려 드립니다. 몇십 초에서 몇 분 걸립니다.")) {
			return;
		}
		Sm.api("POST", path(), { recheck: true }).then(show).catch(function (error) {
			Sm.fail(error);
			refresh();
		});
	}

	/* ============================== 말 하나 ============================== */

	function messageNode(message, index, all) {
		var nodes = [];
		var previous = index > 0 ? all[index - 1] : null;
		if (!previous || previous.stage !== message.stage) {
			nodes.push(el("div", { "class": "sm-assist-stage", text: STAGES[message.stage] || message.stage }));
		}
		if (message.role === "user") {
			nodes.push(el("div", { "class": "sm-msg sm-me", title: (message.authorName || message.authorId || "") + " · " + Sm.time(message.createdAt) }, message.body));
			return el("div", {}, nodes);
		}
		var detail = message.detail || {};
		var bubble = el("div", { "class": "sm-assist-answer" + (message.kind === "failed" ? " sm-warn" : "") }, [
			el("div", { "class": "sm-muted sm-assist-meta", text: (message.kind === "briefing" ? "도우미 문서 검토" : "도우미") + " · " + Sm.time(message.createdAt) }),
			Sm.markdown(message.body)]);
		var evidence = detail.evidence || [];
		if (evidence.length) {
			bubble.appendChild(el("details", { "class": "sm-assist-evidence" }, [el("summary", { text: "근거 " + evidence.length + "곳" }),
				el("ul", {}, evidence.map(function (one) {
					return el("li", {}, [el("code", { text: one.where || "" }), " ", one.note || ""]);
				}))]));
		}
		(detail.proposals || []).forEach(function (proposal, at) {
			bubble.appendChild(proposalNode(message, proposal, at));
		});
		if (detail.opinion && detail.opinion.text) {
			bubble.appendChild(opinionNode(detail.opinion));
		}
		if (detail.question) {
			bubble.appendChild(questionNode(detail.question));
		}
		nodes.push(bubble);
		return el("div", {}, nodes);
	}

	/** 지금 기다리는 승인에서 낸 제안인지. 지난 단계의 제안은 보기만 한다 */
	function current(message) {
		return view.active && view.canTalk && message.executionId === options.executionId && message.stepId === view.stepId;
	}

	function proposalNode(message, proposal, at) {
		var state = proposal.state;
		var tag = state === "applied" ? el("span", { "class": "sm-tag sm-tag-ok", text: "반영함" })
			: state === "ignored" ? el("span", { "class": "sm-tag sm-tag-off", text: "무시함" })
			: el("span", { "class": "sm-tag sm-tag-warn", text: "수정 제안" });
		var node = el("div", { "class": "sm-assist-proposal" }, [
			el("div", { "class": "sm-between" }, [el("b", { text: proposal.document }), tag]),
			proposal.reason ? el("p", { "class": "sm-assist-reason", text: proposal.reason }) : null,
			el("div", { "class": "sm-assist-diff" }, [
				el("div", { "class": "sm-assist-before" }, [el("span", { text: "변경 전" }), el("pre", { text: proposal.before || "" })]),
				el("div", { "class": "sm-assist-after" }, [el("span", { text: "변경 후" }), el("pre", { text: proposal.after || "" })])])]);
		if (state === "open" && current(message)) {
			node.appendChild(el("div", { "class": "sm-actions" }, [
				button("무시", function () { decide(message, at, "ignore"); }, "plain"),
				button("반영", function () {
					if (confirm(proposal.document + "에 반영합니다.")) {
						decide(message, at, "apply");
					}
				})]));
		}
		return node;
	}

	function decide(message, at, action) {
		Sm.api("POST", path("/proposal"), { messageId: message.messageId, index: at, action: action }).then(function (next) {
			show(next);
			if (action === "apply") {
				Sm.toast("문서에 반영했습니다.");
				if (options.onApplied) {
					options.onApplied();
				}
			}
		}).catch(function (error) {
			Sm.fail(error);
			refresh();
		});
	}

	function opinionNode(opinion) {
		return el("div", { "class": "sm-assist-opinion" }, [
			el("div", { "class": "sm-between" }, [el("b", { text: "의견 초안" + (opinion.decision ? " · " + opinion.decision : "") }),
				view.active && view.canTalk && options.onOpinion ? button("의견에 넣기", function () {
					options.onOpinion(opinion.decision, opinion.text);
					Sm.toast("승인 패널의 의견 칸에 넣었습니다. 내용을 확인하고 결정을 보내 주십시오.");
				}, "plain") : null]),
			el("div", { "class": "sm-pre" }, opinion.text)]);
	}

	function questionNode(question) {
		return el("div", { "class": "sm-assist-opinion" }, [
			el("div", { "class": "sm-between" }, [el("b", { text: "현업 질문 초안" }), button("복사", function () {
				if (navigator.clipboard) {
					navigator.clipboard.writeText(question).then(function () {
						Sm.toast("복사했습니다. 현업요청 검토 화면의 질문 칸에 붙여 넣고 [쉬운 말로 바꾸기]를 써 보십시오.");
					});
				}
			}, "plain")]),
			el("div", { "class": "sm-pre" }, question)]);
	}

	return { init: init, refresh: refresh };
})();
