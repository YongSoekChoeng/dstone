/**
 * 검토·설계·개발의 도우미 대화 창입니다. 모양은 sm-helper.js를 씁니다.
 *
 * 붙는 자리는 두 곳입니다. init()으로 자리를 주고 refresh()로 다시 읽습니다.
 * - 실행 화면(sm-run.js, executionId 있음): 승인에서 기다릴 때만 말할 수 있다(어느 승인인지는 서버 설정 dstone.ai.sm.assist-stages).
 *   그 밖의 때에는 지난 대화를 접어서 보여 준다.
 * - 현업요청 검토 화면(sm-work.js, executionId 없음): 현업에게 무엇을 물을지 돕는다. 분석 문서도 읽지만 고치지 않고, 내놓는 것은 질문 초안이다.
 *   문서를 고치는 일(수정 제안, 의견 초안)은 실행 화면의 도우미가 한다. 두 화면의 대화는 따로다.
 *
 * - 이번 단계(검토 화면은 검토 대화, 실행 화면은 지금 승인)의 대화만 펼치고, 그 앞의 대화는 "이전 대화 N건"으로 접는다.
 *   재개발 뒤 같은 승인에 다시 오면, 이번에 도착하기 전의 말도 이전 대화다(arrivedAt).
 *   다른 사람·단계의 대화도 인수인계에 쓰도록 지우지 않는다.
 *   이번 단계 안에서도 마지막 주고받음만 펼치고 앞의 것은 한 줄로 접는다(sm-helper.js conversation).
 * - 도우미는 사람이 부를 때만 일한다. 점검 요청 단추는 지금 단계를 통째로 살핀다(결정하기 전에 한 번 권하지만, 안 해도 결정할 수 있다), [보내기]는 물은 것에 답한다.
 *   저절로 점검하지 않는 이유: 한 번에 1~5분이 걸려, 화면에 올 때마다 하면 읽지 않는 점검에 시간과 비용을 쓴다.
 *   답은 서버가 뒤에서 만들어 busy가 풀릴 때까지 다시 읽는다.
 *   다시 읽은 내용이 같으면 다시 그리지 않는다(그리면 스크롤·펼친 근거·입력 포커스가 풀려 화면이 흔들려 보인다).
 * - 수정 제안은 [반영]해야 문서가 바뀐다. 의견 초안은 [의견에 넣기], 현업 질문 초안은 [질문 칸에 넣기]로 옮긴다(보내는 것은 사람이다).
 * - 도우미 칸은 화면 오른쪽 같은 자리에 늘 있다. 물어볼 수 없는 때(AI 작업 중, 다른 담당자 차례)에는 그 이유를 보인다(settings.closedReason).
 * - 화면 곳곳의 [도우미에게 묻기]는 ask(글)로 입력칸을 채우기만 한다. 보내는 것은 사람이다.
 * - 점검이 끝나면 알림을 띄우고, 이 단계에서 도우미가 짚은 것과 반영한 것을 센다.
 */
var DstoneSmAssist = (function () {

	var Sm = DstoneSm;
	var Helper = DstoneSmHelper;
	var el = Sm.el;
	var button = Sm.button;

	var POLL_MILLIS = 3000;
	/** 단계마다 [이름, 도와줄 수 있는 일, 점검 단추, 예시 말, 언제 쓰는지] */
	var STAGES = {
		request: ["현업요청 검토", "요청서와 분석 문서를 지금 시스템과 대조해 빈틈을 짚고, 현업에게 보낼 질문을 만들어 드립니다.", "점검 요청",
			["현업에 확정을 요청해도 될까요?", "현업에게 무엇을 물어봐야 하나요?", "이 요청이 바꾸게 될 화면과 데이터는 무엇인가요?"],
			"언제 쓰나요: 확정을 요청하기 전에 한 번. 지적이 없어도 왼쪽에 적힌 것은 직접 확인해 주세요."],
		spec: ["요구 명세 승인", "요구 명세가 뜻과 맞는지 설명해 드리고, 고칠 내용의 의견 초안을 만들어 드립니다.", "명세 점검 요청",
			["승인하기 전에 꼭 확인할 것은 무엇인가요?", "AI가 채운 것 가운데 달라질 수 있는 것은 무엇인가요?", "고칠 내용을 의견 초안으로 써 주세요."],
			"언제 쓰나요: 결정하기 전에 한 번. 지적이 없어도 왼쪽에 적힌 것은 직접 확인해 주세요."],
		design: ["설계 승인", "설계가 요구사항을 빠짐없이 담았는지 확인하고, 고칠 곳을 제안해 드립니다.", "설계 점검 요청",
			["요구사항 가운데 설계에서 빠진 것이 있나요?", "개발자가 이 설계만 보고 만들 수 있나요?", "데이터베이스 변경이 필요한지 알려 주세요."],
			"언제 쓰나요: 승인하기 전에 한 번, 그리고 화면이나 처리 방식을 크게 고친 뒤. 지적이 없어도 왼쪽에 적힌 것은 직접 확인해 주세요."],
		develop: ["개발 승인", "개발 결과가 설계대로인지 살피고, 직접 확인할 순서와 고칠 내용의 의견 초안을 만들어 드립니다.", "개발 결과 점검 요청",
			["승인하기 전에 직접 무엇을 눌러 봐야 하나요?", "안 되는 동작의 원인을 찾아 주세요.", "고칠 내용을 의견 초안으로 써 주세요."],
			"언제 쓰나요: 개발 결과를 승인하기 전에 무엇을 확인할지 모를 때."]
	};
	/** 바뀐 코드를 따라가 보는 점검(view.codeCheck)일 때, 문서를 살피는 점검 대신 쓰는 말 */
	var CODE_CHECK = {
		ask: ["고치다가 다른 동작이 깨지지 않았는지, 바뀐 코드를 AI가 따라가 봅니다.", "보통 5분쯤 걸립니다. 그동안 내 PC에서 계속 확인하셔도 됩니다."],
		help: "고치다가 깨진 동작이 없는지 봅니다. 여러 번 고쳤어도 마지막에 한 번이면 됩니다. 보통 5분쯤 걸립니다.",
		waiting: "바뀐 코드를 따라가고 있습니다. 보통 5분쯤 걸립니다. 그동안 내 PC에서 계속 확인하셔도 됩니다."
	};
	/** 검토용 분석에서의 이름. 검토용 분석은 승인하지 않고 문서만 고치며, 끝나면 현업에 확정을 요청한다 */
	var REVIEW_STAGES = {
		spec: ["분석 문서 점검", "요구 명세를 지금 시스템과 대조해 틀린 곳은 고칠 의견을 써 드리고, 현업이 정할 것은 질문으로 만들어 드립니다.", "분석 문서 점검 요청",
			["현업에 확정을 요청해도 될까요?", "AI가 채운 것 가운데 달라질 수 있는 것은 무엇인가요?", "현업에게 무엇을 물어봐야 하나요?"],
			"언제 쓰나요: 결정하기 전에 한 번. 지적이 없어도 왼쪽에 적힌 것은 직접 확인해 주세요."]
	};
	var OTHER = ["", "문서와 시스템을 확인해 근거와 함께 답해 드립니다.", "점검 요청", []];

	var box = null, options = null, view = null, timer = null, draft = "", sending = false;
	var shown = null;   // 마지막으로 그린 대화(JSON). 같으면 다시 그리지 않는다
	var input = null;   // 지금 그려 둔 입력칸
	var pastOpen = false;   // 이전 대화를 펼쳐 둔 상태
	var arrived = null;     // 실행이 지금 승인에 도착한 때. 그 전의 말은 같은 승인이어도 지난 것이다
	var openTurns = {};     // 눌러서 펼쳐 둔 지난 대화
	var seen = null;        // 마지막으로 보여 준 대화의 끝. 달라지면 새 말로 옮긴다
	var wasBusy = false;    // 바로 전에 읽었을 때 답을 만드는 중이었는지(끝나면 알림을 띄운다)

	/**
	 * @param target  대화 창을 그릴 자리
	 * @param settings {requestId, executionId(실행 화면만), onLayout(active), onStage(단계), onApplied(): 문서가 바뀐 뒤,
	 *                  onOpinion(decision, text, stepId): 의견 칸에 붙이기(false를 돌려주면 알림을 화면이 한다), opinionLabel·opinionHelp: 의견 초안의 단추 이름과 안내,
 *                  onQuestion(글): 질문 칸에 넣기, noCheck: 있으면 점검 단추 대신 이 안내를 보이고 묻고 답하기만 한다, reviewRun: 검토용 분석의 도우미(이름과 안내가 다르다),
	 *                  closedReason(): 물어볼 수 없을 때 보일 이유(없으면 기본 문구)}
	 */
	function init(target, settings) {
		var same = options && options.requestId === settings.requestId && options.executionId === settings.executionId;
		clearTimeout(timer);
		box = target;
		options = settings;
		shown = null;
		if (!same) {
			view = null;
			draft = "";
			sending = false;
			pastOpen = false;
			openTurns = {};
			seen = null;
			arrived = null;
			Sm.fill(box, []);   // 다른 요청의 대화가 잠깐 보이지 않게
		}
	}

	/** 실행 화면이 refresh() 앞에 알려 준다. time: 지금 승인에 도착한 때(없으면 null) */
	function arrivedAt(time) {
		options.arrivalKnown = true;
		if (time !== arrived) {
			arrived = time;
			shown = null;
		}
	}

	function path(suffix) {
		var run = options.executionId ? "/runs/" + encodeURIComponent(options.executionId) : "";
		return Sm.requestPath(options.requestId, run + "/assist" + (suffix || ""));
	}

	/** 서버를 부르고, 그사이 다른 요청으로 옮겼으면 답을 버린다 */
	function call(method, suffix, body) {
		var asked = options;
		return Sm.api(method, path(suffix), body).then(function (result) {
			return asked === options ? result : null;
		});
	}

	/** 서버에서 다시 읽는다 */
	function refresh() {
		clearTimeout(timer);
		return call("GET").then(show).catch(function (error) {
			view = null;
			shown = null;
			notify();
			Sm.fill(box, el("div", { "class": "ai-panel sm-assist", text: "도우미 대화를 읽지 못했습니다: " + error.message }));
			setActive(false);
		});
	}

	/** 화면이 반영하지 않은 수정 제안을 그릴 수 있게 지금 상태를 알린다 */
	function notify() {
		if (options.onView) {
			options.onView(view ? { active: view.active, stage: view.stage, canTalk: view.canTalk, codeCheck: !!view.codeCheck, busy: !!view.busy || sending, openOpinion: view.openOpinion || null,
				messages: (view.messages || []).filter(isNow) } : null);
		}
	}

	function show(next) {
		if (!next) {
			return;
		}
		var text = JSON.stringify(next);
		if (text !== shown) {
			shown = text;
			if (wasBusy && !next.busy) {
				var last = (next.messages || []).slice(-1)[0] || {};
				Sm.toast(last.kind === "briefing" ? "점검을 마쳤습니다. 결과를 확인해 주세요." : "도우미가 답을 마쳤습니다. 오른쪽 도우미 칸에서 확인해 주세요.");
			}
			view = next;
			// 실행 화면이 도착 시각을 알려 주지 않으면(현업요청 검토 화면) 서버가 아는 값을 쓴다
			if (!options.arrivalKnown && next.arrivedAt !== undefined) {
				arrived = next.arrivedAt || null;
			}
			redraw();
			notify();
		}
		wasBusy = !!next.busy;
		clearTimeout(timer);
		if (view.busy) {
			timer = setTimeout(refresh, POLL_MILLIS);
		}
	}

	/** 도우미를 쓸 수 있을 때만 화면이 자리를 내어 준다(실행 화면은 승인 패널과 나란히) */
	function setActive(active) {
		if (options.onLayout) {
			options.onLayout(active);
		}
	}

	/** 새 말이 생겼으면 지금 대화로 옮기고, 그대로면(제안 반영 등) 보던 자리를 둔다 */
	function redraw() {
		var before = box.querySelector(".sm-assist-log");
		var top = before ? before.scrollTop : 0;
		render();
		var log = box.querySelector(".sm-assist-log");
		var messages = view.messages || [];
		var end = [view.stage, messages.length, messages.length ? messages[messages.length - 1].messageId : "", view.busy || sending].join("|");
		if (log) {
			if (end !== seen || !top) {
				Helper.follow(log);
			} else {
				log.scrollTop = top;
			}
		}
		seen = end;
	}

	/** 단계의 이름과 안내. 검토용 분석이면 그에 맞는 이름을 쓴다 */
	function stageOf(stage) {
		return (options && options.reviewRun && REVIEW_STAGES[stage]) || STAGES[stage];
	}

	function stageName(stage) {
		return (stageOf(stage) || [stage])[0];
	}

	function render() {
		setActive(view.active);
		if (options.onStage) {
			options.onStage(view.active ? view.stage : null);
		}
		input = null;
		var messages = view.messages || [];
		if (!view.active) {
			var reason = options.closedReason ? options.closedReason() : null;
			var past = messages.length ? el("details", { "class": "sm-assist-past" }, [
				el("summary", { text: "도우미와 나눈 지난 대화 " + Helper.turnCount(messages) + "건" }),
				el("div", { "class": "sm-assist-log sm-assist-log-past" }, talkNodes(messages, false))]) : null;
			Sm.fill(box, el("div", { "class": "ai-panel sm-assist sm-assist-closed" }, [
				Helper.head(null, "담당자의 결정을 기다리는 단계에서 문서를 점검하고 궁금한 것에 답해 드립니다.", null, null),
				el("div", { "class": "sm-note", text: "지금은 물어볼 수 없습니다. " + (reason || "이 단계에서는 도우미를 쓰지 않습니다.") }),
				past]));
			return;
		}
		var stage = stageOf(view.stage) || OTHER;
		var waiting = view.busy || sending;
		var earlier = messages.filter(function (message) { return !isNow(message); });
		var now = messages.filter(isNow);
		// 점검처럼 내 말 없이 답을 기다릴 때는 앞의 답도 지난 것이라 접는다
		var answered = now.length > 0 && now[now.length - 1].role !== "user";
		var log = el("div", { "class": "sm-assist-log", "aria-live": "polite" }, [pastNode(earlier)].concat(talkNodes(now, waiting && answered)));
		if (waiting) {
			log.appendChild(Helper.waiting(view.codeCheck && (!now.length || answered) ? CODE_CHECK.waiting : "문서와 시스템을 확인하고 있습니다. 몇십 초에서 몇 분 걸립니다."));
		} else if (!now.length) {
			log.appendChild(el("p", { "class": "sm-muted", text: view.canTalk && options.noCheck ? "아래에 궁금한 것을 물어보세요."
				: view.canTalk
				? "부탁하실 때만 움직입니다. 아래에 궁금한 것을 물어보시거나, 전체를 한 번에 살펴보려면 위의 [" + stage[2] + "] 단추를 눌러 주세요."
				: "아직 나눈 대화가 없습니다." }));
		}
		var parts = [Helper.head(stage[0], stage[1], null, stage[4])];
		if (options.note) {
			parts.push(el("p", { "class": "sm-when", text: options.note }));
		}
		if (view.canTalk && options.noCheck) {
			parts.push(el("div", { "class": "sm-note", text: options.noCheck }));
		} else if (view.canTalk) {
			// 점검 요청은 안 해도 결정할 수 있는 '선택'이라 흰 바탕 단추로 두고, 걸리는 시간과 쓸 때를 단추 아래에 적는다.
			// 화면이 먼저 할 일을 알려 주면(options.first) 그 안내를 단추 앞에 둔다
			var check = button(waiting ? "도우미가 확인하는 중…" : stage[2], recheck, "optional", waiting);
			check.className += " sm-check-btn";
			if (options.first) {
				parts.push(el("div", { "class": "sm-note", text: options.first }));
			}
			parts.push(check);
			parts.push(el("p", { "class": "sm-muted sm-check-help", text: view.codeCheck ? CODE_CHECK.help : "결정하기 전에 한 번 권합니다. 보통 1~5분 걸립니다. 지적이 없어도 통과한 것은 아니니, 왼쪽에 적힌 것은 직접 확인해 주세요." }));
		}
		parts.push(statsNode(now));
		parts.push(log);
		if (view.canTalk) {
			var last = now[now.length - 1];
			var followups = last && last.role !== "user" ? (last.detail || {}).followups : null;
			var picker = followups ? Helper.picks("이어서 물어보기", followups, function () { return input; }, function () { return draft; }, function (text) { draft = text; }, waiting) : null;
			var composer = Helper.composer({ value: draft, waiting: waiting,
				placeholder: "궁금한 것을 편하게 적어 주세요.",
				onInput: function (text) {
					draft = text;
					if (picker) {
						picker.sync();
					}
				},
				onSend: talk,
				above: [picker ? picker.node
					: now.length ? null : Helper.examples("이렇게 물어보세요", stage[3], fillInput, waiting)] });
			input = composer.area;
			parts.push(composer.node);
		} else {
			parts.push(el("p", { "class": "sm-muted", text: "이 단계의 담당자만 도우미에게 물어볼 수 있습니다." }));
		}
		Sm.fill(box, el("div", { "class": "ai-panel sm-assist" }, parts));
	}

	/** 이 단계에서 도우미가 짚은 것(수정 제안)과 반영한 것의 수 */
	function statsNode(now) {
		var proposed = 0;
		var applied = 0;
		now.forEach(function (message) {
			((message.detail || {}).proposals || []).forEach(function (proposal) {
				proposed++;
				if (proposal.state === "applied") {
					applied++;
				}
			});
		});
		if (!proposed) {
			return null;
		}
		return el("div", { "class": "sm-assist-stats" }, [
			el("span", { text: "이 단계에서 도우미가 짚은 것 " }), el("b", { text: String(proposed) }), el("span", { text: "건 · 반영 " }),
			el("b", { text: String(applied) }), el("span", { text: "건" })]);
	}

	/**
	 * 화면의 [도우미에게 묻기]가 부릅니다. 입력칸에 글을 채우고 잠깐 눈에 띄게 합니다. 보내지는 않습니다.
	 * 지금 물어볼 수 없으면 false를 돌려줍니다.
	 */
	function ask(text) {
		if (!view || !view.active || !view.canTalk || !input || view.busy || sending) {
			Sm.toast(view && view.busy ? "도우미가 답을 만드는 중입니다. 답이 온 뒤에 물어봐 주세요." : "지금은 도우미에게 물어볼 수 없습니다.");
			return false;
		}
		fillInput(text);
		input.classList.add("sm-flash-input");
		input.scrollIntoView({ behavior: "smooth", block: "center" });
		setTimeout(function () {
			if (input) {
				input.classList.remove("sm-flash-input");
			}
		}, 1600);
		return true;
	}

	/** 지금 단계에서 나눈 말인지. 검토 화면의 말은 실행 없이 저장된다 */
	function isNow(message) {
		if (message.stage !== view.stage) {
			return false;
		}
		if (!options.executionId) {
			return !message.executionId;
		}
		return message.executionId === options.executionId && message.stepId === view.stepId
			&& (!arrived || new Date(message.createdAt) >= new Date(arrived));
	}

	/** 접어 둔 이전 대화. 없으면 null */
	function pastNode(messages) {
		if (!messages.length) {
			return null;
		}
		var node = el("details", { "class": "sm-assist-earlier", open: pastOpen },
			[el("summary", { text: "이전 대화 " + Helper.turnCount(messages) + "건" })].concat(talkNodes(messages, true)));
		node.ontoggle = function () { pastOpen = node.open; };
		return node;
	}

	function fillInput(text) {
		draft = text;
		if (input) {
			input.value = text;
			input.focus();
		}
	}

	function talk(text) {
		if (!text.trim() || view.busy || sending) {
			return;
		}
		sending = true;
		draft = text;
		redraw();
		call("POST", "", { message: text }).then(function (next) {
			if (!next) {
				return;
			}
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
		Sm.confirmBox("도우미 점검", view.codeCheck ? CODE_CHECK.ask : ["지금 단계를 도우미가 처음부터 살펴, 확인한 것과 걸리는 점을 알려 드립니다.",
			"보통 1~5분 걸립니다. 그동안 다른 일을 하셔도 되고, 끝나면 알려 드립니다."], "점검 시작").then(function (ok) {
			if (!ok) {
				return;
			}
			call("POST", "", { recheck: true }).then(show).catch(function (error) {
				Sm.fail(error);
				refresh();
			});
		});
	}

	/** 확인 창 없이 점검을 시작한다. 화면의 [점검하기]와 고친 뒤의 재점검이 부른다 */
	function check() {
		return call("POST", "", { recheck: true }).then(show).catch(function (error) {
			Sm.fail(error);
			refresh();
		});
	}

	/* ============================== 대화 목록 ============================== */

	function talkNodes(messages, foldAll) {
		return Helper.conversation(messages, { open: openTurns, node: messageNode, foldAll: foldAll, divider: stageDivider, badge: openBadge });
	}

	/** 단계가 바뀌는 자리에 단계 이름을 둔다 */
	function stageDivider(first, previous) {
		return !previous || previous.stage !== first.stage ? el("div", { "class": "sm-assist-stage", text: stageName(first.stage) }) : null;
	}

	/** 접힌 답에 아직 반영하지 않은 수정 제안이 있으면 접은 줄에 알린다 */
	function openBadge(turn) {
		var count = 0;
		turn.messages.forEach(function (message) {
			((message.detail || {}).proposals || []).forEach(function (proposal) {
				if (proposal.state === "open" && current(message)) {
					count++;
				}
			});
		});
		return count ? el("span", { "class": "sm-tag sm-tag-warn", text: "반영 대기 " + count }) : null;
	}

	/* ============================== 말 하나 ============================== */

	function messageNode(message) {
		var nodes = [];
		if (message.role === "user") {
			nodes.push(Helper.mine(message.body, (message.authorName || message.authorId || "") + " · " + Sm.time(message.createdAt)));
			return el("div", {}, nodes);
		}
		var detail = message.detail || {};
		var bubble = el("div", { "class": "sm-assist-answer" + (message.kind === "failed" ? " sm-warn" : "") }, [
			el("div", { "class": "sm-between sm-assist-meta" }, [
				el("span", { "class": "sm-muted", text: (message.kind === "briefing" ? "도우미 점검 결과" : "도우미") + " · " + Sm.time(message.createdAt) }),
				message.kind === "failed" ? null : Helper.copyButton(message.body)]),
			issuesNode(detail, isNow(message)),
			Sm.markdown(message.body)]);
		(detail.proposals || []).forEach(function (proposal, at) {
			bubble.appendChild(proposalNode(message, proposal, at));
		});
		if (detail.opinion && detail.opinion.text) {
			bubble.appendChild(opinionNode(detail.opinion, isNow(message)));
		}
		if (detail.question) {
			bubble.appendChild(questionNode(detail.question));
		}
		var evidence = detail.evidence || [];
		if (evidence.length) {
			bubble.appendChild(el("details", { "class": "sm-assist-evidence" }, [el("summary", { text: "어디를 보고 답했는지 (" + evidence.length + "곳)" }),
				el("ul", {}, evidence.map(function (one) {
					return el("li", {}, [el("code", { text: one.where || "" }), " ", one.note || ""]);
				}))]));
		}
		nodes.push(bubble);
		return el("div", {}, nodes);
	}

	/** 점검이 짚은, 승인하기 전에 고치거나 정할 것. 답의 말투와 상관없이 맨 위에 보입니다. 없으면 null */
	function issuesNode(detail, now) {
		var issues = detail.issues;
		if (!issues || !issues.length) {
			return null;
		}
		// 아래에 의견 초안이 있으면 같은 내용이 거기에 모여 있으므로 항목마다 단추를 두지 않는다
		var usable = now && view.active && view.canTalk && options.onOpinion && !(detail.opinion && detail.opinion.text);
		return el("div", { "class": "sm-assist-issues" }, [
			el("strong", { text: "승인하기 전에 고치거나 정할 것 " + issues.length + "건" }),
			el("ol", {}, issues.map(function (one) {
				return el("li", {}, [el("div", { text: one.title }), one.fix ? el("div", { "class": "sm-muted", text: one.fix }) : null,
					one.decision ? el("div", { "class": "sm-muted", text: "→ [" + one.decision + "]으로 보내 주세요" }) : null,
					// 문서 수정 제안도, 사람이 고를 두 길도 아닌 것만. 권하는 결정이 없으면 무엇을 보낼지 정해지지 않은 것이다
					usable && one.decision && one.fix && !(one.proposals || []).length ? button("의견에 넣기", function () {
						if (options.onOpinion(one.decision, "- " + one.fix, view.stepId) !== false) {
							Sm.toast("의견 칸에 넣었습니다. 내용을 확인하고 [결정 보내기]를 눌러 주세요.");
						}
					}, "link") : null]);
			}))]);
	}

	/** 지금 기다리는 승인에서 낸 제안인지. 지난 단계의 제안은 보기만 한다 */
	function current(message) {
		return view.active && view.canTalk && !!options.executionId && isNow(message);
	}

	/** 초안 상자: 제목, 오른쪽 단추, 무엇을 하면 되는지 한 줄, 내용 */
	function draftBox(title, action, help, body) {
		return el("div", { "class": "sm-assist-opinion" }, [
			el("div", { "class": "sm-between" }, [el("b", { text: title }), action]),
			help ? el("p", { "class": "sm-muted sm-assist-help", text: help }) : null,
			el("div", { "class": "sm-pre" }, body)]);
	}

	function proposalNode(message, proposal, at) {
		var state = proposal.state;
		var open = state === "open" && current(message);
		var tag = state === "applied" ? el("span", { "class": "sm-tag sm-tag-ok", text: "반영함" })
			: state === "ignored" ? el("span", { "class": "sm-tag sm-tag-off", text: "무시함" })
			: el("span", { "class": "sm-tag sm-tag-warn", text: "수정 제안" });
		var node = el("div", { "class": "sm-assist-proposal" }, [
			el("div", { "class": "sm-between" }, [el("b", { text: proposal.label || proposal.document }), tag]),
			proposal.reason ? el("p", { "class": "sm-assist-reason", text: proposal.reason }) : null,
			el("div", { "class": "sm-assist-diff" }, [
				el("div", { "class": "sm-assist-before" }, [el("span", { text: "지금" }), el("pre", { text: proposal.before || "" })]),
				el("div", { "class": "sm-assist-after" }, [el("span", { text: "바꾼 뒤" }), el("pre", { text: proposal.after || "" })])])]);
		if (open) {
			node.appendChild(el("p", { "class": "sm-muted sm-assist-help", text: "[반영]을 누르면 문서가 바로 바뀝니다. 필요 없으면 [무시]를 눌러 주세요." }));
			node.appendChild(el("div", { "class": "sm-actions" }, [
				button("무시", function () { decide(message, at, "ignore"); }, "plain"),
				button("반영", function () {
					Sm.confirmBox("문서에 반영", [(proposal.label || proposal.document) + " 문서를 '바꾼 뒤' 내용으로 고칩니다."], "반영").then(function (ok) {
						if (ok) {
							decide(message, at, "apply");
						}
					});
				})]));
		}
		return node;
	}

	function decide(message, at, action) {
		call("POST", "/proposal", { messageId: message.messageId, index: at, action: action }).then(function (next) {
			if (!next) {
				return;
			}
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

	function opinionNode(opinion, now) {
		// 현업요청 검토 화면에는 지난 점검도 함께 보이므로, 아직 반영하지 않은 의견(openOpinion)에만 단추를 둔다
		var usable = now && view.active && view.canTalk && options.onOpinion
			&& (options.executionId || !!view.openOpinion && view.openOpinion.text === opinion.text);
		var action = usable ? button(options.opinionLabel || "의견에 넣기", function () {
			// 화면이 직접 알릴 때(다른 화면으로 옮겨 가는 등)는 false를 돌려준다
			if (options.onOpinion(opinion.decision, opinion.text, view.stepId) !== false) {
				Sm.toast("의견 칸에 넣었습니다. 내용을 확인하고 [결정 보내기]를 눌러 주세요.");
			}
		}) : Helper.copyButton(opinion.text);
		return draftBox("의견 초안" + (opinion.decision ? " · 권하는 결정: " + opinion.decision : ""), action,
			usable ? options.opinionHelp || "[의견에 넣기]를 누르면 승인 의견 칸에 옮겨집니다. 고쳐서 보낼 수 있습니다." : null, opinion.text);
	}

	function questionNode(question) {
		var action = view.active && view.canTalk && options.onQuestion ? button("질문 칸에 넣기", function () {
			options.onQuestion(question);
		}) : Helper.copyButton(question, "복사했습니다. 현업요청 검토 화면의 질문 칸에 붙여 넣어 주세요.");
		return draftBox("현업에게 보낼 질문 초안", action,
			options.onQuestion ? "[질문 칸에 넣기]를 누른 뒤 확인하고 [질문 보내기]를 눌러 주세요." : "현업요청 검토 화면의 질문 칸에 붙여 넣어 보내 주세요.", question);
	}

	return { init: init, arrivedAt: arrivedAt, refresh: refresh, ask: ask, check: check, recheck: recheck };
})();
