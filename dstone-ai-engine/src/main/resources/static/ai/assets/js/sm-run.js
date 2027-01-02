/**
 * SM 요청에 딸린 실행 한 건의 화면(ai/sm/run.html?from=design&requestId=…&executionId=…)입니다.
 * 설계자·개발자가 [지금 할 일 → 문서 → 결과 받기 → 진행 경과] 순서로 봅니다. 관리자용 실행 상세와는 따로 만듭니다.
 *
 * 결정 필요 사항: 문서의 '결정 필요 사항' 절을 모아 항목마다 답하게 하고, 답을 의견 앞에 "==>> 답" 모양으로 붙여 보냅니다
 * (Agent가 이 모양의 답을 확정으로 반영합니다. Skill handling-instructions). 이 승인에서 확인할 문서(서버 설정
 * dstone.ai.sm.decision-documents-*)의 항목을 펼치고, 다른 문서에 남은 항목은 접어 둡니다. 설정이 없는 승인은 가장 최근에 쓴 문서를 펼칩니다.
 * 이번 실행의 앞선 결정에서 이미 답한 항목은 답과 함께 접어 둡니다.
 *
 * 문서 보기·고치기는 workflow-doc-viewer.js, 개발 결과 받기는 workflow-deliverable.js, 설계 도우미 대화는 sm-assist.js를 같이 씁니다.
 * 도우미가 붙는 승인(요구 명세 승인, 설계 승인)에서는 승인 패널과 도우미 창을 나란히 놓습니다.
 * 할 수 있는 일은 서버(SmAccessPolicy)가 정하며, 화면은 담당이 아닌 단계의 입력을 숨길 뿐입니다.
 */
document.addEventListener("DOMContentLoaded", function () {

	var Sm = DstoneSm;
	var el = Sm.el;
	var button = Sm.button;

	var PAGES = { ops: "/ai/sm/ops-review.html", design: "/ai/sm/ops-design.html", dev: "/ai/sm/dev.html" };
	var ROLES = { ARCHITECT: "설계자", DEVELOPER: "개발자" };
	var RUN_STATUS = { QUEUED: "대기 중", RUNNING: "실행 중", WAITING_APPROVAL: "결정 대기", PAUSED: "일시정지", DONE: "완료", FAILED: "실패", CANCELLED: "종료" };
	/** 승인 단계(도우미의 stage)마다 이 승인에서 볼 것 */
	var STAGE_TIPS = {
		spec: "요청서에 없던 것이 뜻과 맞는지, 빠진 규칙이 없는지 봐 주세요.",
		design: "개발 전에 고를 것이 맞는지, 파일마다 할 일에 빠진 것이 없는지 봐 주세요. 코드는 개발이 끝난 뒤에 볼 수 있습니다."
	};
	/** 결정을 보내면 흐름이 어떻게 가는지(엔진의 routeOutcomes.kind) */
	var OUTCOME = {
		FORWARD: ["다음 단계로", "sm-out-go"],
		LOOP: ["AI가 다시 작업한 뒤 이 결정으로 돌아옵니다", "sm-out-loop"],
		BACK: ["앞 단계로 되돌아갑니다", "sm-out-back"],
		END: ["작업을 마칩니다", "sm-out-go"],
		FAIL: ["여기서 중지합니다", "sm-out-stop"],
		STOP: ["여기서 종료합니다", "sm-out-stop"]
	};
	/** 개발 단계의 결정. sm-workflow의 아이템 확인과 확인하고 완료가 쓰는 이름과 같아야 합니다. 이름이 다르면 특별한 표시 없이 보통 결정 카드로 보입니다 */
	var OK_HEAD = "[확인] 직접 해 보니 된 것 - 그대로 둘 것";
	var ITEM_OK_ROUTE = "확인됨, 다음으로";
	var ITEM_FIX_ROUTE = "안 된 것 고치기";
	var OWN_FIX_ROUTE = "직접 고쳤음, 다시 확인";
	var FINISH_ROUTE = "승인(완료)";
	/** 설계 승인을 알아보는 결정. 이 결정이 있으면 파일마다 할 일과 확인할 순서를 보입니다 */
	var DEVELOP_EACH_ROUTE = "승인(개발진행, 아이템별 확인)";
	var KEEP_DESIGN_ROUTE = "지금 설계대로 계속";
	/** 아이템 확인의 안내 이름. 따로 그리거나 접어 두는 것만 적습니다. 여기 없는 이름은 모두 경고로 보입니다 */
	var ITEM_NOTE = "이번 아이템";
	var PROGRESS_NOTE = "진행";
	var ORDER_NOTE = "확인 목록";
	var SEEN_ORDER = "전에 확인했지만 이번에 고친 파일을 쓰는 것";
	var AGAIN_NOTE = "앞에서 확인한 것 가운데 다시 볼 것";
	var FINAL_ORDER = "이어서 확인할 것(요청서의 완료 조건)";
	var CHANGED_NOTE = "함께 달라진 동작";
	var TRACE_NOTE = "코드를 따라가 본 결과(실행해 본 것은 아닙니다)";
	/** 고칠 문제가 아니라 맞는지 보는 목록. 맞으면 아무것도 하지 않고, 다른 줄만 어떻게 바꿀지 적습니다 */
	var GUESS_NOTE = "요청서에 없어 AI가 채운 행동과 질문";
	/** AI가 점검해 이미 문서에 넣은 것. 할 일이 없어 접어 둡니다 */
	var CHECKED_NOTE = "AI가 점검해 찾은 것과 반영한 답";
	/** [다르게 적기]가 의견에 넣는 글의 끝. 뒤에 아무것도 적지 않으면 보내지 않습니다 */
	var CHANGE_TO = "이렇게 바꿔 주세요:";
	var LATER_MARK = "[다음 단계]";   // AI가 뒤 단계로 넘긴 의견의 머리말(Skill handling-instructions)
	var FOLDED_NOTES = [TRACE_NOTE, "이번에 바뀐 파일", "개발하며 고친 것", "화면 빌드"];
	/** 같은 아이템을 이만큼 고쳐도 안 끝나면 다른 길을 권합니다 */
	var REPEAT_LIMIT = 2;
	var DECISION_HEADING = /^(#{1,6})\s+.*결정\s*필요/;
	/** 본 실행에서 답하지 않고 보낸 결정 필요 사항에 남기는 답. 다음 승인에서는 답한 항목으로 보인다 */
	var DEFAULT_ANSWER = "(답하지 않음) 문서에 적힌 기본안(임시안)대로 진행합니다.";
	/** 덧붙인 말 없이 기본안대로 하겠다는 답 */
	var DEFAULT_ONLY = /^(?:\(답하지 않음\)\s*)?(?:문서에 적힌\s*)?(?:기본안(?:\(임시안\))?|임시안)\s*대로(?:\s*(?:합니다|진행합니다|해 ?주세요))?\.?$/;
	/** 이번에는 정하지 않겠다는 답. 개발 전에 고를 것에는 답한 것으로 치지 않는다 */
	var LEFT_OPEN = /^이번에는 정하지 않습니다\.(?:\s*결정 필요 사항에 남겨 주세요\.)?$/;
	var STOP_RECEIVERS = ["종료(STOP)", "실패로 끝냄"];
	var POLL_MILLIS = 3000;

	var params = new URLSearchParams(location.search);
	var requestId = params.get("requestId") || "";
	var executionId = params.get("executionId") || "";
	var page = PAGES.hasOwnProperty(params.get("from")) ? PAGES[params.get("from")] : PAGES.design;
	var listUrl = page + "?id=" + encodeURIComponent(requestId);
	var executionUrl = DstoneAi.executionUrl(executionId);

	var app = document.getElementById("sm-app");
	var headBox = el("div", {});
	var tipBox = el("div", {});
	var todoBox = el("div", {});
	var assistBox = el("div", {});
	// 도우미는 어느 상태에서나 오른쪽 같은 자리에 둔다(물어볼 수 없을 때는 이유를 보인다)
	var assistSide = el("div", { "class": "sm-run-side" }, [assistBox]);
	var splitBox = el("div", { "class": "sm-run-split" }, [todoBox, assistSide]);
	var docsBox = el("div", {});
	var deliverableSlot = el("div", {});   // '개발 결과 받기'의 평소 자리. 직접 확인하는 결정에서는 확인하기 안으로 옮긴다
	var deliverableBox = null;
	var historyBox = el("div", {});

	var request, run, session, detail, files;
	var stepNames = {};
	var ledgerDefaults = {};       // 결정 목록의 기본안 {D-01: 글}
	var decidedEarlier = [];       // 앞선 실행에서 사람이 정한 것. 요구 명세 승인에서 보인다
	var keyDecisions = [];         // 결정 가운데 설계자가 개발 전에 고를 것의 ID
	var itemBasis = {};            // 항목이 가리키는 행동의 근거 {B-08: 추정} ([해당 없음]이 바로 뺄 수 있는지 가림)
	var removableBasis = [];       // 설계자가 [해당 없음]으로 바로 뺄 수 있는 근거
	var decisions = null;          // {primary: [이번에 확인할 문서의 항목 묶음], others: [묶음]} / null이면 읽는 중
	var deletions = [];            // 지금 승인의 개발 결과가 지우겠다는 파일 경로
	var decisionDocuments = {};    // 승인 step id → 이번에 확인할 문서 이름
	var hiddenDocuments = [];      // 문서 목록에서 감출 파일 이름
	var adminOnlyDecisions = {};   // 승인 step id → 이 사람에게는 보이지 않는 결정(관리자에게는 비어 있다)
	var fixGuide = {};             // 고치는 결정 안내 {chain, ends, decisions}
	var rerunNotices = [];         // 앞 단계를 다시 돌리면 풀리는 경고 [{state, step, button, guide}]
	var timer = null;
	// checks: 직접 확인한 결과 {확인할 순서: {ok, text}}, rules: 규칙의 근거를 다르게 적은 것 {행동 ID: 글}, rulesSeen: 규칙 표를 읽고 [확인했음]을 눌렀는지
	// folds: 접어 둔 블록과 목록 {이름: 접었는지}
	var input = { choice: null, comment: "", answers: {}, checks: {}, rules: {}, rulesSeen: false, folds: {} };
	var docsClosed = true;         // 아래 '문서' 칸을 접어 두었는지
	var folds = {};                // 지금 그려진 접는 블록 {이름: {set, say}}
	var assistView = null;         // 도우미의 지금 상태 {active, stage, canTalk, busy, messages: 이번 승인의 대화}
	var choiceApi = null;          // 그려 둔 결정 영역의 손잡이 {submit}

	// 왼쪽 메뉴에서 온 화면을 고른 것으로 보이게 한다
	document.body.setAttribute("data-menu", page);

	Promise.all([Sm.api("GET", Sm.requestPath(requestId)), DstoneConsole.session()]).then(function (results) {
		request = results[0].request;
		session = results[1];
		run = (results[0].runs || []).filter(function (one) { return one.executionId === executionId; })[0];
		if (!run) {
			throw new Error("이 요청의 실행이 아닙니다.");
		}
		DstoneAiDocViewer.init({ onSaved: function () { loadFiles(); } });
		DstoneSmAssist.init(assistBox, {
			requestId: requestId,
			executionId: executionId,
			reviewRun: run.runType === "REVIEW",
			closedReason: closedReason,
			note: run.runType === "REVIEW" ? "이 검토용 분석에서는 승인하지 않고 문서만 고칩니다. 고친 내용은 설계에 이어집니다." : "",
			onStage: showTip,
			onApplied: function () { loadFiles(); },
			onOpinion: useOpinion,
			onView: function (view) {
				assistView = view;
				if (detail && detail.status === "WAITING_APPROVAL") {
					renderTodo();
				}
			}
		});
		var deliverable = document.getElementById("wa-deliverable");
		var guide = Sm.guide("run", ["꼭 할 일은 둘입니다. '확인하기'에 나온 문서나 개발 결과를 확인하고, 결정 하나를 골라 [결정 보내기]를 누릅니다.",
				"설계 승인에 '개발 전에 고를 것'이 보이면 그것도 모두 답해야 개발을 시작할 수 있습니다.",
				"결정하기 전에 오른쪽 도우미에게 한 번 점검을 맡기세요. 도우미는 고칠 곳을 찾을 뿐이고, 찾지 못했다고 통과한 것은 아닙니다. 넘어갈지는 담당자가 정합니다.",
				"그 밖의 결정 필요 사항에 답하기와 문서에 반영은 선택입니다. 답하지 않은 항목은 문서에 적힌 기본안대로 정해지고, 기본안이 없는 항목은 다음 단계에서 AI가 정합니다.",
				"모르는 것은 오른쪽 도우미에게 물어보세요."], "'선택' 표시가 붙은 기능은 필요할 때만 쓰시면 됩니다. 도우미는 담당자의 결정을 기다리는 단계에서 물어볼 수 있습니다.");
			deliverableBox = deliverable;
			Sm.fill(deliverableSlot, deliverable);
			Sm.fill(app, [headBox, guide, splitBox, docsBox, deliverableSlot, historyBox]);
		return load();
	}).catch(function (error) {
		Sm.fill(app, el("div", { "class": "ai-panel" }, [el("p", { text: error.message }), el("a", { "class": "cs-btn", href: page, text: "목록으로" })]));
	});

	/** 도우미에게 물어볼 수 없을 때 보일 이유 */
	function closedReason() {
		if (!detail) {
			return null;
		}
		if (isActive()) {
			return "AI가 작업하고 있습니다. 결정이 필요한 단계가 오면 물어볼 수 있습니다.";
		}
		if (detail.status === "WAITING_APPROVAL") {
			var blocked = detail.pendingApproval ? waitingFor(detail.pendingApproval.approverRole) : null;
			return blocked || "이 결정 단계에서는 도우미를 쓰지 않습니다.";
		}
		if (detail.status === "DONE") {
			return "작업이 끝났습니다.";
		}
		return "작업이 멈춰 있습니다.";
	}

	/** 지금 승인에서 볼 것 한 줄. '확인하기' 블록 설명 아래에 놓인다(approvalPanel) */
	function showTip(stage) {
		Sm.fill(tipBox, STAGE_TIPS[stage] ? el("p", { "class": "sm-muted sm-step-tip", text: "이번 결정에서 볼 것: " + STAGE_TIPS[stage] }) : []);
	}

	/* ============================== 읽기 ============================== */

	function load() {
		clearTimeout(timer);
		// 단계가 바뀌면 할 수 있는 사람도 바뀌므로 요청 정보를 함께 다시 읽는다
		return Promise.all([Sm.api("GET", executionUrl), Sm.api("GET", Sm.requestPath(requestId))]).then(function (results) {
			detail = results[0];
			request = results[1].request;
			decisionDocuments = results[1].decisionDocuments || {};
			hiddenDocuments = results[1].hiddenDocuments || [];
			adminOnlyDecisions = results[1].adminOnlyDecisions || {};
			fixGuide = results[1].fixGuide || {};
			rerunNotices = results[1].rerunNotices || [];
			run = (results[1].runs || []).filter(function (one) { return one.executionId === executionId; })[0] || run;
			var names = stepNames[detail.workflowId] ? Promise.resolve() : Sm.api("GET", "/api/ai/workflow/" + encodeURIComponent(detail.workflowId) + "/steps")
				.then(function (overview) {
					var map = {};
					(overview.steps || []).forEach(function addStep(step) { map[step.id] = String(step.name || step.id).replace(/^\d+(-\d+)*-/, ""); });
					stepNames[detail.workflowId] = map;
				}).catch(function () { stepNames[detail.workflowId] = {}; });
			return names.then(function () {
				restoreInput();
				renderHead();
				decisions = null;
				renderTodo();
				renderHistory();
				DstoneAiDeliverable.show(detail, { onUploaded: useOwnFix });
				// 승인을 기다릴 때의 마지막 이력이 곧 이 승인에 도착한 때다
				var rows = detail.history || [];
				DstoneSmAssist.arrivedAt(detail.pendingApproval && rows.length ? rows[rows.length - 1].executedAt : null);
				DstoneSmAssist.refresh();
				loadDeletions();
				schedule();
				return loadFiles().then(takeOpinion);
			});
		});
	}

	/** 개발 결과가 지우겠다는 파일. 반영하면 없어지므로 결정하기 전에 보인다 */
	function loadDeletions() {
		deletions = [];
		if (!detail.pendingApproval) {
			return;
		}
		var asked = detail;
		Sm.api("GET", executionUrl + "/deliverable").then(function (result) {
			if (asked === detail && result && result.available && (result.deletes || []).length) {
				deletions = result.deletes.map(function (one) { return one.path; });
				renderTodo();
			}
		}).catch(function () { });   // 읽지 못한 이유는 아래 '개발 결과 받기'가 보여 준다
	}

	function isActive() {
		return detail.status === "RUNNING" || detail.status === "QUEUED";
	}

	/** 실행 중에는 바뀐 것이 있을 때만 다시 읽는다(입력하던 글을 지우지 않게) */
	function schedule() {
		clearTimeout(timer);
		if (!isActive()) {
			return;
		}
		timer = setTimeout(function () {
			Sm.api("GET", executionUrl).then(function (latest) {
				if (latest.updatedAt === detail.updatedAt && latest.status === detail.status && latest.pauseRequested === detail.pauseRequested) {
					schedule();
					return;
				}
				return load();
			}).catch(schedule);
		}, POLL_MILLIS);
	}

	function loadFiles() {
		return Sm.api("GET", executionUrl + "/files").then(function (result) {
			files = documentsOf(result);
			renderDocs();
			return loadDecisions();
		}).catch(function (error) {
			files = [];
			decisions = { primary: [], others: [] };
			Sm.fill(docsBox, el("div", { "class": "ai-panel", text: "문서를 읽지 못했습니다: " + error.message }));
			renderTodo();
		});
	}

	/** md 문서만, 같은 이름은 가장 최근 것만 */
	function documentsOf(result) {
		var latest = {};
		(result.files || []).forEach(function (file) {
			if (file.exists && file.extension === "md" && hiddenDocuments.indexOf(file.name) < 0 && (!latest[file.name] || latest[file.name].lastModified < file.lastModified)) {
				latest[file.name] = file;
			}
		});
		return Object.keys(latest).sort().map(function (name) { return latest[name]; });
	}

	function loadDecisions() {
		var pending = detail.pendingApproval;
		var wanted = pending ? decisionDocuments[String(pending.stepId).replace(/\[.*$/, "")] || [] : [];
		var read = files.filter(function (file) { return file.written || wanted.indexOf(file.name) >= 0; });
		// 결정 목록의 기본안. 읽지 못하면 글에서 알아봅니다
		var defaults = Sm.api("GET", Sm.requestPath(requestId) + "/runs/" + encodeURIComponent(executionId) + "/decisions")
			.then(function (result) {
				ledgerDefaults = result.defaults || {};
				keyDecisions = result.keys || [];
				itemBasis = result.basis || {};
				removableBasis = result.removableBasis || [];
			}).catch(function () {
				ledgerDefaults = {};
				keyDecisions = [];
				itemBasis = {};
				removableBasis = [];
			});
		// 앞 단계에서 정한 것은 명세에 들어가면 요청서에 적힌 것과 구분되지 않는다. 읽지 못하면 그 사실을 보인다
		var earlier = run.runType === "REVIEW" || !pending || (pending.routes || []).indexOf(SPEC_ROUTE) < 0 ? Promise.resolve([])
			: Sm.api("GET", Sm.requestPath(requestId, "/decided")).then(function (result) {
				return (result.items || []).filter(function (one) { return one.executionId !== executionId; });
			}).catch(function () { return null; });
		return Promise.all(read.map(function (file) {
			return Sm.api("GET", executionUrl + "/files/content?path=" + encodeURIComponent(file.path)).then(function (content) {
				return { file: file, items: decisionItems(content.text) };
			});
		})).then(function (documents) {
			return defaults.then(function () { return earlier; }).then(function (items) {
				decidedEarlier = items;
				return documents;
			});
		}).then(function (documents) {
			var withSection = documents.filter(function (one) { return one.items !== null; });
			withSection.sort(function (a, b) { return String(b.file.lastModified).localeCompare(String(a.file.lastModified)); });
			// 문서를 정하지 않은 승인(개발 승인 등)은 펼치지 않는다. 대신 최근 문서를 펼치면 지난 단계의 질문이 지금 것처럼 보인다
			var primary = withSection.filter(function (one) { return wanted.indexOf(one.file.name) >= 0; })
				.sort(function (a, b) { return wanted.indexOf(a.file.name) - wanted.indexOf(b.file.name); });
			decisions = { primary: primary,
				others: withSection.filter(function (one) { return primary.indexOf(one) < 0 && one.items.length; }) };
			renderTodo();
		});
	}

	/**
	 * 문서의 '결정 필요 사항' 절을 항목으로 나눈다. 맨 앞에 붙인 번호·글머리표 하나가 항목 하나이고, 들여 쓴 줄은 그 항목에 속한다.
	 * 절 안에 표가 있으면 머리글 아래의 줄 하나가 항목 하나이고, 표 앞뒤의 설명 글은 항목으로 보지 않는다.
	 * 절이 없으면 null, '없음'뿐이면 빈 목록.
	 * 절이 '없음'(뒤에 괄호나 설명 문장이 붙어도)으로 시작하면 나머지는 확정한 내용의 기록이라, '(임시안)'과 '다른 안'을 함께 적은 줄만 항목으로 본다
	 */
	function decisionItems(text) {
		var level = 0;
		var items = [];
		var found = false;
		var open = false;
		var header = null;     // 읽고 있는 표의 머리글
		var prose = [];        // 번호·글머리표 없이 시작한 항목
		var table = false;
		String(text || "").split(/\r?\n/).forEach(function (line) {
			var heading = line.match(/^(#{1,6})\s/);
			if (heading) {
				var start = line.match(DECISION_HEADING);
				if (start) {
					level = start[1].length;
					found = true;
					open = false;
					return;
				}
				if (level && heading[1].length <= level) {
					level = 0;
				}
			}
			if (!level || !line.trim()) {
				header = null;
				return;
			}
			if (/^\|/.test(line)) {
				var cells = line.trim().replace(/^\||\|$/g, "").replace(/\\\|/g, "\u0000").split("|")
					.map(function (cell) { return cell.replace(/\u0000/g, "|").trim(); });
				if (!header) {
					header = cells;
					table = true;
				} else if (!cells.every(function (cell) { return /^:?-+:?$/.test(cell) || /^(없음)?$/.test(cell); })) {
					// '-'와 '없음'뿐인 줄은 "질문 없음"을 적은 것이라 항목이 아니다
					items.push(cells.map(function (cell, i) { return i ? (header[i] || "") + ": " + cell : "**" + cell + "**"; }).join(" · "));
				}
				open = false;
				return;
			}
			header = null;
			var head = line.match(/^(?:\d+[.)]|[-*])\s+(.*)$/);
			if (head || !open) {
				items.push(head ? head[1] : line.trim());
				if (!head) {
					prose.push(items.length - 1);
				}
				open = true;
			} else {
				items[items.length - 1] += "\n" + line.replace(/^ {2,3}/, "");
			}
		});
		if (!found) {
			return null;
		}
		var none = /^\**없음\**[.\s]*$/;
		// '없음 처리 방식은?' 같은 질문은 걸리지 않게, '없음' 바로 뒤가 문장부호나 줄 끝일 때만 본다
		var nothingLeft = items.length > 0 && /^\**없음\**\s*([.,:(（—-]|$)/.test(items[0].split("\n")[0].trim());
		return items.filter(function (item, i) {
			if (nothingLeft) {
				return i > 0 && item.indexOf("(임시안)") >= 0 && item.indexOf("다른 안") >= 0;
			}
			return !(table && prose.indexOf(i) >= 0) && !none.test(item.trim());
		});
	}

	/* ============================== 머리 ============================== */

	function renderHead() {
		Sm.fill(headBox, el("div", { "class": "ai-panel sm-run-head" }, [
			el("div", { "class": "sm-between" }, [
				el("div", {}, [el("div", { "class": "sm-muted", text: request.requestId + " · " + (request.projectName || request.projectId) }),
					el("h2", { text: request.title })]),
				el("a", { "class": "cs-btn sm-nav-link", href: listUrl, text: run.runType === "REVIEW" ? "검토 화면으로 돌아가기" : "목록으로" })]),
			Sm.flow(request),
			gateMap(),
			run.runType === "REVIEW" ? el("div", { "class": "sm-note", text: "여기서는 분석 문서를 읽고 고치기만 합니다. 다 보았으면 [검토 화면으로 돌아가기]를 눌러 현업에게 질문하거나 확정을 요청하세요." }) : null,
			el("div", { "class": "sm-muted", text: "전산 담당 " + (request.opsName || "-") + "  ·  설계자 " + (request.architectName || "-") + "  ·  개발자 "
				+ (request.developerName || "-") + (run.runType === "REVIEW" ? "  ·  검토용 분석" : "") })]));
	}

	/**
	 * <pre>
	 * 승인 지도: 이 작업의 결정 단계를 순서대로 보이고, 지난 것·지금 것·남은 것을 구분합니다(엔진의 approvalMap).
	 * 경우에 따라서만 오는 결정(문서를 고치지 못했을 때 등)은 지났거나 지금일 때만 보입니다.
	 * </pre>
	 */
	function gateMap() {
		var gates = (detail && detail.approvalMap || []).filter(function (gate) { return !gate.optional || gate.rounds > 0 || gate.current; });
		if (!gates.length) {
			return null;
		}
		return el("div", { "class": "sm-gates", "aria-label": "결정 단계" }, [el("span", { "class": "sm-muted sm-gates-label", text: "결정 단계" }),
			el("ol", {}, gates.map(function (gate) {
				var name = String(gate.name || gate.stepId).replace(/^\d+(-\d+)*-/, "");
				var state = gate.current ? "sm-gate-now" : gate.rounds > 0 ? "sm-gate-done" : "";
				var note = gate.current ? (gate.rounds > 0 ? (gate.rounds + 1) + "번째 · 지금" : "지금") : gate.rounds > 1 ? gate.rounds + "번 결정" : gate.rounds === 1 ? "지남" : "";
				return el("li", { "class": state + (gate.optional ? " sm-gate-opt" : "") }, [el("b", { text: name }), note ? el("span", { text: note }) : null]);
			}))]);
	}

	function stepName(stepId) {
		if (!stepId) {
			return "-";
		}
		var base = String(stepId).replace(/\[.*$/, "");
		return (stepNames[detail.workflowId] || {})[base] || stepId;
	}

	/* ============================== 지금 할 일 ============================== */

	function renderTodo() {
		// 할 일 상자를 다시 그리면 그 안에 옮겨 둔 '개발 결과 받기'도 빠지므로 먼저 평소 자리로 돌려놓는다
		if (deliverableBox && deliverableBox.parentNode !== deliverableSlot) {
			Sm.fill(deliverableSlot, deliverableBox);
		}
		if (detail.status === "WAITING_APPROVAL") {
			Sm.fill(todoBox, approvalPanel());
		} else if (isActive()) {
			var current = detail.context && detail.context.currentStep;
			Sm.fill(todoBox, el("div", { "class": "ai-panel sm-run-now" }, [
				el("h3", { text: detail.status === "QUEUED" ? "실행 차례를 기다리고 있습니다" : "AI가 작업하고 있습니다" }),
				el("p", { text: current ? "지금 단계: " + stepName(current) : "" }),
				el("p", { "class": "sm-muted", text: "끝나거나 결정이 필요하면 이 화면이 자동으로 바뀝니다. 화면을 닫아도 작업은 계속됩니다." }),
				run.canAct ? el("div", { "class": "sm-todo-rare" }, [button(detail.pauseRequested ? "이 단계가 끝나면 멈춥니다" : "일시정지", function () { control("/pause"); }, "link", detail.pauseRequested)]) : null]));
		} else if (detail.resumePoint && detail.status !== "CANCELLED") {
			var point = detail.resumePoint;
			Sm.fill(todoBox, el("div", { "class": "ai-panel sm-run-now sm-run-stop" }, [
				el("h3", { text: detail.status === "FAILED" ? "작업이 실패해 멈췄습니다" : "작업이 멈춰 있습니다" }),
				detail.errorMessage ? el("div", { "class": "sm-warn sm-pre", text: detail.errorMessage }) : null,
				el("p", { text: point.resumable ? "이어서 할 단계: " + stepName(point.stepId) : point.problem }),
				(point.warnings || []).length ? el("ul", {}, point.warnings.map(function (warning) { return el("li", { text: warning }); })) : null,
				point.resumable && !run.canAct ? el("p", { "class": "sm-muted", text: "이 단계의 담당자가 이어서 실행할 수 있습니다." }) : null,
				point.resumable && run.canAct ? button("이 단계부터 이어서 실행", function () {
					Sm.confirmBox("이어서 실행", [stepName(point.stepId) + " 단계부터 이어서 실행합니다."], "이어서 실행").then(function (ok) {
						if (ok) {
							control("/resume");
						}
					});
				}) : null]));
		} else {
			Sm.fill(todoBox, el("div", { "class": "ai-panel sm-run-now" }, [
				el("h3", { text: detail.status === "DONE" ? "모든 작업이 끝났습니다" : detail.status === "CANCELLED" ? "이 실행은 종료했습니다" : "이 실행은 끝났습니다 (" + (RUN_STATUS[detail.status] || detail.status) + ")" }),
				detail.errorMessage ? el("div", { "class": "sm-pre sm-muted", text: detail.errorMessage }) : null]));
		}
	}

	function control(action) {
		Sm.api("POST", executionUrl + action).then(load).catch(function (error) {
			Sm.fail(error);
			load();
		});
	}

	/** 이 단계를 결정할 사람. 내가 아니면 안내 글, 나면 null */
	function waitingFor(role) {
		if (run.canAct) {
			return null;
		}
		if (run.lockReason) {
			return run.lockReason;
		}
		if (run.runType === "REVIEW") {
			return "전산 담당자(" + (request.opsName || "-") + ")가 처리합니다.";
		}
		var name = role === "ARCHITECT" ? request.architectName : role === "DEVELOPER" ? request.developerName : null;
		return (ROLES[role] ? ROLES[role] + "(" + (name || "-") + ")" : "담당자") + "의 결정을 기다립니다.";
	}

	function approvalPanel() {
		var pending = detail.pendingApproval;
		if (!pending) {
			return el("div", { "class": "ai-panel sm-warn", text: "결정할 단계를 지금 작업 정의에서 찾지 못했습니다. 관리자에게 문의해 주십시오." });
		}
		var blocked = waitingFor(pending.approverRole);
		var review = run.runType === "REVIEW";
		var answersRequest = (pending.routes || []).indexOf(KEEP_DESIGN_ROUTE) >= 0;   // 개발자의 설계 수정 요청에 답하는 결정
		var panel = el("div", { "class": "ai-panel sm-run-now" }, [
			el("div", { "class": "sm-between" }, [el("h3", { text: stepName(pending.stepId).replace(/^\d+(-\d+)*-/, "") }),
				el("span", { "class": "sm-tag sm-tag-warn", text: blocked ? "다른 담당자의 차례" : review ? "검토용 분석" : "내 결정이 필요합니다" })])]);
		if (pending.artifact) {
			panel.appendChild(el("p", { "class": "sm-muted", text: pending.artifact }));
		}
		if (blocked) {
			panel.appendChild(el("div", { "class": "sm-note", text: blocked }));
		}
		if (review && !blocked) {
			panel.appendChild(el("div", { "class": "sm-note", text: "분석 문서를 확인하는 단계입니다. 설계로 넘기지는 않습니다. 잘못된 내용은 의견에 적고 수정 결정을 보내면 문서를 고쳐 다시 보여 주며, "
				+ "고친 내용은 다음 분석과 설계에 이어집니다. 다 보았으면 그대로 두거나 [" + run.stopDecision + "]로 끝냅니다." }));
		}
		var editable = !blocked;
		var own = String(pending.stepId).replace(/\[.*$/, "");
		var before = (detail.history || []).filter(function (row) { return row.stepType === "APPROVAL" && String(row.stepId).replace(/\[.*$/, "") === own; });
		if (before.length) {
			var last = before[before.length - 1];
			var decided = parseDecision(last.outputSummary);
			panel.appendChild(el("div", { "class": "sm-note", role: "status", text: "이 결정은 " + (before.length + 1) + "번째입니다. 지난번에 "
				+ (decided ? "'" + decided.decision + "'(" + (decided.approver || "-") + ")" : "결정") + "을 " + Sm.time(last.executedAt)
				+ "에 보냈고, 그 뒤 다시 이 승인으로 돌아왔습니다. 아래에서 이번 내용을 확인해 주세요." }));
		}
		// 확인하기: 무엇을 결정하는지, 열어 볼 문서, 경고
		var check = [];
		var item = !review && handlesCode(pending);
		if (item) {
			check = check.concat(itemHead(pending));
		}
		if (editable && !review && handlesCode(pending) && deliverableBox) {
			check.push(deliverableBox);
		}
		if (item) {
			check.push(changedSection(pending.notes[CHANGED_NOTE] || [], editable));
		}
		if (item) {
			check = check.concat(orderSections(pending, editable));
		}
		var primaryFiles = decisions ? decisions.primary.map(function (one) { return one.file; }) : [];
		if (primaryFiles.length) {
			check.push(el("div", { "class": "sm-check-docs" }, [el("span", { "class": "sm-muted", text: "이번에 볼 문서 " })]
				.concat(primaryFiles.map(function (file) { return button(file.name + " 열기", function () { openDocument(file); }, "plain"); }))));
		}
		if (!review && (pending.routes || []).indexOf(DEVELOP_EACH_ROUTE) >= 0) {
			check.push(viewSection(editable), fileSection(), planSection());
		} else if ((pending.routes || []).indexOf(SPEC_ROUTE) >= 0 && viewSection(editable)) {
			check.push(viewSection(editable));
		}
		var links = Object.keys(pending.links || {});
		var notes = Object.keys(pending.notes || {});
		var folded = [];
		if (links.length) {
			check.push(el("div", { "class": "sm-note" }, links.map(function (name) {
				return el("div", {}, [name + ": ", el("a", { href: pending.links[name], target: "_blank", rel: "noopener noreferrer", text: pending.links[name] })]);
			})));
		}
		var linesOf = function (name) { return pending.notes[name]; };
		// "[다음 단계]"로 시작하면 뒤 단계가 이어받는 의견이라 사람이 할 일이 없다. 나머지만 고칠지 묻는다
		var notWritten = notAppliedItems();
		var missed = notWritten.filter(function (line) { return line.indexOf(LATER_MARK) !== 0; });
		var later = notWritten.filter(function (line) { return line.indexOf(LATER_MARK) === 0; });
		notes = notes.filter(function (name) { return linesOf(name).length; });
		if (item) {
			// 따로 그린 것은 빼고, 문제가 아닌 것은 접어 둔다. '맞지 않음'이 있는 검토 결과는 경고로 남긴다
			var quiet = notes.filter(function (name) {
				return FOLDED_NOTES.indexOf(name) >= 0 && !(name === TRACE_NOTE && traceProblems() > 0);
			});
			notes = notes.filter(function (name) {
				// 이번에 검토하지 못했으면 남아 있는 것은 지난 회차의 검토다
				return !(name === TRACE_NOTE && stateOf("reviewError")) && [ITEM_NOTE, PROGRESS_NOTE, AGAIN_NOTE, CHANGED_NOTE].indexOf(name) < 0 && quiet.indexOf(name) < 0
					&& !(notWritten.length && name === "개발이 반영하지 않은 지시");
			});
			if (quiet.length) {
				folded = quiet;
			}
		}
		var checked = notes.filter(function (name) { return name.indexOf(CHECKED_NOTE) === 0; });
		notes = notes.filter(function (name) { return checked.indexOf(name) < 0; });
		checked.forEach(function (name) {
			check.push(el("details", { "class": "sm-review-more" }, [el("summary", { text: "AI가 점검해 고친 것 " + linesOf(name).length + "건 (이미 문서에 넣었습니다)" }),
				el("p", { "class": "sm-muted", text: "맞으면 아무것도 하지 않아도 됩니다. 뜻과 다른 줄만 [다르게 적기]로 적어 주세요." }),
				el("ul", { "class": "sm-check-list" }, linesOf(name).map(function (line) {
					return el("li", {}, [el("span", { "class": "sm-pre", text: line }), editable ? el("span", { "class": "sm-check-actions" }, [
						button("다르게 적기", function () { addToComment(line + "\n  " + CHANGE_TO + " ", true); }, "link")]) : null]);
				}))]));
		});
		if (notes.length) {
			check.push(el("div", { "class": "sm-warn" }, notes.map(function (name) {
				var guess = name === GUESS_NOTE;
				var again = editable ? rerunOf(linesOf(name)) : null;
				return el("div", {}, [el("strong", { text: name }), guess ? el("p", { "class": "sm-muted",
					text: "맞으면 아무것도 하지 않아도 됩니다. 이대로 정해집니다. 다른 줄만 [다르게 적기]를 눌러 어떻게 바꿀지 적고 [요구사항 수정]으로 보내 주세요. 고친 뒤에도 이 목록은 다시 보입니다." }) : null,
				el("ul", { "class": "sm-check-list" }, linesOf(name).map(function (line) {
					return el("li", {}, [el("span", { "class": "sm-pre", text: line }), editable ? el("span", { "class": "sm-check-actions" }, [
						guess ? button("다르게 적기", function () { addToComment(line + "\n  " + CHANGE_TO + " ", true); }, "link")
							: again ? null : button("의견에 넣기", function () { addToComment(line); }, "link"),
						button("도우미에게 묻기", function () { DstoneSmAssist.ask("다음 내용이 무슨 뜻인지, 결정할 때 무엇을 보면 되는지 알려 주세요.\n" + line
							+ (again ? "\n(이 화면의 [" + again.button + "] 단추: " + again.guide + ")" : "")); }, "link")]) : null]);
				})), again ? el("div", { "class": "sm-todo-line" }, [button(again.button, function () { rewind(again.step, again); }, "optional"),
					el("span", { "class": "sm-muted", text: again.guide })]) : null]);
			})));
		}
		// 앞 단계에서 정한 것은 접어 두면 모르고 승인하게 되므로, 있으면 확인하기를 펼친다
		var earlierShown = decidedEarlier === null || (decidedEarlier.length > 0 && !review && (pending.routes || []).indexOf(SPEC_ROUTE) >= 0);
		if (decidedEarlier === null) {
			check.push(el("div", { "class": "sm-note", text: "앞 단계에서 정한 것을 읽지 못했습니다. 화면을 새로 고쳐 주세요." }));
		} else if (decidedEarlier.length && !review && (pending.routes || []).indexOf(SPEC_ROUTE) >= 0) {
			check.push(Sm.decidedList("앞 단계에서 정한 것 (요청서에는 없음)", "이미 명세에 들어 있습니다. 맞으면 그대로 두세요. 다르게 정하면 지금 정한 것이 우선합니다.", decidedEarlier,
				editable ? { label: "다르게 적기", run: function (one) { addToComment(one.text + "\n  " + CHANGE_TO + " ", true); } } : null));
		}
		if (item && folded.length) {
			check.push(el("details", { "class": "sm-review-more" }, [el("summary", { text: "참고: " + folded.join(", ") })].concat(folded.map(function (name) {
				return el("div", {}, [el("strong", { text: name }), el("ul", { "class": "sm-check-list" }, linesOf(name).map(function (line) {
					return el("li", {}, [el("span", { "class": "sm-pre", text: line })]);
				}))]);
			}))));
		}
		if (deletions.length) {
			check.push(el("div", { "class": "sm-warn" }, [el("strong", { text: "개발 결과를 반영하면 지워지는 파일 " + deletions.length + "개 (지우면 안 되는 파일이면 의견에 적어 고치는 결정을 보내 주세요)" }),
				el("ul", {}, deletions.map(function (path) { return el("li", { text: path }); }))]));
		}
		if (missed.length) {
			check.unshift(el("div", { "class": "sm-warn", role: "alert" }, [el("strong", { text: "보내신 의견 가운데 이번 문서에 넣지 않은 것이 있습니다. 고칠지 정해 주세요" }),
				el("p", { "class": "sm-muted", text: "적힌 이유가 맞으면 그냥 두셔도 됩니다. 이번에 고쳐야 하면 [의견에 넣기]를 누르고, 아래에서 고치는 결정을 골라 보내 주세요. 고쳐야 하는지 모르겠으면 [도우미에게 묻기]를 누르세요." }),
				el("ul", {}, missed.map(function (line) {
					return el("li", { "class": "sm-pre" }, [line, editable ? el("div", { "class": "sm-row" }, [
						button("의견에 넣기", function () { addToComment("지난번에 반영하지 못한 것입니다. 이번에 고쳐 주세요: " + line); }, "link"),
						button("도우미에게 묻기", function () { DstoneSmAssist.ask("지난번에 문서를 고친 AI가 다 하지 못했다고 남긴 말입니다. 지금 문서에 이미 들어 있는지 확인하고, 빠진 것이 있으면 고칠 제안을 주세요.\n" + line); }, "link")]) : null]);
				}))]));
		}
		if (later.length) {
			check.push(el("details", { "class": "sm-review-more" }, [el("summary", { text: "보내신 의견 가운데 다음 단계에서 반영할 것 " + later.length + "건 (지금 하실 일은 없습니다)" }),
				el("ul", { "class": "sm-check-list" }, later.map(function (line) {
					return el("li", {}, [el("span", { "class": "sm-pre", text: line.slice(LATER_MARK.length).trim() })]);
				}))]));
		}
		var referred = referredOpinions(pending);
		if (referred.length) {
			check.push(el("section", { "class": "sm-referred", "aria-label": "다른 단계에서 온 의견" }, [el("h4", { text: "다른 단계에서 이 결정으로 보낸 의견" })]
				.concat(referred.map(function (one) {
					return el("div", { "class": "sm-decision" }, [
						el("div", {}, [el("b", { text: stepName(one.stepId).replace(/^\d+(-\d+)*-/, "") }), el("span", { "class": "sm-tag sm-tag-warn", text: one.decision }),
							el("span", { "class": "sm-muted", text: "  " + one.approver + " · " + Sm.time(one.executedAt) })]),
						one.comment ? el("div", { "class": "sm-pre" }, [Sm.markdown(one.comment)]) : el("p", { "class": "sm-muted", text: "(적은 의견 없음)" })]);
				}))));
		}
		if (!check.length) {
			check.push(el("p", { "class": "sm-muted", text: decisions ? "따로 짚을 경고는 없습니다. 아래 '문서'에서 만든 문서를 열어 볼 수 있습니다." : "확인할 것을 읽고 있습니다…" }));
		}
		var number = 0;
		folds = {};
		var rules = keyRules();
		if (rules.length) {
			panel.appendChild(foldable("keyrules", keyRulesState, stepBlock(++number, "개발 전에 고를 것", "어느 쪽을 고르느냐에 따라 쓰는 사람이 보는 것이나 업무가 달라집니다. 모두 골라야 개발을 시작할 수 있습니다. (임시안)이라고 적힌 쪽이 좋으면 [문서에 적힌 기본안대로]를 누르고, 아니면 원하는 대로 적어 주세요. 다르게 적으면 설계를 먼저 고칩니다.",
				rules.map(function (entry, index) { return decisionCard(entry.one, entry.item, index, editable); }), "필수", "need")));
		}
		if (ruleRows().length) {
			panel.appendChild(foldable("rules", rulesState, stepBlock(++number, "규칙마다 무엇을 보고 정하나", "막거나 계산하는 규칙마다 AI가 어떤 값을 쓰기로 했는지입니다. 모두 맞으면 [확인했음]을 한 번 누르고, 다르면 그 줄에 [다르게 적기]로 적어 주세요. 다르게 적으면 설계를 먼저 고칩니다.",
				[ruleTable(editable)], "필수", "need")));
		}
		var warnings = check.filter(function (one) { return one && one.classList && one.classList.contains("sm-warn"); }).length;
		// 개발 결과는 PC에서 눌러 보고 표시하는 것이 주된 일이라 펼쳐 둔다
		panel.appendChild(foldable("check", function () { return checkState(warnings, primaryFiles.length); }, stepBlock(++number, "확인하기", item ? "코드를 내 PC에 받아 실행하고, 아래 순서대로 되는지 표시합니다." : answersRequest ? "개발자가 무엇을 고쳐 달라고 했는지 읽습니다." : "이번에 볼 문서를 열어 읽습니다.", check, "필수", "need", answersRequest ? null : tipBox), item || earlierShown));
		// 답하기: 안 해도 기본안대로 진행되는 선택이다. 결정 필요 사항이 하나도 없으면 블록을 그리지 않는다
		var heldCount = 0;
		var hasItems = !decisions || decisions.primary.concat(decisions.others).some(function (one) { return one.items.some(function (item) { return !isKeyRule(item); }); });
		if (decisions && hasItems && editable) {
			heldCount = splitDefaults(unansweredItems()).held.length;
		}
		if (hasItems) {
			panel.appendChild(foldable("answer", function () { return answerState(heldCount); }, stepBlock(++number, "답하기", "문서가 묻는 '결정 필요 사항'에 답합니다. 답은 결정과 함께 전달됩니다. 답하지 않은 항목은 문서에 적힌 기본안대로 정해지고, 기본안이 없는 항목은 다음 단계에서 AI가 정합니다."
				+ (heldCount ? " 이 가운데 " + heldCount + "건은 같은 행동에 직접 고른 답이 있어 기본안으로 정하지 않고 열어 둡니다. 함께 답해 주세요." : ""), [decisionSection(editable)], heldCount ? "권장" : "선택", heldCount ? "advise" : null)));
		}
		var fixes = blocked ? null : proposalBox();
		if (fixes) {
			panel.appendChild(fixes);
		}
		// 결정하기
		if (!blocked) {
			panel.appendChild(stepBlock(++number, "결정하기", "고칠 것이 있으면 적고, 하나를 골라 보냅니다.", [choiceSection(pending, review, editable)], "필수", "need"));
			// 보내기 줄은 결정 상자 전체에서 화면 아래에 붙어, 확인하기·답하기를 보는 중에도 보인다
			var bar = panel.querySelector(".sm-send-bar");
			if (bar) {
				panel.appendChild(bar);
			}
		}
		return panel;
	}

	/**
	 * 이 경고가 앞 단계를 다시 돌리면 풀리는 것이면 그 설정, 아니면 null.
	 * 이번 승인에 오기까지 그 단계를 거쳤을 때만 돌려준다. 거치지 않았으면 되감기가 그 앞의 승인까지 되돌린다
	 */
	function rerunOf(lines) {
		var rows = detail.history || [];
		return rerunNotices.filter(function (one) {
			var reason = stateOf(one.state);
			if (typeof reason !== "string" || !reason.trim() || !lines.some(function (line) { return reason.indexOf(line) >= 0; })) {
				return false;
			}
			for (var i = rows.length - 1; i >= 0 && rows[i].stepType !== "APPROVAL"; i--) {
				if (String(rows[i].stepId).replace(/\[.*$/, "") === one.step) {
					return true;
				}
			}
			return false;
		})[0] || null;
	}

	/** 설계자가 개발 전에 고를 것인지. 결정 목록의 항목([D-01])만 알 수 있습니다 */
	function isKeyRule(item) {
		var id = /^\**\[(D-\d+)\]/.exec(item);
		return !!id && keyDecisions.indexOf(id[1]) >= 0;
	}

	/** 아직 답하지 않은 개발 전에 고를 것 [{one, item}] */
	function keyRules() {
		var answers = decisions ? answeredBefore() : {};
		return openItems().filter(function (entry) { return isKeyRule(entry.item) && !answeredFor(entry.item, answers); });
	}

	/** 개발 전에 고를 것에 이번 화면에서 적은 답. 정하지 않겠다는 답은 빈 글로 봅니다 */
	function ruleAnswer(entry) {
		var value = (input.answers[answerKey(entry.one, entry.item)] || "").trim();
		return LEFT_OPEN.test(value) ? "" : value;
	}

	/** 답을 기다리는 개발 전에 고를 것 */
	function openRules() {
		return keyRules().filter(function (entry) { return !ruleAnswer(entry); });
	}

	/** 적힌 기본안과 다르게 답한 개발 전에 고를 것. 설계가 아직 기본안으로 되어 있어 먼저 고쳐야 합니다 */
	function changedRules() {
		return keyRules().filter(function (entry) { return ruleAnswer(entry) && !keepsDocument(ruleAnswer(entry)); });
	}

	/* ---------- 규칙마다 무엇을 보고 정하나 ---------- */

	/** 설계 승인에서 확인할 규칙 [{id, text, basis, before}]. before는 지난번에 본 근거가 지금과 다를 때만 있습니다 */
	function ruleRows() {
		var written = (stateOf("designData") || {}).rules;
		var pending = detail.pendingApproval;
		// 설계가 끝난 뒤의 승인(확인하고 완료)이나 다른 승인에서는 다시 묻지 않는다
		if (!pending || (pending.routes || []).indexOf(DEVELOP_EACH_ROUTE) < 0 || !Array.isArray(written)) {
			return [];
		}
		var basisOf = {};
		written.forEach(function (one) { basisOf[one.id] = String(one.basis || "").trim(); });
		var past = stateOf("rulesBefore");
		var pastOf = {};
		(Array.isArray(past) ? past : []).forEach(function (one) { pastOf[one.id] = String(one.basis || "").trim(); });
		var done = ((stateOf("designData") || {}).alreadyDone || []).map(function (one) { return one.id; });   // 지금도 이미 되는 것
		return ((stateOf("spec") || {}).behaviors || []).filter(function (one) {
			return one.kind === "규칙" && done.indexOf(one.id) < 0;
		}).map(function (one) {
			var basis = basisOf[one.id] || "";
			return { id: one.id, text: (one.when || "") + (one.then ? " → " + one.then : ""), basis: basis,
				before: Object.keys(pastOf).length && pastOf[one.id] !== basis ? pastOf[one.id] || "(없던 규칙)" : null };
		});
	}

	/** 근거를 다르게 적은 규칙 */
	function ruleChanges() {
		return ruleRows().filter(function (row) { return (input.rules[row.id] || "").trim(); });
	}

	/** 규칙 표를 아직 확인하지 않았는지 */
	function rulesUnseen() {
		return ruleRows().length > 0 && !input.rulesSeen && !ruleChanges().length;
	}

	function ruleTable(editable) {
		var rows = ruleRows();
		var changedCount = rows.filter(function (row) { return row.before; }).length;
		var seen = button("확인했음", function () {
			input.rulesSeen = !input.rulesSeen;
			paint();
			changed();
			// 다 읽었으면 접어서 다음 할 일이 바로 보이게 한다
			if (input.rulesSeen && folds.rules) {
				folds.rules.set(true);
			}
		}, "plain");
		var status = el("span", { "class": "sm-muted" });
		function changed() {
			keepInput();
			if (choiceApi) {
				choiceApi.redraw();
			}
			updateSendBar();
		}
		function paint() {
			var different = ruleChanges().length;
			seen.setAttribute("aria-pressed", String(!!input.rulesSeen && !different));
			seen.disabled = different > 0;
			status.textContent = different ? "다르게 적은 규칙 " + different + "건 - [" + reviseRoute() + "]으로 보내면 AI가 설계를 고쳐 다시 보여 줍니다."
				: input.rulesSeen ? "규칙 " + rows.length + "건을 확인했습니다." : "표를 모두 읽고 맞으면 눌러 주세요.";
		}
		function line(row) {
			var area = el("textarea", { rows: 2, "aria-label": "무엇을 보고 정할지", value: input.rules[row.id] || "", placeholder: "무엇을 보고 정해야 하는지 적어 주세요.",
				oninput: function () {
					input.rules[row.id] = area.value;
					paint();
					changed();
				} });
			area.hidden = !input.rules[row.id];
			var edit = editable ? button("다르게 적기", function () {
				area.hidden = !area.hidden;
				if (area.hidden) {
					// 닫으면 적은 것도 없던 일로 한다. 보이지 않는 답이 함께 가지 않게 하려는 것이다
					delete input.rules[row.id];
					area.value = "";
					paint();
					changed();
				} else {
					area.focus();
				}
			}, "link") : null;
			return el("tr", {}, [el("td", { text: row.text }), el("td", {}, [
				el("div", { "class": "sm-rule-basis" }, [row.basis ? el("b", { text: row.basis }) : el("span", { "class": "sm-warn", text: "AI가 적지 못했습니다. 무엇을 보고 정할지 적어 주세요." }),
					row.before ? el("span", { "class": "sm-tag sm-tag-warn", text: "바뀜" }) : null]),
				row.before ? el("div", { "class": "sm-muted", text: "지난번: " + row.before }) : null, edit, editable ? area : null])]);
		}
		paint();
		return el("div", { "class": "sm-rules" }, [
			changedCount ? el("p", { "class": "sm-muted", text: "지난번에 본 것과 달라진 규칙이 " + changedCount + "건 있습니다. '바뀜' 표시를 먼저 봐 주세요." }) : null,
			el("table", {}, [el("thead", {}, [el("tr", {}, [el("th", { text: "규칙" }), el("th", { text: "무엇을 보고 정하나" })])]), el("tbody", {}, rows.map(line))]),
			editable ? el("div", { "class": "sm-rules-end" }, [seen, status]) : null]);
	}

	/** 규칙 표에 한 답. 다르게 적은 것이 있으면 그 줄을, 확인했으면 확인했다는 기록을 의견 앞에 붙입니다 */
	function ruleComment() {
		var rows = ruleRows();
		var different = ruleChanges();
		if (different.length) {
			return ["[규칙마다 무엇을 보고 정하는지에 대한 답]"].concat(different.map(function (row) {
				return "- " + row.id + " " + row.text + "\n  지금: " + (row.basis || "(없음)") + "\n  이렇게 바꿈: " + input.rules[row.id].trim();
			})).join("\n");
		}
		return rows.length && input.rulesSeen ? "[규칙마다 무엇을 보고 정하는지 " + rows.length + "건을 읽고 확인함]" : "";
	}

	/** 이 승인에서 보는 문서를 고치는 결정(설계 승인이면 [설계 수정]). 없으면 null */
	function reviseRoute() {
		var pending = detail.pendingApproval;
		var end = pending ? (fixGuide.ends || {})[String(pending.stepId).replace(/\[.*$/, "")] : null;
		var fixes = fixGuide.decisions || {};
		return (pending && end ? pending.routes || [] : []).filter(function (route) { return fixes[route] && fixes[route].start === end; })[0] || null;
	}

	/* ---------- 개발 결과 확인 ---------- */

	/** 개발한 아이템을 하나씩 확인하는 승인인지 */
	function isItemCheck(pending) {
		return (pending.routes || []).indexOf(ITEM_OK_ROUTE) >= 0;
	}

	/** 개발한 코드를 내 PC에서 확인하고 고쳐 올릴 수 있는 승인인지 */
	function handlesCode(pending) {
		return (pending.routes || []).indexOf(OWN_FIX_ROUTE) >= 0;
	}

	function stateOf(name) {
		return (detail.context && detail.context.state || {})[name] || null;
	}

	function countIn(value) {
		return Array.isArray(value) ? value.length : value ? 1 : 0;
	}

	function traceProblems() {
		var review = stateOf("reviewError") ? null : stateOf("changeReview");
		return review ? Number(review.notFixed) || 0 : 0;
	}

	/** 고쳐서 돌아온 회차인지. 이때는 기계 확인만 하고, 지난 확인 목록에 바뀐 파일을 쓰는 줄(touched)이 표시되어 온다 */
	function fixedOnly() {
		return !stateOf("reviewError") && (stateOf("changeReview") || {}).route === "marked";
	}

	/** 고친 코드를 [점검 요청]으로 따라가 본 결과. 아직이면 null. 이 승인에 도착한 뒤의 것만 센다 */
	function codeChecked() {
		var found = null;
		((assistView || {}).messages || []).forEach(function (message) {
			if (message.kind === "briefing") {
				found = message;
			}
		});
		return found;
	}

	/** 고친 코드를 아직 점검하지 않았고 지금 점검할 수 있는지 */
	function uncheckedFix() {
		return fixedOnly() && !!assistView && assistView.codeCheck && assistView.canTalk && !codeChecked();
	}

	/** 고쳐서 돌아온 회차의 AI 점검 상태. 점검하지 않았으면 여기서 바로 시작할 수 있다 */
	function codeCheckState() {
		var checked = codeChecked();
		if (checked) {
			var count = countIn((checked.detail || {}).issues);
			return [el("span", { "class": "sm-tag sm-tag-" + (count ? "bad" : "ok"), text: "고친 뒤 AI 점검 " + (count ? "찾은 것 " + count + "가지" : "찾은 것 없음") })];
		}
		if (!uncheckedFix()) {
			return [el("span", { "class": "sm-tag sm-tag-off", text: "고친 뒤 AI 점검 안 함" })];
		}
		return assistView.busy ? [el("span", { "class": "sm-tag sm-tag-off", text: "도우미가 일하는 중" })]
			: [el("span", { "class": "sm-tag sm-tag-off", text: "고친 뒤 AI 점검 안 함" }), button("점검하기", DstoneSmAssist.recheck, "link")];
	}

	/** 이번 아이템의 이름과 진행 막대, 기계가 확인한 결과 */
	function itemHead(pending) {
		var batch = stateOf("devBatch") || {};
		var total = Number(batch.total) || 0;
		var done = Number(batch.done) || 0;
		var now = countIn(batch.ids);
		var nodes = [];
		if (total && isItemCheck(pending)) {
			nodes.push(el("div", { "class": "sm-item-progress", role: "img", "aria-label": "아이템 " + total + "개 가운데 " + done + "개 끝남, 지금 " + now + "개 확인 중" }, [
				el("span", { "class": "sm-item-bar" }, [el("i", { "class": "sm-item-done", style: "width:" + (done / total * 100) + "%" }),
					el("i", { "class": "sm-item-now", style: "width:" + (now / total * 100) + "%" })]),
				el("span", { "class": "sm-muted", text: "아이템 " + total + "개 가운데 " + done + "개 끝남 · 지금 " + now + "개 확인" })]));
		}
		(pending.notes[ITEM_NOTE] || []).forEach(function (title) { nodes.push(el("div", { "class": "sm-item-title", text: title })); });

		var trace = stateOf("reviewError") ? null : stateOf("changeReview");
		var changedCount = (pending.notes[CHANGED_NOTE] || []).length;
		var sources = stateOf("sourceCheck");
		var sql = stateOf("sqlNameCheck");
		/** 결과가 있으면 문제 수로 통과를 가리고, 없으면 확인하지 못한 것이다 */
		function result(name, found, problems) {
			return el("span", { "class": "sm-tag sm-tag-" + (!found ? "off" : problems ? "bad" : "ok"),
				text: name + " " + (!found ? "확인 못 함" : problems ? "문제 있음" : "통과") });
		}
		nodes.push(el("div", { "class": "sm-item-auto" }, [el("span", { "class": "sm-muted", text: "자동으로 확인한 것" }),
			result("컴파일", stateOf("compileError") || stateOf("buildResult"), countIn(stateOf("compileError"))),
			result("형식", sources, sources ? countIn(sources.problems) : 0),
			sql && sql.route === "none" ? el("span", { "class": "sm-tag sm-tag-off", text: "SQL 이름: " + String(sql.message || "확인할 것 없음").slice(0, 80) })
				: result("SQL 이름", sql, sql ? countIn(sql.problems) : 0),
			fixedOnly() ? null : result("요구대로 됐는지", trace, traceProblems()),
			fixedOnly() ? null : changedCount ? el("span", { "class": "sm-tag sm-tag-warn", text: CHANGED_NOTE + " " + changedCount + "건" }) : result(CHANGED_NOTE, trace, 0)
		].concat(fixedOnly() ? codeCheckState() : []).concat([
			el("span", { "class": "sm-muted", text: "실행해 본 것은 아닙니다" })])));
		var tries = repeatedFixes(pending);
		if (tries >= REPEAT_LIMIT) {
			nodes.push(el("div", { "class": "sm-warn", role: "status", text: "이 결과를 " + tries + "번 고쳤습니다. 이번에도 안 되면 같은 결정을 되풀이하기보다, 내 PC에서 직접 고쳐 ["
				+ OWN_FIX_ROUTE + "]으로 보내거나 [설계 수정 요청]으로 설계자에게 알려 주세요." }));
		}
		return nodes;
	}

	/** 이 승인에서 잇달아 보낸 [안 된 것 고치기]의 수. 다른 결정을 보내면 다시 셉니다 */
	function repeatedFixes(pending) {
		var own = String(pending.stepId).replace(/\[.*$/, "");
		var count = 0;
		(detail.history || []).forEach(function (row) {
			if (row.stepType !== "APPROVAL") {
				return;
			}
			var decided = String(row.stepId).replace(/\[.*$/, "") === own ? parseDecision(row.outputSummary) : null;
			count = decided && decided.decision === ITEM_FIX_ROUTE ? count + 1 : 0;
		});
		return count;
	}

	/** 요청은 말하지 않았는데 이번 수정으로 함께 달라진 기존 동작. 일부러 바꾼 것일 수 있어 고치지 않고 사람이 정합니다 */
	function changedSection(lines, editable) {
		// AI가 요청대로 달라졌다고 본 것은 접어 둔다. 그 판단이 틀릴 수 있어 숨기지는 않는다
		var asked = (stateOf("reviewError") ? [] : (stateOf("changeReview") || {}).shifts || []).filter(function (one) { return one.said; });
		var more = asked.length ? el("details", { "class": "sm-review-more" }, [el("summary", { text: "요청대로 달라졌다고 AI가 본 것 " + asked.length + "건" }),
			el("ul", { "class": "sm-check-list" }, asked.map(function (one) { return changedRow(one.said + " · 전에는 " + one.today + " / 지금은 " + one.later, editable); }))]) : null;
		if (!lines.length) {
			return more;
		}
		return el("section", { "class": "sm-changed", "aria-label": CHANGED_NOTE }, [el("h4", { text: CHANGED_NOTE + " " + lines.length + "건" }),
			el("p", { "class": "sm-muted", text: "요청에는 없지만 이번 수정으로 달라진 동작입니다. 코드만 보고 찾았습니다. 그대로 두어도 되면 넘어가고, 고쳐야 하면 [의견에 넣기]를 눌러 주세요." }),
			el("ul", { "class": "sm-check-list" }, lines.map(function (line) { return changedRow(line, editable); })), more]);
	}

	function changedRow(line, editable) {
		return el("li", {}, [el("span", { "class": "sm-pre", text: line }), editable ? el("span", { "class": "sm-check-actions" }, [
			button("의견에 넣기", function () { addToComment("함께 달라진 동작입니다. 원래대로 고쳐 주세요: " + line); }, "link")]) : null]);
	}

	/** 요구 명세의 행동 이름 {B-01: 조작} */
	function behaviorNames() {
		var nameOf = {};
		((stateOf("spec") || {}).behaviors || []).forEach(function (one) { nameOf[one.id] = one.when; });
		return nameOf;
	}

	/** 요구 명세에서 그 화면의 단추 이름. 그림의 [ ]가 단추인지 입력 칸인지 가린다 */
	function buttonsOf(screenId) {
		var labels = [];
		((stateOf("spec") || {}).screens || []).forEach(function (screen) {
			if (screen.id === screenId) {
				(screen.controls || []).forEach(function (one) {
					if (String(one.kind || "").indexOf("버튼") >= 0) {
						labels.push(one.label);
					}
				});
			}
		});
		return labels;
	}

	/** 차례와 묶음이 화면에 어떻게 보이는지 그린 것. 글보다 그림에서 틀린 것을 알아채기 쉽다. 그린 것이 없으면 null */
	function viewSection(editable) {
		var views = ((stateOf("spec") || {}).behaviors || []).filter(function (one) { return String(one.view || "").trim(); });
		if (!views.length) {
			return null;
		}
		return foldList("views", "sm-plan", views.length > LONG_LIST, [
			el("summary", { "class": "sm-plan-title", text: "화면에 이렇게 보입니다 " + views.length + "개" }),
			el("p", { "class": "sm-muted", text: "원하는 모습과 다르면 그림에서 그곳을 누르거나 [다르게 적기]를 눌러 어떻게 보여야 하는지 적어 주세요." }),
			el("ol", {}, views.map(function (one) {
				return el("li", {}, [el("b", { text: one.when }), el("div", { text: one.then }), DstoneSmScreen.draw(one.view, buttonsOf(one.screen), { pick: editable ? function (where) {
						addToComment(one.id + " " + where + "\n  " + CHANGE_TO + " ", true);
					} : null }),
					editable ? button("다르게 적기", function () { addToComment(one.id + "(" + one.when + ") 화면에 보이는 모습\n  " + CHANGE_TO + " ", true); }, "link") : null]);
			}))]);
	}

	/** 설계가 정한 파일마다 할 일. 파일 하나가 한 줄이고 펼치면 할 일이 보입니다 */
	function fileSection() {
		var design = stateOf("designData") || {};
		var changes = Array.isArray(design.changes) ? design.changes : [];
		if (!changes.length) {
			return el("p", { "class": "sm-muted", text: "파일마다 할 일을 읽지 못했습니다. 설계서를 열어 확인해 주세요." });
		}
		var nameOf = behaviorNames();
		return foldList("files", "sm-plan", changes.length > LONG_LIST, [
			el("summary", { "class": "sm-plan-title", text: "파일마다 할 일 " + changes.length + "개" }),
			el("ol", {}, changes.map(function (one) {
				return el("li", {}, [el("details", { "class": "sm-plan-item" }, [
					el("summary", {}, [el("b", { text: one.title || one.id }), el("span", { "class": "sm-tag", text: one.kind || "" }),
						el("span", { "class": "sm-muted", text: "  " + String(one.file || "").split("/").pop() })]),
					el("p", { "class": "sm-pre", text: one.what || "" }),
					el("p", { "class": "sm-muted", text: "파일: " + one.file }),
					planPart("이루는 행동", (one.behaviors || []).map(function (id) { return nameOf[id] ? nameOf[id] + " (" + id + ")" : id; }))])]);
			}))].concat((design.ddl || []).length ? [el("p", { "class": "sm-muted", text: "DB에 반영할 SQL " + design.ddl.length + "건은 DDL 문서에 있습니다. 반영은 사람이 합니다." })] : []));
	}

	/** 개발한 뒤 확인할 순서를 보입니다. 아이템별 확인을 고르면 만드는 차례이기도 합니다 */
	function planSection() {
		var items = (stateOf("taskPlan") || {}).items;
		if (!Array.isArray(items) || !items.length) {
			return el("p", { "class": "sm-warn", text: "확인할 순서를 읽지 못했습니다. 이대로는 개발을 시작할 수 없으니 [설계 다시 작성]을 골라 주세요." });
		}
		var changes = (stateOf("designData") || {}).changes || [];
		var nameOf = behaviorNames();
		// 목록도, 아이템 하나하나도 접었다 펼 수 있다. 접힌 아이템은 한 줄이다
		return foldList("plan", "sm-plan", items.length > LONG_LIST, [
			el("summary", { "class": "sm-plan-title", text: "개발한 뒤 확인할 순서 " + items.length + "개" }),
			el("ol", {}, items.map(function (one) { return el("li", {}, [planRow(one, changes, nameOf)]); }))]);
	}

	function planPart(name, lines) {
		return lines.length ? el("div", {}, [el("strong", { text: name }), el("ul", {}, lines.map(function (line) { return el("li", { text: line }); }))]) : null;
	}

	/** 아이템 한 줄. 펼치면 확인할 것, 행동, 바뀌는 파일이 보입니다 */
	function planRow(one, changes, nameOf) {
		var own = one.behaviors || [];
		var files = changes.filter(function (change) { return (change.behaviors || []).some(function (id) { return own.indexOf(id) >= 0; }); })
			.map(function (change) { return change.file; });
		return el("details", { "class": "sm-plan-item" }, [
			el("summary", {}, [el("b", { text: one.purpose || one.id }), one.status === "완료" ? el("span", { "class": "sm-tag", text: "확인 끝남" }) : null,
				el("span", { "class": "sm-muted", text: "  행동 " + own.length + "개" })]),
			planPart("개발한 뒤 확인할 것", one.doneWhen ? [one.doneWhen] : []),
			planPart("행동", own.map(function (id) { return nameOf[id] ? nameOf[id] + " (" + id + ")" : id; })),
			planPart("바뀌는 파일", files)]);
	}

	/**
	 * <pre>
	 * 눌러 볼 것을 [{name, lines: [{key, text, tricky, again, seen}]}]로 모읍니다. 이번에 개발한 묶음이 있으면 검토가 만든 확인 목록을 아이템마다 묶고,
	 * 아이템을 모두 끝낸 뒤면 요청서의 완료 조건을 보입니다. again이 false인 줄은 지난번에 확인했고 이번 변경이 지나가지 않은 것입니다.
	 * seen은 지난번에 확인했지만 이번에 바뀐 파일을 쓰는 아이템의 줄입니다. 다시 확인해야 합니다.
	 * </pre>
	 */
	function orderGroups(pending) {
		if (!pending || !handlesCode(pending)) {
			return [];
		}
		var batch = stateOf("devBatch") || {};
		if (!isItemCheck(pending) && !batch.all) {
			return [{ name: FINAL_ORDER, lines: ((stateOf("spec") || {}).doneConditions || []).map(function (one) { return plainLine(String(one.text || "").trim()); })
				.filter(function (line) { return line.text; }) }];
		}
		var found = (stateOf("changeReview") || {}).howToCheck;
		var marked = fixedOnly();
		var groups = [];
		var groupOf = {};
		var titles = {};
		(batch.items || []).forEach(function (one) { titles[one.id] = one.purpose || one.id; });
		// 사람이 확인했다고 보낸 줄만 접어 둔다. 검토가 잘못 적어도 확인하지 않은 것이 넘어가지 않게 한다
		var told = String((stateOf("itemApproval") || {}).comment || (stateOf("developApproval") || {}).comment || "");
		told = told.indexOf(OK_HEAD) < 0 ? "" : told.slice(told.indexOf(OK_HEAD));
		(Array.isArray(found) ? found : []).forEach(function (one) {
			var line = plainLine(typeof one === "string" ? one : one.text || "");
			if (typeof one !== "string") {
				var confirmed = (told + "\n").indexOf("\n- " + line.text + "\n") >= 0;
				line.key = one.id || one.text;
				line.tricky = !!one.tricky;
				// 고쳐서 돌아왔으면 바뀐 파일로, AI가 검토했으면 검토의 판단으로 가른다
				line.again = !confirmed || (marked ? one.touched !== false : one.again !== false);
				line.seen = confirmed && line.again && marked;
			}
			var name = titles[one.item] || ORDER_NOTE;
			if (!groupOf.hasOwnProperty(name)) {
				groupOf[name] = { name: name, lines: [] };
				groups.push(groupOf[name]);
			}
			groupOf[name].lines.push(line);
		});
		if (isItemCheck(pending) && (pending.notes[AGAIN_NOTE] || []).length) {
			groups.push({ name: AGAIN_NOTE, lines: pending.notes[AGAIN_NOTE].map(plainLine) });
		}
		return groups;
	}

	function plainLine(text) {
		return { key: text, text: text, tricky: false, again: true, seen: false };
	}

	function orderLines(pending) {
		return orderGroups(pending).reduce(function (all, group) { return all.concat(group.lines); }, []);
	}

	/** 이 줄에 표시한 것. 다시 볼 것이 아닌 줄은 표시하지 않아도 확인한 것으로 봅니다 */
	function markOf(line) {
		return input.checks[line.key] || (line.again ? null : { ok: true, text: "" });
	}

	/** 확인할 줄마다 [확인], [미확인]을 표시합니다. 안 되면 무엇이 보였는지 적고, 적은 것은 의견과 함께 전달됩니다 */
	function orderSections(pending, editable) {
		var all = orderLines(pending);
		if (!all.length) {
			return [el("p", { "class": "sm-warn", text: "확인 목록을 만들지 못했습니다. 설계서의 '개발한 뒤 확인할 순서'대로 되는지 직접 확인해 주세요." })];
		}
		var groups = orderGroups(pending);
		var past = all.filter(function (line) { return !line.again; });
		var seen = all.filter(function (line) { return line.seen; });
		function listOf(group, again) {
			var lines = group.lines.filter(function (line) { return line.again === again && !line.seen; });
			if (!lines.length) {
				return null;
			}
			var body = el("ol", {});
			if (!again || groups.length < 2) {
				lines.forEach(function (line) { body.appendChild(orderRow(line, editable)); });
				return el("section", { "class": "sm-order", "aria-label": group.name }, [el("h4", { text: group.name }), body]);
			}
			// 묶음이 여럿이면 묶음마다 접는다. 다 [확인]이면 저절로 접히고, 안 된 줄이 있으면 펼쳐 둔다
			var count = el("span", { "class": "sm-fold-state" });
			function done() {
				return lines.every(function (line) { var one = markOf(line); return one && one.ok; });
			}
			function say() {
				var marked = lines.map(markOf).filter(Boolean);
				var bad = marked.filter(function (one) { return !one.ok; }).length;
				count.textContent = "확인 " + (marked.length - bad) + "/" + lines.length + (bad ? " · 미확인 " + bad : "");
			}
			var box = foldList("order-" + group.name, "sm-order", done(), [el("summary", {}, [el("h4", { text: group.name }), count]), body]);
			lines.forEach(function (line) {
				body.appendChild(orderRow(line, editable, function () {
					say();
					if (done()) {
						box.open = false;
					}
				}));
			});
			say();
			return box;
		}
		var sections = [el("h4", { "class": "sm-order-title", text: past.length || seen.length ? "이번에 다시 볼 것 " + (all.length - past.length) + "가지" : ORDER_NOTE + " " + all.length + "가지" })]
			.concat(groups.map(function (group) { return listOf(group, true); }));
		if (seen.length) {
			sections.push(seenSection(seen, editable));
		}
		if (past.length) {
			sections.push(el("details", { "class": "sm-review-more" }, [el("summary", { text: "지난번에 확인한 것 " + past.length + "가지 (" + (fixedOnly() ? "이번에 고친 파일을 쓰지 않습니다" : "이번에 고친 코드가 지나가지 않습니다") + ")" })]
				.concat(groups.map(function (group) { return listOf(group, false); }))));
		}
		return sections.filter(Boolean);
	}

	/** 지난번에 확인했지만 이번에 고친 파일을 쓰는 것. 다시 해 보고 그대로면 한 번에 확인으로 표시할 수 있습니다 */
	function seenSection(lines, editable) {
		var body = el("ol", {}, lines.map(function (line) { return orderRow(line, editable); }));
		return el("section", { "class": "sm-order", "aria-label": SEEN_ORDER }, [el("h4", { text: SEEN_ORDER + " " + lines.length + "가지" }), body,
			editable ? button("모두 전처럼 됩니다", function () {
				lines.forEach(function (line) {
					// 안 된다고 적어 둔 줄은 그대로 둔다
					if (!input.checks[line.key]) {
						input.checks[line.key] = { ok: true, text: "" };
					}
				});
				keepInput();
				renderTodo();
			}, "optional") : null]);
	}

	/** onMark는 [확인]·[미확인]을 누를 때마다 부릅니다(없어도 됩니다) */
	function orderRow(line, editable, onMark) {
		var label = [el("span", { "class": "sm-pre", text: line.text }), line.tricky ? el("span", { "class": "sm-tag sm-tag-warn", text: "빠뜨리기 쉬움" }) : null];
		if (!editable) {
			return el("li", {}, label);
		}
		var area = el("textarea", { rows: 2, "aria-label": "무엇이 보였는지", placeholder: "무엇이 보였나요? 오류 메시지가 있으면 그대로 붙여 주세요.",
			oninput: function () {
				input.checks[line.key].text = area.value;
				changed();
			} });
		var yes = button("확인", function () { mark(true); }, "plain");
		var no = button("미확인", function () { mark(false); }, "plain");
		yes.title = "내 PC에서 해 보니 적힌 대로 됩니다";
		no.title = "해 보니 적힌 대로 되지 않습니다. 무엇이 보였는지 적으면 AI가 고칩니다";
		var row = el("li", {}, [el("div", { "class": "sm-order-line" }, [el("span", {}, label),
			el("span", { "class": "sm-order-marks" }, [yes, no])]), area]);
		function changed() {
			keepInput();
			if (choiceApi) {
				choiceApi.redraw();
			}
			updateSendBar();
		}
		function paint() {
			var one = markOf(line);
			row.className = !one ? "" : one.ok ? "sm-order-ok" : "sm-order-bad";
			yes.setAttribute("aria-pressed", String(!!one && one.ok));
			no.setAttribute("aria-pressed", String(!!one && !one.ok));
			area.hidden = !one || one.ok;
			area.value = one ? one.text : "";
		}
		function mark(ok) {
			var before = input.checks[line.key];
			// 같은 단추를 한 번 더 누르면 표시를 지운다
			if (before && before.ok === ok) {
				delete input.checks[line.key];
			} else {
				input.checks[line.key] = { ok: ok, text: before ? before.text : "" };
			}
			paint();
			changed();
			if (onMark) {
				onMark();
			}
			if (!area.hidden) {
				area.focus();
			}
		}
		paint();
		return row;
	}

	/** 직접 확인한 결과를 {ok, bad, left}로 셉니다 */
	function orderCounts(pending) {
		var counts = { ok: 0, bad: 0, left: 0 };
		orderLines(pending).forEach(function (line) {
			var one = markOf(line);
			counts[!one ? "left" : one.ok ? "ok" : "bad"]++;
		});
		return counts;
	}

	/**
	 * 표시한 것을 의견에 붙일 글. 된 것도 적어 잘 되는 것을 건드리지 않게 합니다.
	 * 안 된 것이 없어도, 다시 개발하거나 확인하는 결정이면 확인한 것을 보내 처음부터 다시 보지 않게 합니다.
	 */
	function orderComment() {
		var pending = detail.pendingApproval;
		var counts = orderCounts(pending);
		if (!counts.bad && (!counts.ok || [FINISH_ROUTE, ITEM_OK_ROUTE].indexOf(input.choice) >= 0)) {
			return "";
		}
		var bad = [];
		var ok = [];
		orderLines(pending).forEach(function (line) {
			var one = markOf(line);
			if (one && one.ok) {
				ok.push("- " + line.text);
			} else if (one) {
				bad.push("- " + line.text + "\n  실제로 보인 것: " + (one.text.trim() || "(적지 않음)"));
			}
		});
		return (bad.length ? ["[미확인] 직접 해 보니 안 된 것"].concat(bad) : []).concat(ok.length ? [OK_HEAD].concat(ok) : []).join("\n");
	}

	/** 표시한 것으로 고를 결정. 모두 확인이면 다음으로, 안 된 것이 있으면 고치기. 아직이면 빈 글 */
	function suggestedRoute(pending) {
		var counts = orderCounts(pending);
		var item = pending && isItemCheck(pending);
		return counts.bad ? ITEM_FIX_ROUTE : counts.ok && !counts.left ? (item ? ITEM_OK_ROUTE : FINISH_ROUTE) : "";
	}

	/** 로컬에서 고친 것을 올린 뒤: 맞는 결정을 골라 둡니다. 보내는 것은 사람입니다 */
	function useOwnFix() {
		var pending = detail.pendingApproval;
		if (pending && (pending.routes || []).indexOf(OWN_FIX_ROUTE) >= 0) {
			input.choice = OWN_FIX_ROUTE;
			keepInput();
			renderTodo();
			Sm.toast("올렸습니다. [" + OWN_FIX_ROUTE + "]을 골라 두었으니 [결정 보내기]를 눌러 주세요.");
		}
	}

	/* ---------- 도우미의 문서 수정 제안 ---------- */

	/**
	 * <pre>
	 * 마지막 점검부터 도우미가 낸 제안 가운데 아직 반영도 무시도 하지 않은 것을 모아 [문서에 반영] 하나로 보입니다.
	 * 문서만 고치며 결정은 보내지 않습니다. 하나씩 보거나 무시하는 것은 오른쪽 도우미 칸에서 합니다. 없으면 null
	 * </pre>
	 */
	function proposalBox() {
		if (!assistView || !assistView.active || !assistView.canTalk || assistView.busy) {
			return null;
		}
		var messages = assistView.messages || [];
		var from = 0;
		messages.forEach(function (message, at) {
			if (message.kind === "briefing" && (message.detail || {}).issues) {
				from = at;
			}
		});
		var open = [];
		messages.slice(from).forEach(function (message) {
			((message.detail || {}).proposals || []).forEach(function (proposal, index) {
				if (message.role !== "user" && proposal.state === "open") {
					open.push({ messageId: message.messageId, index: index, title: proposal.reason || (proposal.label || proposal.document) + " 수정" });
				}
			});
		});
		if (!open.length) {
			return null;
		}
		var apply = button("문서에 반영", function () {
			Sm.confirmBox("문서에 반영", ["제안 " + open.length + "건대로 문서를 고칩니다. 결정은 보내지 않습니다."], "반영").then(function (ok) {
				if (ok) {
					apply.disabled = true;
					applyProposals(open);
				}
			});
		}, "optional");
		return el("div", { "class": "sm-note" }, [el("strong", { text: "도우미의 문서 수정 제안 " + open.length + "건" }),
			el("ul", {}, open.map(function (one) { return el("li", { text: one.title }); })),
			el("p", { "class": "sm-muted", text: "문서만 고칩니다. 결정은 아래에서 따로 합니다. 바뀌는 내용은 오른쪽 도우미 칸에서 볼 수 있습니다." }), apply]);
	}

	/** 제안을 하나씩 반영합니다. 실패한 것이 있어도 나머지는 이어서 반영합니다 */
	function applyProposals(list) {
		var failed = 0;
		var reason = "";
		var chain = Promise.resolve();
		list.forEach(function (one) {
			chain = chain.then(function () {
				return Sm.api("POST", Sm.requestPath(requestId) + "/runs/" + encodeURIComponent(executionId) + "/assist/proposal",
					{ messageId: one.messageId, index: one.index, action: "apply" }).catch(function (error) {
					failed++;
					reason = reason || (error && error.message) || "";
				});
			});
		});
		chain.then(function () {
			Sm.toast(failed ? failed + "건은 반영하지 못했습니다. " + (reason || "오른쪽 도우미 칸에서 확인해 주세요.") : "문서에 반영했습니다.");
			loadFiles();
			DstoneSmAssist.refresh();
		});
	}

	/** 마지막 결정 뒤에 돈 Agent가 '반영하지 않았다'고 답한 것. 문서 수정 답의 '반영하지 않은 지시' 절과 요구 명세의 notApplied를 봅니다 */
	function notAppliedItems() {
		var rows = detail.history || [];
		var from = -1;
		for (var i = 0; i < rows.length; i++) {
			if (rows[i].stepType === "APPROVAL") {
				from = i;
			}
		}
		var found = [];
		function add(text) {
			var line = String(text || "").replace(/^[\s\-*:]+/, "").trim();
			if (line && line.indexOf("없음") !== 0 && found.indexOf(line) < 0) {
				found.push(line);
			}
		}
		if (from < 0) {
			return found;
		}
		rows.slice(from + 1).forEach(function (row) {
			if (row.stepType !== "AGENT") {
				return;
			}
			var output = String(row.outputSummary || "");
			var section = /반영하지 않은 지시\**[ \t]*:?([\s\S]*?)(?=\n[ \t]*(?:#{1,6}[ \t]|-[ \t]*(?:결정 필요 사항|고친 파일)|\*\*)|$)/.exec(output);
			if (section) {
				section[1].split(/\n(?=\s*[-*]\s)/).forEach(add);   // 항목마다 따로 의견에 넣을 수 있게 나눕니다
			}
			// 글 안에 ]가 있어도 끊기지 않게 따옴표 단위로 읽는다
			var listed = /"notApplied"\s*:\s*(\[(?:\s*"(?:[^"\\]|\\.)*"\s*,?)*\s*\])/.exec(output);
			if (listed) {
				try {
					JSON.parse(listed[1]).forEach(function (one) { add(typeof one === "string" ? one : JSON.stringify(one)); });
				} catch (ignore) {
					// 잘린 답이면 건너뜁니다
				}
			}
		});
		return found;
	}

	/**
	 * <pre>
	 * 다른 승인 step의 결정이 이 승인으로 이어진 것을 진행 경과에서 찾습니다.
	 * 예) 개발완료 승인에서 개발자가 [설계 수정]과 의견을 남기면 설계서 수정을 거쳐 설계 승인으로 돌아옵니다. 그때 설계자가 그 의견을 봅니다.
	 * 방법: 이 승인을 마지막으로 결정한 뒤의 기록 가운데, 바로 앞 step이 (이 승인이 아닌) 다른 승인이고 그 결정으로 온 것(arrivedVia)만 모읍니다.
	 * 이 승인을 처음 맞는 때(첫 설계 승인 등)는 앞 승인의 통과 결정뿐이라 아무것도 그리지 않습니다.
	 * </pre>
	 */
	function referredOpinions(pending) {
		var rows = detail.history || [];
		var own = String(pending.stepId).replace(/\[.*$/, "");
		var from = 0;
		for (var i = 0; i < rows.length; i++) {
			if (String(rows[i].stepId).replace(/\[.*$/, "") === own) {
				from = i + 1;
			}
		}
		var found = [];
		if (from === 0) {
			// 이 승인을 처음 맞는 때는 앞 승인의 통과 결정만 있다. 되돌아온 승인에만 보낸 의견이 있다
			return found;
		}
		for (var j = from; j < rows.length; j++) {
			var via = rows[j].arrivedFrom ? String(rows[j].arrivedFrom).replace(/\[.*$/, "") : "";
			if (!via || via === own || !rows[j].arrivedVia) {
				continue;
			}
			// 그 승인 step의 가장 가까운 앞 기록
			for (var k = j - 1; k >= 0; k--) {
				if (String(rows[k].stepId).replace(/\[.*$/, "") === via) {
					if (rows[k].stepType === "APPROVAL") {
						var decided = parseDecision(rows[k].outputSummary);
						if (decided && decided.decision === rows[j].arrivedVia) {
							found.push({ stepId: via, decision: decided.decision, approver: decided.approver || "-", comment: decided.comment || "", executedAt: rows[k].executedAt });
						}
					}
					break;
				}
			}
		}
		return found;
	}

	/** 승인 기록의 결과 요약({"decision":…,"approver":…,"comment":…})을 읽습니다. 모양이 다르면 null */
	function parseDecision(text) {
		try {
			var value = JSON.parse(text);
			return value && typeof value.decision === "string" ? value : null;
		} catch (e) {
			return null;
		}
	}

	/* ---------- 결정 필요 사항 ---------- */

	/** 답을 보낼 때와 지난 답을 찾을 때 항목을 가리키는 이름(첫 줄) */
	function itemTitle(item) {
		return item.split("\n")[0].replace(/\*\*/g, "").trim();
	}

	/** 이번 실행의 지난 승인 의견에서 "- 항목 / ==>> 답"(composeComment의 모양)을 읽습니다. 같은 항목은 나중 답 */
	function answeredBefore() {
		var answers = {};
		(detail.history || []).forEach(function (row) {
			var decided = row.stepType === "APPROVAL" ? parseDecision(row.outputSummary) : null;
			var title = null;
			var current = null;
			String(decided && decided.comment || "").split(/\r?\n/).forEach(function (line) {
				var answer = line.match(/^\s*==>>\s*(.*)$/);
				if (answer && title) {
					current = title;
					answers[current] = answer[1];
				} else if (/^- /.test(line)) {
					title = line.slice(2).trim();
					current = null;
				} else if (/^\s*\[/.test(line) || !line.trim()) {
					title = null;
					current = null;
				} else if (current) {
					answers[current] += "\n" + line;
				}
			});
		});
		return answers;
	}

	/**
	 * 이 항목에 앞선 결정에서 답한 글. 답하지 않은 것으로 볼 때는 빈 글입니다.
	 * 되감은 뒤에는 옛 의견에 '기본안대로'가 남아 있을 수 있는데, 기본안이 없는 항목에는 답이 아닙니다
	 */
	function answeredFor(item, answers) {
		var answer = answers[itemTitle(item)] || "";
		return !hasDefault(item) && DEFAULT_ONLY.test(answer.trim()) ? "" : answer;
	}

	/** 결정 목록이 붙인 '[D-01] ' 표시를 뗀 이름. 글 앞머리로 종류를 알아볼 때 씁니다 */
	function plainTitle(item) {
		return itemTitle(item).replace(/^\[D-\d+\]\s*/, "");
	}

	/** 항목이 다루는 행동 ID(B-02). 없으면 null */
	function aboutOf(item) {
		var found = /B-\d+/.exec(itemTitle(item));
		return found ? found[0] : null;
	}

	/**
	 * 항목에 기본안이 있는지. 고르기만 하는 질문은 기본안이 없다.
	 * 결정 목록의 항목([D-01])은 목록의 default 칸으로, 질문 표의 줄은 '기본안' 칸이 비었는지로 봅니다.
	 * 둘 다 아니면 글에 '(임시안)'이나 '기본안'이 있는지로 봅니다. 서버 DecisionSectionTool.hasDefault와 같은 규칙입니다
	 */
	function hasDefault(item) {
		var id = /^\**\[(D-\d+)\]/.exec(item);
		if (id && Object.prototype.hasOwnProperty.call(ledgerDefaults, id[1])) {
			return !!String(ledgerDefaults[id[1]]).trim();
		}
		var cell = /^\*\*[^*]*\*\* · .*?기본안: ([^\n]*?)(?= · |$)/m.exec(item);
		if (cell) {
			return !/^(-|없음)?$/.test(cell[1].trim());
		}
		return item.indexOf("(임시안)") >= 0 || item.indexOf("기본안") >= 0;
	}

	/**
	 * 답하지 않은 항목 가운데 기본안으로 정해도 되는 것과 열어 둘 것을 나눕니다. {defaults, held, none}
	 * 같은 행동에 직접 고른 답이 있으면 다른 항목의 기본안은 그 답과 어긋날 수 있어 정하지 않습니다(held).
	 * 기본안이 없는 항목은 정할 기본안이 없어 열어 둡니다(none). 다음 단계가 정하고 그 단계의 승인에서 보입니다
	 */
	function splitDefaults(leftItems) {
		var picked = {};
		var answers = answeredBefore();
		openItems().forEach(function (entry) {
			var value = (input.answers[answerKey(entry.one, entry.item)] || answeredFor(entry.item, answers)).trim();
			if (value && !/기본안.*대로/.test(value) && value.indexOf("정하지 않습니다") < 0 && aboutOf(entry.item)) {
				picked[aboutOf(entry.item)] = true;
			}
		});
		var result = { defaults: [], held: [], none: [] };
		leftItems.forEach(function (entry) {
			(!hasDefault(entry.item) ? result.none : picked[aboutOf(entry.item)] ? result.held : result.defaults).push(entry);
		});
		return result;
	}

	function answerKey(document_, item) {
		return document_.file.name + "|" + item.split("\n")[0];
	}

	var SPEC_ROUTE = "요구사항 수정";

	/** 이번 승인의 문서에 있는 항목 [{one, item}] */
	function openItems() {
		var all = [];
		(decisions ? decisions.primary : []).forEach(function (one) {
			one.items.forEach(function (item) { all.push({ one: one, item: item }); });
		});
		return all;
	}

	/**
	 * 문서를 고칠 것이 없는 답인지. 기본안은 문서에 이미 적혀 있어, 그대로 두겠다는 답으로 다시 분석하면 시간만 든다.
	 * "기본안대로 하되 …"처럼 덧붙인 말이 있으면 고칠 것이 있는 답이라, 글 전체가 맞을 때만 그렇게 본다
	 */
	function keepsDocument(answer) {
		return DEFAULT_ONLY.test(answer) || LEFT_OPEN.test(answer);
	}

	/** 이번에 적은 것이 모두 문서를 고칠 것이 없는 답인지. 의견이 있거나 적은 답이 없으면 아니다 */
	function nothingToRevise() {
		var answers = [];
		(decisions ? decisions.primary.concat(decisions.others) : []).forEach(function (one) {
			one.items.forEach(function (item) {
				var value = (input.answers[answerKey(one, item)] || "").trim();
				if (value) {
					answers.push(value);
				}
			});
		});
		return !input.comment.trim() && !ruleChanges().length && answers.length > 0 && answers.every(keepsDocument);
	}

	/** 답한 내용을 반영하는 결정. 기본안대로 둔 답은 고칠 것이 없어 보지 않는다 */
	function fittingRoute() {
		var answers = answeredBefore();
		var different = openItems().some(function (entry) {
			var value = (input.answers[answerKey(entry.one, entry.item)] || "").trim();
			return !answeredFor(entry.item, answers) && value && !keepsDocument(value);
		});
		return different || ruleChanges().length ? reviseRoute() : null;
	}

	function markFittingRoute() {
		var route = fittingRoute();
		Array.prototype.forEach.call(document.querySelectorAll(".sm-choice[data-route]"), function (card) {
			card.classList.toggle("sm-choice-fit", card.getAttribute("data-route") === route);
		});
	}

	function decisionSection(editable) {
		var section = el("section", { "class": "sm-decisions", "aria-label": "결정 필요 사항" });
		if (!decisions) {
			section.appendChild(el("p", { "class": "sm-muted", text: "결정 필요 사항을 확인하고 있습니다…" }));
			return section;
		}
		var answers = answeredBefore();
		function isOpen(item) {
			return !answeredFor(item, answers);
		}
		var open = openItems().filter(function (entry) { return isOpen(entry.item) && !isKeyRule(entry.item); });
		var count = open.length;
		section.appendChild(el("h4", { text: count ? "결정 필요 사항 " + count + "건" : "결정 필요 사항이 없습니다" }));
		if (count && editable) {
			section.appendChild(el("p", { "class": "sm-muted", id: "sm-answer-count" }));
		}
		var number = 0;
		decisions.primary.forEach(function (one) {
			section.appendChild(button(one.file.name + " 보기", function () { openDocument(one.file); }, "link"));
			one.items.forEach(function (item) {
				if (isOpen(item) && !isKeyRule(item)) {
					section.appendChild(decisionCard(one, item, number++, editable));
				}
			});
		});
		var rest = decisions.others.reduce(function (sum, one) { return sum + one.items.filter(isOpen).length; }, 0);
		if (rest) {
			section.appendChild(el("details", {}, [el("summary", { text: "다른 문서에 남아 있는 항목 " + rest + "건 (이미 정한 것은 건너뛰어도 됩니다)" })]
				.concat(decisions.others.map(function (one) {
					return el("div", {}, [button(one.file.name, function () { openDocument(one.file); }, "link")]
						.concat(one.items.filter(isOpen).map(function (item, index) { return decisionCard(one, item, index, editable); })));
				}))));
		}
		// 앞선 결정에서 답한 항목은 문서에 아직 남아 있어도 다시 묻지 않는다
		var done = [];
		decisions.primary.concat(decisions.others).forEach(function (one) {
			one.items.forEach(function (item) {
				if (!isOpen(item)) {
					done.push(el("div", { "class": "sm-decision sm-answered" }, [Sm.markdown(item),
						el("div", { "class": "sm-pre sm-muted", text: "답: " + answers[itemTitle(item)] })]));
				}
			});
		});
		if (done.length) {
			section.appendChild(el("details", {}, [el("summary", { text: "이번 실행에서 이미 답한 항목 " + done.length + "건 (바꾸려면 의견에 적어 주십시오)" })].concat(done)));
		}
		setTimeout(updateAnswerCount, 0);
		return section;
	}

	/** 문서에 '확정'으로 적힌 항목. 앞선 결정의 답이 이미 반영된 것이라 답한 것으로 봅니다 */
	function isConfirmed(item) {
		return /(^|[·|\n])\s*\**확정\**\s*[:|]/.test(item);
	}

	function decisionCard(document_, item, index, editable) {
		var key = answerKey(document_, item);
		var card = el("div", { "class": "sm-decision" }, [
			el("div", { "class": "sm-decision-body" }, [el("span", { "class": "sm-decision-no", text: String(index + 1) }), Sm.markdown(item)])]);
		if (!editable) {
			return card;
		}
		var badge = el("div", { "class": "sm-answer-state" });
		card.insertBefore(badge, card.firstChild);
		function paint(value) {
			var typed = !!(value || "").trim();
			var answered = typed || isConfirmed(item);
			card.className = "sm-decision " + (answered ? "sm-answered" : "sm-unanswered");
			badge.textContent = typed ? "✓ 답함" : answered ? "✓ 답함 · 문서에 확정됨" : "아직 답하지 않음";
		}
		paint(input.answers[key]);
		var area = el("textarea", { rows: 2, "aria-label": "결정 " + (index + 1), placeholder: "어떻게 정할지 적어 주십시오", value: input.answers[key] || "" });
		function set(value) {
			input.answers[key] = value;
			paint(value);
			keepInput();
			updateAnswerCount();
		}
		area.oninput = function () { set(area.value); };
		// 문서가 '대안 A', '대안 B'를 적었으면 눌러서 채운다
		var options = [];
		(item.match(/^\s*[-*]\s*\**대안\s*[A-Z0-9]/gm) || []).forEach(function (found) {
			var name = found.replace(/^\s*[-*]\s*\**/, "");
			if (options.indexOf(name) < 0) {
				options.push(name);
			}
		});
		function fill(text) {
			area.value = text;
			set(text);
			area.focus();
		}
		// 권하는 답을 맨 앞에 눈에 띄게 둔다. '다른 안'이 앞에 있어, 고르려던 것이 아닌데 눌러 설계와 반대되는 답이 갔다
		var quick = hasDefault(item) ? [button("문서에 적힌 기본안대로", function () { fill("문서에 적힌 기본안(임시안)대로 합니다."); })] : [];
		options.forEach(function (name) { quick.push(button(name, function () { fill(name + "로 합니다. "); }, "plain")); });
		// 개발 전에 고를 것은 첫 줄에 "(임시안) … / 다른 안: …"으로 적힌다. 다른 안도 눌러서 채운다
		var others = isKeyRule(item) ? item.split("\n")[0].split(/\s*\/\s*다른 안\s*\d*\s*:\s*/).slice(1) : [];
		others.forEach(function (text, index) {
			quick.push(button("다른 안으로" + (others.length > 1 ? " " + (index + 1) : ""), function () { fill("다른 안으로 합니다: " + text.replace(/\*\*$/, "").trim()); }, "plain"));
		});
		var about = aboutOf(item);
		if (about) {
			quick.push(button("해당 없음", function () { notApplicable(about, fill); }, "plain"));
		}
		if (!isKeyRule(item)) {
			quick.push(button("이번에는 정하지 않음", function () { fill("이번에는 정하지 않습니다. 결정 필요 사항에 남겨 주세요."); }, "plain"));
		}
		quick.push(button("도우미에게 묻기", function () { DstoneSmAssist.ask("이 결정 필요 사항에 어떻게 답하면 좋을지 추천해 주세요.\n" + itemTitle(item)); }, "plain"));
		card.appendChild(el("div", { "class": "sm-quick" }, quick));
		card.appendChild(area);
		return card;
	}

	/** [해당 없음]이 의견에 남기는 표시. 요구 명세를 고치는 Agent와 Workflow의 연결 검사(notContainedIn)가 이 모양으로 찾습니다 */
	function notApplicableMark(about) {
		return "해당 없음(" + about + ")";
	}

	/**
	 * 질문이 가정한 경우가 이 시스템에서 일어나지 않을 때. AI가 짐작한 행동이면 요구 명세에서 빼도록 답을 채우고(이유는 사람이 적음),
	 * 요청서나 사람의 결정에서 나온 행동이면 빼지 않고 요청한 쪽에 먼저 확인하도록 안내합니다. 요청한 쪽이 정한 것을 설계자가 혼자 바꾸지 않게 합니다
	 */
	function notApplicable(about, fill) {
		var basis = itemBasis[about] || "";
		if (basis && removableBasis.indexOf(basis) >= 0) {
			fill(notApplicableMark(about) + ": 이 경우는 이 시스템에서 일어나지 않습니다. " + about + "을(를) 요구 명세에서 빼 주세요. 이유: ");
			return;
		}
		var review = !!run && run.runType === "REVIEW";
		Sm.confirmBox("해당 없음", [
			about + (basis ? "은(는) 근거가 '" + basis + "'인 행동입니다. 요청서에 적혀 있거나 사람이 정한 것이라 여기서 바로 빼지 않습니다."
				: "의 근거를 확인하지 못했습니다. 요청서에 적힌 것일 수 있어 여기서 바로 빼지 않습니다."),
			review ? "[검토 화면으로 돌아가기]를 누른 뒤 [현업에게 질문]으로 빼도 되는지 물어 주세요."
				: "빼려면 요청한 쪽의 확인이 먼저입니다. 실행을 멈추고 요청 화면에서 확인하거나, 확인을 받았으면 그 내용을 의견에 적어 [요구사항 수정]으로 보내 주세요.",
			"이대로 진행하면 이 행동은 개발과 검증 대상에 남습니다."], "알겠습니다");
	}

	function unanswered() {
		return unansweredItems().length;
	}

	/** 이번 승인에서 볼 문서의 항목 가운데 앞선 결정에서도, 이번 화면에서도 답하지 않은 것. [{one, item}] */
	function unansweredItems() {
		var answers = answeredBefore();
		return openItems().filter(function (entry) {
			return !answeredFor(entry.item, answers) && !isConfirmed(entry.item) && !(input.answers[answerKey(entry.one, entry.item)] || "").trim();
		});
	}

	function updateAnswerCount() {
		updateSendBar();
		var node = document.getElementById("sm-answer-count");
		if (node) {
			var left = unanswered();
			var total = openItems().filter(function (entry) { return !answeredFor(entry.item, answeredBefore()); }).length;
			node.textContent = left ? "답한 항목 " + (total - left) + "건 · 아직 답하지 않은 항목 " + left + "건. 답은 아래 결정과 함께 전달됩니다."
				: "모두 답했습니다. 아래에서 결정을 골라 보내 주십시오.";
		}
	}

	/** 답을 의견 앞에 붙인다: 문서 이름, 항목 첫 줄, ==>> 답 */
	function composeComment() {
		var lines = [];
		(decisions ? decisions.primary.concat(decisions.others) : []).forEach(function (one) {
			var answered = one.items.filter(function (item) { return (input.answers[answerKey(one, item)] || "").trim(); });
			if (answered.length) {
				lines.push("[결정 필요 사항에 대한 답 - " + one.file.name + "]");
				answered.forEach(function (item) {
					lines.push("- " + itemTitle(item) + "\n  ==>> " + input.answers[answerKey(one, item)].trim());
				});
			}
		});
		if (ruleComment()) {
			lines.push((lines.length ? "\n" : "") + ruleComment());
		}
		if (orderComment()) {
			lines.push((lines.length ? "\n" : "") + orderComment());
		}
		if (input.comment.trim()) {
			lines.push((lines.length ? "\n[의견]\n" : "") + input.comment.trim());
		}
		return lines.join("\n");
	}

	/* ---------- 단계 상자 ---------- */

	/** 단계 하나. 번호, 이름, 필수·권장·선택 표시, 한 줄 설명, (있으면) 설명 아래 한 줄, 내용 */
	function stepBlock(number, title, help, children, tier, tierKind, belowHelp) {
		return el("section", { "class": "sm-step-block", "aria-label": title }, [
			el("div", { "class": "sm-step-head" }, [el("span", { "class": "sm-step-no", text: String(number) }), el("h4", { text: title }),
				tier ? el("span", { "class": "sm-tier" + (tierKind ? " sm-tier-" + tierKind : ""), text: tier }) : null,
				el("span", { "class": "sm-muted", text: help })]), belowHelp || null].concat(children));
	}

	/** 이보다 긴 목록은 접은 채로 보입니다. 제목에 개수가 있어 무엇이 접혔는지 알 수 있습니다 */
	var LONG_LIST = 10;

	/** 보조 단계 상자를 접어 둡니다(Sm.foldable). open이면 펼친 채로 시작합니다. 사람이 접거나 편 대로 이 승인에서 기억합니다 */
	function foldable(key, stateOf, block, open) {
		var kept = input.folds[key];
		folds[key] = Sm.foldable(block, kept === undefined ? !open : kept, stateOf, function (closed) {
			input.folds[key] = closed;
			keepInput();
		});
		return block;
	}

	/** 접었다 펴는 목록. 사람이 접거나 편 대로 기억하고, 만진 적이 없으면 closed를 따릅니다 */
	function foldList(key, className, closed, children) {
		var kept = input.folds[key];
		var box = el("details", { "class": className }, children);
		box.open = !(kept === undefined ? closed : kept);
		box.addEventListener("toggle", function () {
			if (input.folds[key] !== !box.open && (input.folds[key] !== undefined || closed !== !box.open)) {
				input.folds[key] = !box.open;
				keepInput();
			}
		});
		return box;
	}

	/* 접었을 때 제목 옆에 보일 말 {text, need}. need는 아직 할 일이 남았다는 뜻입니다 */

	function keyRulesState() {
		var left = openRules().length;
		return { text: left ? "답할 것 " + left + "건" : "모두 답함", need: left > 0 };
	}

	function rulesState() {
		var different = ruleChanges().length;
		return { text: "규칙 " + ruleRows().length + "건 · " + (different ? "다르게 적음 " + different + "건" : input.rulesSeen ? "확인함" : "확인 전"),
			need: rulesUnseen() };
	}

	/** 경고가 접혀서 안 보이는 일이 없게 건수를 함께 적습니다 */
	function checkState(warnings, documents) {
		var counts = orderCounts(detail.pendingApproval);
		var parts = counts.ok + counts.bad + counts.left
			? ["확인 " + counts.ok, "미확인 " + counts.bad].concat(counts.left ? ["표시 전 " + counts.left] : []) : documents ? ["볼 문서 " + documents + "건"] : [];
		return { text: parts.concat(warnings ? ["살펴볼 것 " + warnings + "건"] : []).join(" · "), need: counts.bad + counts.left + warnings > 0 };
	}

	function answerState(held) {
		if (!decisions) {
			return null;
		}
		var left = unansweredItems().filter(function (entry) { return !isKeyRule(entry.item); }).length;
		return { text: left ? "답하지 않은 것 " + left + "건" + (held ? "" : " · 안 해도 됩니다") : "답할 것 없음", need: held > 0 && left > 0 };
	}

	/** 확인 사항 한 줄을 의견 칸 끝에 붙인다 */
	/** [다르게 적기]로 넣고 어떻게 바꿀지는 적지 않은 줄이 있는지. 다음 줄에 이어 적은 것은 적은 것으로 봅니다 */
	function hasEmptyChange(comment) {
		var lines = String(comment || "").split("\n");
		return lines.some(function (line, at) {
			var next = (lines[at + 1] || "").trim();
			return line.trim() === CHANGE_TO && (!next || next.indexOf("- ") === 0);
		});
	}

	/** 의견 칸에 한 줄을 더합니다. write면 이어서 적도록 칸 끝에 커서를 둡니다 */
	function addToComment(line, write) {
		input.comment = input.comment.trim() ? input.comment.trim() + "\n- " + line : "- " + line;
		keepInput();
		renderTodo();
		var comment = document.getElementById("sm-comment");
		if (comment) {
			comment.scrollIntoView({ behavior: "smooth", block: "center" });
			comment.classList.add("sm-flash-input");
			if (write) {
				comment.focus({ preventScroll: true });
				comment.setSelectionRange(comment.value.length, comment.value.length);
			}
		}
		Sm.toast(write ? "어떻게 바꿀지 의견 칸에 이어서 적어 주세요." : "의견 칸에 넣었습니다. 결정을 고르고 함께 보내 주세요.");
	}

	/* ---------- 의견 ---------- */

	/** 결정 카드 아래에 둔다. 다시 작업시키는 결정이면 무엇을 고칠지 적도록 눈에 띄게 한다 */
	function commentSection(outcome, receiver, label) {
		var rework = outcome && needsReason(input.choice, outcome);
		var comment = el("textarea", { rows: 4, id: "sm-comment", value: input.comment,
			placeholder: rework ? "무엇을 고칠지 적어 주세요. " + (receiver ? receiver + "이(가) " : "") + "이 의견을 그대로 받아 다시 작업합니다."
				: "그 밖에 전할 의견. 동작하지 않는 문제라면 재현 순서와 오류 메시지를 함께 적어 주십시오.",
			oninput: function () {
				input.comment = comment.value;
				keepInput();
				updateSendBar();
			} });
		return el("section", { "class": "sm-comment" + (rework && !composeComment() ? " sm-comment-need" : "") }, [
			el("label", { "for": "sm-comment", text: label || (rework ? "의견 (다시 작업할 내용을 적어 주세요)" : "의견 (선택)") }), comment]);
	}

	/* ---------- 결정 ---------- */

	function hiddenRoutes(pending) {
		var hidden = adminOnlyDecisions[String(pending.stepId).replace(/\[.*$/, "")] || [];
		return (pending.routes || []).filter(function (route) { return hidden.indexOf(route) >= 0; });
	}

	/** 결정 하나를 보내면 어떻게 되는지(엔진 계산). 없으면 받는 곳 글로 짐작한다 */
	function outcomeOf(pending, route) {
		var outcome = (pending.routeOutcomes || {})[route];
		if (outcome) {
			return outcome;
		}
		var receiver = String((pending.receivers || {})[route] || "");
		var stops = STOP_RECEIVERS.some(function (word) { return receiver.indexOf(word) >= 0; });
		return { kind: stops ? "STOP" : receiver === "끝(END)" ? "END" : "FORWARD", aiSteps: [] };
	}

	/**
	 * AI에게 다시 작업시키는 결정이라 무엇을 고칠지 적어야 하는지.
	 * 아이템을 하나씩 도는 승인에서는 다음 아이템으로 넘어가는 결정도 같은 승인으로 돌아오므로, 흐름만 보지 않고 고치는 결정(fixGuide)인지도 봅니다
	 */
	function needsReason(route, outcome) {
		var loops = outcome.kind === "LOOP" || outcome.kind === "BACK";
		var pending = detail.pendingApproval;
		return loops && (!pending || !handlesCode(pending) || (route !== OWN_FIX_ROUTE && !!(fixGuide.decisions || {})[route]));
	}

	/** 그 결정을 보내면 작업이 여기서 끝나는지 */
	function isStopOutcome(outcome) {
		return outcome.kind === "STOP" || outcome.kind === "FAIL";
	}

	/** 다음 결정까지 AI가 할 일 한 줄. 없으면 빈 글 */
	function aiWorkText(outcome, route) {
		// 확인 목록이 있으면 고친 뒤에 검토하지 않는다. 흐름만 보고 만든 목록에는 검토가 들어 있어 여기서 뺀다
		if (((stateOf("changeReview") || {}).howToCheck || []).length && (route === ITEM_FIX_ROUTE || route === OWN_FIX_ROUTE)) {
			return route === ITEM_FIX_ROUTE ? "AI가 할 일: 고치기(AI 검토는 다시 하지 않습니다)" : "";
		}
		var ai = (outcome.aiSteps || []).map(function (name) { return String(name).replace(/^\d+(-\d+)*-/, ""); });
		if (!ai.length) {
			return "";
		}
		var rest = ai.length - 6;
		return "AI가 할 일" + (outcome.partial ? "(상황에 따라 일부만)" : "") + ": " + ai.slice(0, 6).join(" → ") + (rest > 0 ? " 외 " + rest + "개" : "");
	}

	/** 지난 실행에서 걸린 시간. 기록이 없으면 빈 글 */
	function minutesText(outcome) {
		if (!outcome.typicalMinutes) {
			return "";
		}
		return "보통 약 " + outcome.typicalMinutes + "분" + (outcome.longMinutes ? ", 오래 걸리면 약 " + outcome.longMinutes + "분" : "") + " 걸렸습니다";
	}

	/** 결정을 보내면 어떻게 되는지 한마디와 색. 아이템 확인은 어느 결정이든 같은 승인으로 돌아와 흐름만으로는 가를 수 없어 이름으로 봅니다 */
	function outcomeInfo(outcome, route) {
		if (route === ITEM_OK_ROUTE) {
			return [(stateOf("devBatch") || {}).last ? "마지막 아이템입니다. 확인하고 완료로 갑니다" : "다음 아이템을 개발합니다", "sm-out-go"];
		}
		if (route === KEEP_DESIGN_ROUTE) {
			return ["개발을 이어 갑니다", "sm-out-go"];
		}
		if (route === OWN_FIX_ROUTE) {
			return ["개발은 하지 않고 확인만 다시 한 뒤 이 결정으로 돌아옵니다", "sm-out-loop"];
		}
		return OUTCOME[outcome.kind] || OUTCOME.FORWARD;
	}

	/** 결정 카드 안의 "보내면 이렇게 갑니다" 줄들 */
	function outcomeLines(outcome, route) {
		var info = outcomeInfo(outcome, route);
		var lines = [el("span", { "class": "sm-out " + info[1], text: info[0] })];
		if (aiWorkText(outcome, route)) {
			lines.push(el("span", { text: aiWorkText(outcome, route) }));
		}
		if (outcome.nextApprovalName && outcome.kind !== "LOOP") {
			lines.push(el("span", { text: "그다음 결정: " + String(outcome.nextApprovalName).replace(/^\d+(-\d+)*-/, "") }));
		}
		if (minutesText(outcome)) {
			lines.push(el("span", { "class": "sm-muted", text: minutesText(outcome) }));
		}
		return lines;
	}

	var sendBar = null;   // 지금 그려 둔 보내기 줄 {summary, send}

	/** 보내기 줄의 요약(답 · 의견 · 결정)과 단추 상태를 맞춘다 */
	function updateSendBar() {
		if (!sendBar) {
			return;
		}
		markFittingRoute();
		Object.keys(folds).forEach(function (key) { folds[key].say(); });
		var total = decisions ? unanswered() + answeredNow() : 0;
		var parts = [];
		if (total) {
			parts.push("답 " + answeredNow() + "/" + total);
		}
		if (openRules().length) {
			parts.push("개발 전에 고를 것 " + openRules().length + "건 남음");
		}
		if (ruleRows().length) {
			parts.push(ruleChanges().length ? "다르게 적은 규칙 " + ruleChanges().length + "건" : input.rulesSeen ? "규칙 확인함" : "규칙 표 확인 전");
		}
		var counts = orderCounts(detail.pendingApproval);
		if (counts.ok + counts.bad + counts.left) {
			parts.push("확인 " + counts.ok + " · 미확인 " + counts.bad + (counts.left ? " · 표시 전 " + counts.left : ""));
		}
		parts.push(input.comment.trim() ? "의견 있음" : "의견 없음");
		parts.push(sendBar.routes.indexOf(input.choice) >= 0 ? "결정: " + input.choice : "결정을 하나 골라 주세요");
		sendBar.summary.textContent = parts.join("  ·  ");
		sendBar.send.disabled = sendBar.routes.indexOf(input.choice) < 0;
	}

	/** 이번에 화면에서 답을 적은 결정 필요 사항 수 */
	function answeredNow() {
		var answers = answeredBefore();
		return openItems().filter(function (entry) {
			return !answeredFor(entry.item, answers) && (input.answers[answerKey(entry.one, entry.item)] || "").trim();
		}).length;
	}

	function choiceSection(pending, review, editable) {
		var receivers = pending.receivers || {};
		var hints = pending.hints || {};
		var hidden = hiddenRoutes(pending);
		var routes = (pending.routes || []).filter(function (route) {
			if (hidden.indexOf(route) >= 0) {
				return false;
			}
			return !review || route === run.stopDecision || (run.reviseDecisions || []).indexOf(route) >= 0;
		});
		var send = button("결정 보내기", function () { guardThenSubmit(); }, null, routes.indexOf(input.choice) < 0);
		var summary = el("span", { "class": "sm-send-summary" });
		var commentBox = el("div", {});
		var fixes = fixGuide.decisions || {};
		var chain = fixGuide.chain || [];
		var end = chain.indexOf((fixGuide.ends || {})[String(pending.stepId).replace(/\[.*$/, "")]);
		var startOf = function (route) { return fixes[route] ? chain.indexOf(fixes[route].start) : -1; };
		/** 이 결정이 바꾸는 문서를 칸으로 보입니다. 예) 요구 명세 → 설계 */
		function chips(route) {
			var from = startOf(route);
			if (from < 0) {
				return null;
			}
			var names = chain.slice(from, Math.max(from, end) + 1);
			var row = [el("span", { "class": "sm-muted", text: "바뀌는 것" })];
			names.forEach(function (name, index) {
				if (index) {
					row.push(el("span", { "class": "sm-muted", text: "→" }));
				}
				row.push(el("span", { "class": "sm-chip", text: name }));
			});
			return el("span", { "class": "sm-chips" }, row);
		}
		/** 끝나면 어디서 다시 확인하는지. 엔진이 계산한 다음 승인을 씁니다 */
		function returnLine(outcome) {
			var next = String(outcome.nextApprovalName || "").replace(/^\d+(-\d+)*-/, "");
			if (outcome.kind === "LOOP") {
				return "끝나면 이 승인으로 다시 옵니다";
			}
			return next ? "끝나면 먼저 '" + next + "'에서 확인합니다" : "";
		}
		/** 결정 카드의 ? 풍선도움말에 담을 진행 과정 */
		function processLines(route, outcome) {
			var fix = fixes[route];
			if (isStopOutcome(outcome)) {
				return [hints[route] || "작업을 여기서 끝냅니다.", hints[route] ? "" : "만든 문서는 남습니다."];
			}
			if (!fix) {
				var next = String(outcome.nextApprovalName || "").replace(/^\d+(-\d+)*-/, "");
				return [hints[route] || "",
					aiWorkText(outcome, route),
					next ? "다음 확인: " + next : outcome.kind === "END" ? "작업을 마칩니다." : ""];
			}
			var from = startOf(route);
			var rest = chain.slice(from + 1, Math.max(from, end) + 1);
			var back = returnLine(outcome);
			return [fix.how || hints[route] || "",
				rest.length ? "뒤 문서(" + rest.join(" → ") + ")는 바뀐 부분만 맞춥니다. 처음부터 다시 만들지 않습니다." : "",
				back ? back + (outcome.kind === "LOOP" ? "." : ". 그 뒤 이어서 진행해 이 단계로 다시 옵니다.") : ""];
		}
		function tip(route, outcome) {
			var lines = processLines(route, outcome).filter(function (line) { return line; });
			if (minutesText(outcome)) {
				lines.push(minutesText(outcome) + ".");
			}
			return el("span", { "class": "sm-tip" }, [
				el("button", { type: "button", "class": "sm-tip-mark", text: "?", "aria-label": route + " 진행 과정" }),
				el("span", { "class": "sm-tip-body", role: "tooltip" }, [el("b", { text: "'" + route + "'을(를) 보내면" })]
					.concat(lines.map(function (line) { return el("span", { text: line }); })))]);
		}
		function card(route) {
			var outcome = outcomeOf(pending, route);
			var stop = isStopOutcome(outcome);
			var fix = fixes[route];
			var marked = suggestedRoute(pending);
			var recommended = marked === route;
			var radio = el("input", { type: "radio", name: "sm-choice", checked: input.choice === route, onchange: function () {
				input.choice = route;
				keepInput();
				drawComment();
				updateSendBar();
			} });
			var body;
			if (fix) {
				// 고치는 결정은 결정 이름, 사용자 말 제목, 이 승인에서의 설명(정의의 hints), 바뀌는 문서를 차례로 보입니다
				body = [el("b", {}, [route + " ", recommended ? el("span", { "class": "sm-tag sm-tag-warn", text: "추천" }) : null, tip(route, outcome)]),
					el("span", { "class": "sm-fit-note", text: "적은 답을 반영하려면 이것을 고르세요" }),
					el("span", { text: fix.title }),
					hints[route] ? el("span", { "class": "sm-muted", text: hints[route] }) : null,
					chips(route)];
			} else {
				body = [el("b", {}, [route + " ", recommended ? el("span", { "class": "sm-tag sm-tag-warn", text: "추천" }) : null, tip(route, outcome)]),
					el("span", { "class": "sm-muted", text: hints[route] || (stop ? "작업을 여기서 끝냅니다." : outcome.kind === "END" ? "작업을 마칩니다." : "") }),
					el("span", { "class": "sm-path" }, outcomeLines(outcome, route))];
			}
			return el("label", { "class": "sm-choice" + (stop ? " sm-choice-stop" : "") + (recommended ? " sm-choice-rec" : ""), "data-route": route }, [radio, el("span", { "class": "sm-choice-body" }, body)]);
		}
		var stops = routes.filter(function (route) { return isStopOutcome(outcomeOf(pending, route)); });
		var fixRoutes = routes.filter(function (route) { return stops.indexOf(route) < 0 && startOf(route) >= 0; });
		// 앞 문서부터 고치는 결정을 위에 둡니다. 개발한 코드를 확인할 때는 코드를 고치는 결정이 먼저입니다
		var forward = handlesCode(pending) ? -1 : 1;
		fixRoutes.sort(function (a, b) { return forward * (startOf(a) - startOf(b)); });
		var proceeds = routes.filter(function (route) { return stops.indexOf(route) < 0 && fixRoutes.indexOf(route) < 0; });
		var list = el("div", { "class": "sm-choice-list", role: "radiogroup", "aria-label": "결정" });
		function group(title, members) {
			return members.length ? [el("div", { "class": "sm-choice-group", text: title })].concat(members.map(card)) : [];
		}
		function drawCards() {
			// 그만두는 결정도 다른 결정과 같은 모양의 카드로, 맨 아래 묶음에 둡니다
			Sm.fill(list, (fixRoutes.length ? group("이대로 진행", proceeds).concat(group("고칠 것이 있음", fixRoutes)) : proceeds.map(card))
				.concat(group("작업을 그만두려면", stops)));
		}
		function drawComment() {
			var chosen = routes.indexOf(input.choice) >= 0 ? outcomeOf(pending, input.choice) : null;
			var receiver = chosen ? String(receivers[input.choice] || "").replace(/^step\d+\s*/, "").replace(/\s*·.*$/, "") : "";
			Sm.fill(commentBox, editable ? [commentSection(chosen, receiver.replace(/^\d+(-\d+)*-/, ""), fixRoutes.length ? "고치거나 전할 내용이 있으면 먼저 적어 주세요" : null)] : []);
		}
		drawCards();
		drawComment();
		sendBar = { summary: summary, send: send, routes: routes };

		/** 고칠 것을 적어 놓고 고치지 않는 결정을 고르면 보내기 전에 되묻습니다 */
		function guardThenSubmit() {
			var fix = reviseRoute();
			if (!input.comment.trim() || !fix || routes.indexOf(fix) < 0 || stops.indexOf(input.choice) >= 0 || startOf(input.choice) >= 0) {
				submit();
				return;
			}
			Sm.confirmBox("적은 의견을 먼저 반영할까요?", [el("p", { text: "고른 [" + input.choice + "]은 문서를 고치지 않고 넘어갑니다. 적은 의견대로 고치려면 [" + fix + "]으로 보내야 합니다." }),
				el("p", { "class": "sm-muted", text: "닫으면 고른 '" + input.choice + "' 그대로 보낼지 다시 묻습니다." })], "[" + fix + "](으)로 바꾸기").then(function (ok) {
				if (ok) {
					input.choice = fix;
					keepInput();
					drawCards();
					drawComment();
					updateSendBar();
				}
				submit();
			});
		}

		function submit(hooks) {
			hooks = hooks || {};
			var choice = input.choice;
			var receiver = String(receivers[choice] || "");
			var outcome = outcomeOf(pending, choice);
			var stop = isStopOutcome(outcome);
			if (!decisions) {
				Sm.toast("결정 필요 사항을 확인하는 중입니다. 잠시만 기다려 주십시오.");
				if (hooks.onCancel) {
					hooks.onCancel();
				}
				return;
			}
			if (!stop && hasEmptyChange(input.comment)) {
				Sm.toast("의견에 '" + CHANGE_TO + "' 뒤가 비어 있습니다. 어떻게 바꿀지 적거나, 맞는 줄이면 의견에서 지워 주세요.");
				if (hooks.onCancel) {
					hooks.onCancel();
				}
				var empty = document.getElementById("sm-comment");
				if (empty) {
					empty.scrollIntoView({ behavior: "smooth", block: "center" });
					empty.focus();
				}
				return;
			}
			// 개발 전에 고를 것은 답을 받아야 이대로 진행할 수 있다. 기본안과 다르게 답했으면 그 답대로 설계부터 고친다
			var rules = stop || review ? [] : openRules();
			if (rules.length && startOf(choice) < 0) {
				Sm.toast("개발 전에 고를 것 " + rules.length + "건에 답해 주세요. 적힌 임시안이 맞으면 [문서에 적힌 기본안대로]를 누르면 됩니다.");
				if (hooks.onCancel) {
					hooks.onCancel();
				}
				if (folds.keyrules) {
					folds.keyrules.set(false);
				}
				var firstOpen = todoBox.querySelector(".sm-decision.sm-unanswered textarea");
				if (firstOpen) {
					firstOpen.scrollIntoView({ behavior: "smooth", block: "center" });
					firstOpen.focus();
				}
				return;
			}
			if (!stop && !review && startOf(choice) < 0 && rulesUnseen()) {
				Sm.toast("규칙마다 무엇을 보고 정하는지 읽고 [확인했음]을 눌러 주세요. 다르면 그 줄에 [다르게 적기]로 적어 주세요.");
				if (hooks.onCancel) {
					hooks.onCancel();
				}
				var table = todoBox.querySelector(".sm-rules");
				if (table) {
					folds.rules.set(false);
					table.scrollIntoView({ behavior: "smooth", block: "center" });
				}
				return;
			}
			var revise = reviseRoute();
			if (!stop && !review && startOf(choice) < 0 && revise && (changedRules().length || ruleChanges().length)) {
				Sm.confirmBox("답한 대로 설계를 먼저 고칩니다", [
					el("p", { text: "지금 설계에 적힌 것과 다르게 답한 규칙이 있습니다. 설계는 아직 전에 정한 대로 되어 있습니다." }),
					el("p", { text: "[" + revise + "]으로 보내면 AI가 답한 대로 설계를 고치고 이 승인으로 돌아옵니다. 고친 설계를 보고 다시 승인하면 개발을 시작합니다." })], "[" + revise + "]으로 바꾸기")
					.then(function (ok) {
						if (!ok) {
							if (hooks.onCancel) {
								hooks.onCancel();
							}
							return;
						}
						input.choice = revise;
						keepInput();
						drawCards();
						drawComment();
						updateSendBar();
						submit(hooks);
					});
				return;
			}
			// 답하지 않은 개발 전에 고를 것은 기본안으로 정하지 않는다. 고친 문서를 확인하는 승인에서 다시 묻는다
			var leftItems = stop ? [] : unansweredItems().filter(function (entry) { return review || !isKeyRule(entry.item); });
			var left = leftItems.length;
			// 본 실행에서 답하지 않고 보낸 항목은 '기본안대로'를 승인자 이름으로 결정에 남긴다. 누가 받아들였는지 나중에 따라갈 수 있게 한다.
			// 검토용 실행은 설계로 넘기지 않으니 남기지 않는다. 현업이 정할 것은 요청 화면의 [현업에게 질문]으로 보낸다
			var split = splitDefaults(leftItems);
			var recordDefaults = !review && split.defaults.length > 0;
			var body = composeComment();
			// 검토용 실행의 수정 결정은 무엇을 고칠지 알아야 한다
			if (review && (run.reviseDecisions || []).indexOf(choice) >= 0 && !body) {
				Sm.toast("무엇을 고칠지 의견이나 결정 필요 사항의 답을 적어 주십시오.");
				return;
			}
			// [해당 없음]은 요구 명세에서 행동을 빼라는 답이라, 요구 명세부터 고치는 결정으로만 보낸다. 다른 결정으로 보내면 그 행동이 남아 개발·검증까지 간다
			if (!stop && /해당 없음\(B-\d+\)/.test(body || "") && startOf(choice) !== 0) {
				Sm.toast("해당 없음으로 답한 항목이 있어 요구 명세를 고쳐야 합니다. 요구 명세부터 고치는 결정(예: [요구사항 수정])을 골라 주세요. 그런 결정이 없는 승인이면 그 답을 지우고 의견에 적어 주세요.");
				if (hooks.onCancel) {
					hooks.onCancel();
				}
				return;
			}
			// 기본안은 문서에 이미 있고 본 실행이 답 없는 항목을 기본안으로 정하므로, 검토용 실행에서는 다시 분석할 것이 없다
			if (review && (run.reviseDecisions || []).indexOf(choice) >= 0 && nothingToRevise()) {
				Sm.toast("기본안대로 두는 답은 문서에 이미 적혀 있어 고칠 것이 없습니다. 다 보았으면 [검토 화면으로 돌아가기]를 눌러 주십시오.");
				return;
			}
			if ((choice === ITEM_OK_ROUTE || choice === FINISH_ROUTE) && orderCounts(pending).bad) {
				Sm.toast("미확인으로 표시한 것이 " + orderCounts(pending).bad + "가지 있습니다. [" + ITEM_FIX_ROUTE + "]를 고르거나, 괜찮은 것이면 확인으로 바꿔 주세요.");
				return;
			}
			var info = outcomeInfo(outcome, choice);
			var lines = [el("p", {}, [el("b", { text: "'" + choice + "'" }), "(으)로 보냅니다. " + info[0] + "."])];
			if (!stop) {
				lines.push(el("div", { "class": "sm-path" }, outcomeLines(outcome, choice).slice(1)));
			}
			if (rules.length) {
				lines.push(el("div", { "class": "sm-warn", text: "개발 전에 고를 것 " + rules.length + "건은 정하지 않고 둡니다. 고친 문서를 확인할 때 다시 묻습니다." }));
			}
			if (left) {
				var names = leftItems.slice(0, 5).map(function (one) { return itemTitle(one.item).slice(0, 80); });
				lines.push(el("div", { "class": "sm-warn" }, [
					el("div", { text: "아직 답하지 않은 결정 필요 사항이 " + left + "건 있습니다. "
						+ (recordDefaults ? "보내면 문서에 적힌 기본안(임시안)대로 정한 것으로 내 이름과 함께 남깁니다."
							+ (split.none.length ? " 기본안이 없는 " + split.none.length + "건은 정하지 않고 두며, 다음 단계에서 AI가 정해 그 단계의 승인에서 보여 줍니다." : "")
							: !review && split.none.length ? "기본안이 없는 항목이라 정하지 않고 둡니다. 다음 단계에서 AI가 정해 그 단계의 승인에서 보여 줍니다."
							: review ? "검토용 분석이라 정하지 않고 둡니다. 현업이 정할 것은 요청 화면의 [현업에게 질문]으로 보내 주세요." : "정하지 않고 둡니다.") }),
					!review && split.held.length ? el("div", { text: "이 가운데 " + split.held.length + "건은 같은 행동에 직접 고른 답이 있어 기본안으로 정하지 않고 열어 둡니다. 먼저 정하려면 취소하고 답해 주세요." }) : null,
					el("ul", {}, names.map(function (name) { return el("li", { text: name }); })
						.concat(left > names.length ? [el("li", { text: "외 " + (left - names.length) + "건" })] : []))]));
			}
			if ((choice === ITEM_OK_ROUTE || choice === FINISH_ROUTE) && orderCounts(pending).left) {
				lines.push(el("div", { "class": "sm-warn", text: "아직 표시하지 않은 확인이 " + orderCounts(pending).left + "가지 있습니다. 이대로 보내면 확인하지 않은 채 끝납니다." }));
			}
			// 여러 번 고쳐도 점검은 마지막에 한 번이면 되므로, 끝내는 결정에서만 묻는다
			var unchecked = (choice === ITEM_OK_ROUTE || choice === FINISH_ROUTE) && uncheckedFix();
			if (unchecked) {
				lines.push(el("div", { "class": "sm-warn", text: assistView.busy ? "도우미가 아직 일하고 있습니다. 점검하는 중이면 결과를 보고 보내 주세요."
					: "AI가 마지막으로 점검한 뒤에 고친 것이 있습니다. 다른 동작이 깨지지 않았는지 점검할까요? 보통 5분쯤 걸립니다." }));
			}
			if (!body && needsReason(choice, outcome)) {
				lines.push(el("div", { "class": "sm-warn", text: "의견이 비어 있습니다. 무엇을 고칠지 모른 채 다시 작업합니다." }));
			}
			if (nothingToRevise() && startOf(choice) >= 0) {
				lines.push(el("div", { "class": "sm-warn", text: "적은 답이 모두 기본안대로라 문서에서 고칠 것이 없습니다. 이대로 진행하는 결정을 고르면 다시 분석하지 않고 넘어갑니다." }));
			}
			if (body && receiver === "끝(END)") {
				lines.push("이 결정 뒤에는 이어지는 작업이 없어, 적은 내용은 기록으로만 남습니다.");
			}
			Sm.confirmBox("결정 보내기", lines, "보내기", stop, unchecked && !assistView.busy ? { text: "점검하기", run: DstoneSmAssist.check } : null).then(function (ok) {
				if (!ok) {
					if (hooks.onCancel) {
						hooks.onCancel();
					}
					if (left && folds.answer) {
						folds.answer.set(false);
					}
					var first = todoBox.querySelector(".sm-decision:not(.sm-answered) textarea");
					if (left && first) {
						first.scrollIntoView({ behavior: "smooth", block: "center" });
						first.focus();
					}
					return;
				}
				if (recordDefaults) {
					split.defaults.forEach(function (one) { input.answers[answerKey(one.one, one.item)] = DEFAULT_ANSWER; });
					body = composeComment();
				}
				// 보내는 동안에는 결정을 바꾸거나 다시 보낼 수 없게 막고, 보내는 중임을 보인다
				send.disabled = true;
				send.textContent = "보내는 중…";
				summary.textContent = "'" + choice + "'(으)로 보내고 있습니다. 창을 닫거나 다시 누르지 마십시오.";
				Array.prototype.forEach.call(list.querySelectorAll("input"), function (radio) { radio.disabled = true; });
				Sm.api("POST", executionUrl + "/decision", { decision: choice, approver: session.userId, comment: body || null }).then(function () {
					if (hooks.onSent) {
						hooks.onSent();
					}
					sessionStorage.removeItem(storageKey());
					location.href = listUrl + "&decided=1";
				}).catch(function (error) {
					if (recordDefaults) {
						leftItems.forEach(function (one) { delete input.answers[answerKey(one.one, one.item)]; });
					}
					// 응답이 실패여도 결정은 이미 들어갔을 수 있다. 단추를 되살리지 않고 실행 상태를 다시 읽어 그대로 보인다
					// (승인을 아직 기다리면 다시 결정 화면이, 이미 이어서 돌고 있으면 '작업하고 있습니다'가 나온다)
					Sm.fail(error);
					load();
				});
			});
		}

		// 확인 목록의 [확인]·[미확인]과 규칙 표가 쓴다
		choiceApi = { submit: submit, redraw: drawCards };

		var note = hidden.length ? el("p", { "class": "sm-muted", text: "[" + hidden.join("], [") + "]은 관리자만 보낼 수 있습니다. 필요하면 관리자에게 요청해 주세요." }) : null;
		setTimeout(updateSendBar, 0);
		return el("div", { "class": "sm-choose" }, fixRoutes.length ? [commentBox, list, note,
			el("div", { "class": "sm-actions sm-send-bar" }, [summary, el("span", { "class": "sm-send-right" }, [send])])] : [list, note, commentBox,
			el("div", { "class": "sm-actions sm-send-bar" }, [summary, el("span", { "class": "sm-send-right" }, [send])])]);
	}

	/** 도우미의 의견 초안을 의견 칸 끝에 붙이고, 그 결정이 이 승인에 있으면 골라 둔다. 보내는 것은 사람이다 */
	function useOpinion(decision, text) {
		var routes = detail.pendingApproval ? detail.pendingApproval.routes || [] : [];
		var before = input.comment.trim();
		// 의견 칸의 글이 모두 도우미나 점검이 같은 결정으로 권한 것인지. 사람이 적은 글이 섞이면 보낼 때 어느 결정이 맞는지 다시 본다
		var advised = !before || !!input.advised && input.advised.text === before && input.advised.decision === decision;
		input.comment = before ? before + "\n\n" + text : text;
		input.advised = advised && decision ? { text: input.comment.trim(), decision: decision } : null;
		if (decision && routes.indexOf(decision) >= 0 && hiddenRoutes(detail.pendingApproval).indexOf(decision) < 0) {
			input.choice = decision;
		}
		keepInput();
		renderTodo();
		var comment = document.getElementById("sm-comment");
		if (comment) {
			comment.scrollIntoView({ behavior: "smooth", block: "center" });
		}
	}

	/** 현업요청 검토 화면의 점검 결과에서 [이 내용으로 문서 고치기]로 왔으면, 가져온 의견을 한 번만 의견 칸에 넣는다 */
	function takeOpinion() {
		var carried = detail.status === "WAITING_APPROVAL" ? Sm.takeOpinion(executionId) : null;
		if (!carried) {
			return;
		}
		if (input.comment.indexOf(carried.text) >= 0) {
			input.comment = input.comment.replace(carried.text, "").trim();   // 되돌아갔다가 다시 온 것이다
		}
		useOpinion(carried.decision, carried.text);
		Sm.toast("점검이 권한 글을 의견 칸에 넣었습니다. 뜻과 다른 줄은 고치거나 지우고 [결정 보내기]를 눌러 주세요.");
	}

	/* 입력하던 내용은 새로 고쳐도 남긴다(이 탭에서만) */
	function storageKey() {
		return "sm-run|" + executionId + "|" + (detail.pendingApproval ? detail.pendingApproval.stepId : "");
	}

	function keepInput() {
		try {
			sessionStorage.setItem(storageKey(), JSON.stringify(input));
		} catch (e) {
			// 저장하지 못해도 화면의 입력은 그대로다
		}
	}

	function restoreInput() {
		var saved = null;
		try {
			saved = JSON.parse(sessionStorage.getItem(storageKey()));
		} catch (e) {
			saved = null;
		}
		input = saved || { choice: null, comment: "", answers: {} };
		input.checks = input.checks || {};
		input.rules = input.rules || {};
		input.folds = input.folds || {};
		// 결정은 되살리지 않는다. 전에 눌러 둔 것이 골라져 있으면 모르고 보낼 수 있어, 화면을 열 때마다 직접 고르게 한다
		input.choice = null;
	}

	/* ============================== 문서 ============================== */

	function openDocument(file) {
		var shown = Object.assign({}, file, { steps: (file.steps || []).map(function (step) {
			return Object.assign({}, step, { stepName: stepName(step.stepId) });
		}) });
		DstoneAiDocViewer.open(executionId, file.path, shown, detail.status);
	}

	function renderDocs() {
		var panel = el("section", { "class": "ai-panel", "aria-label": "문서" }, [el("div", { "class": "sm-step-head" }, [el("h3", { text: "문서" })]),
			files.length ? el("div", { "class": "sm-docs" }, files.map(function (file) {
				return el("button", { type: "button", "class": "sm-doc", onclick: function () { openDocument(file); } }, [
					el("b", { text: file.name }),
					el("span", { "class": "sm-muted", text: Sm.time(file.lastModified) + (file.written ? "" : " · 참고") })]);
			})) : el("p", { "class": "sm-muted", text: "아직 만든 문서가 없습니다." })]);
		Sm.foldable(panel, docsClosed, function () { return { text: files.length ? files.length + "건" : "아직 없음" }; }, function (closed) { docsClosed = closed; });
		Sm.fill(docsBox, panel);
	}

	/* ============================== 진행 경과 ============================== */

	function renderHistory() {
		var rows = (detail.history || []).slice().reverse();
		var open = historyBox.querySelector("details[open]") !== null;
		Sm.fill(historyBox, el("details", { "class": "ai-panel sm-history", open: open }, [
			el("summary", { text: "진행 경과 " + rows.length + "단계 (최근 것부터)" })].concat(rows.map(function (row) {
			var text = row.failureReason || row.outputSummary || "";
			return el("div", { "class": "sm-history-row" }, [
				el("span", { "class": "sm-tag sm-tag-" + (row.success ? "ok" : "bad"), text: row.success ? "성공" : "실패" }),
				el("div", {}, [el("b", { text: stepName(row.stepId) }), el("span", { "class": "sm-muted", text: "  " + Sm.time(row.executedAt) }),
					text ? el("details", {}, [el("summary", { "class": "sm-muted", text: "내용" }), el("div", { "class": "sm-pre sm-muted", text: text })]) : null]),
				isActive() || !run.canAct ? null : button("여기부터 다시 실행", function () { rewind(String(row.stepId).replace(/\[.*$/, "")); }, "link")]);
		}))));
	}

	/** 앞 단계로 되감는다. notice(경고의 단추 설정)로 왔으면 안내를 앞에 두고, 단계와 파일 목록은 접어 둔다 */
	function rewind(stepId, notice) {
		var dialog = Sm.modal(notice ? notice.button : stepName(stepId) + " 단계부터 다시 실행");
		Sm.fill(dialog.body, el("p", { "class": "sm-muted", text: "확인하고 있습니다…" }));
		Sm.api("GET", executionUrl + "/rewind?fromStep=" + encodeURIComponent(stepId)).then(function (point) {
			if (!point.rewindable) {
				Sm.fill(dialog.body, el("p", { text: point.problem }));
				return;
			}
			// 요청 폴더 안의 파일은 앞 경로를 떼어 어느 파일인지 바로 보이게 한다
			function shortName(path) {
				var at = String(path).indexOf("/sm-requests/");
				return at < 0 ? path : String(path).substring(at + "/sm-requests/".length);
			}
			function list(title, items, opened) {
				var details = items && items.length ? el("details", {}, [el("summary", { text: title + " " + items.length + "개" }),
					el("ul", {}, items.map(function (one) { return el("li", { text: shortName(one) }); }))]) : null;
				if (details && opened) {
					details.open = true;
				}
				return details;
			}
			var clear = el("input", { type: "checkbox" });
			var go = button("다시 실행", function () {
				var deleting = (point.deleteFiles || []).length;
				var restoring = (point.restoredFiles || []).length;
				if (!notice && (deleting || restoring) && !go.confirmed) {
					var lines = [];
					if (deleting) {
						lines.push("이 구간에서 새로 만든 파일 " + deleting + "개를 지웁니다. 지운 파일은 되살릴 수 없습니다.");
					}
					if (restoring) {
						lines.push("고치거나 지운 파일 " + restoring + "개를 쓰기 전 내용으로 되돌립니다.");
					}
					Sm.confirmBox("파일을 되돌리고 다시 실행", lines, "되돌리고 다시 실행", true).then(function (ok) {
						if (ok) {
							go.confirmed = true;
							go.click();
						}
					});
					return;
				}
				go.disabled = true;
				Sm.api("POST", executionUrl + "/rewind", { fromStep: point.fromStep, clearState: clear.checked }).then(function () {
					// 설계가 달라질 수 있으니 규칙 표는 다시 확인하게 한다. 적어 둔 의견과 답은 남긴다
					input.rulesSeen = false;
					keepInput();
					dialog.close();
					return load();
				}).catch(function (error) {
					// 실패 응답이어도 되감기는 이미 들어갔을 수 있으니 창을 닫고 실제 상태를 다시 읽는다
					dialog.close();
					Sm.fail(error);
					load();
				});
			});
			if (notice) {
				// 사람이 그사이 고쳐서 되돌리지 못하는 파일은 접지 않고 보인다
				var left = (point.warnings || []).filter(function (warning) { return warning.indexOf("복원 못 함") === 0; });
				Sm.fill(dialog.body, [
					el("p", { text: notice.guide }),
					el("p", { text: "그 뒤에 AI가 문서에 넣은 것은 되돌렸다가 다시 넣습니다. 적어 둔 의견과 답은 남습니다." }),
					left.length ? el("div", { "class": "sm-warn" }, [el("strong", { text: "그사이 바뀌어 지금 내용을 그대로 두는 파일" })].concat(left.map(function (warning) { return el("div", { text: warning }); }))) : null,
					el("details", { "class": "sm-review-more" }, [el("summary", { text: "다시 하는 단계와 파일" }),
						el("p", { "class": "sm-muted", text: (point.steps || []).map(stepName).join(" → ") }),
						list("지우고 다시 만드는 파일", point.deleteFiles, false),
						list("쓰기 전 내용으로 되돌리는 파일", point.restoredFiles, false),
						list("지우지도 되돌리지도 않는 파일", point.keptFiles, false)]),
					el("div", { "class": "sm-actions" }, [button("취소", dialog.close, "plain"), go])]);
				return;
			}
			Sm.fill(dialog.body, [
				el("p", { text: "되돌리는 단계: " + (point.steps || []).map(stepName).join(" → ") }),
				(point.warnings || []).length ? el("div", { "class": "sm-warn" }, point.warnings.map(function (warning) { return el("div", { text: warning }); })) : null,
				list("지우는 파일(이 구간에서 새로 만든 것, 되살릴 수 없습니다)", point.deleteFiles, true),
				list("쓰기 전 내용으로 되돌리는 파일", point.restoredFiles, true),
				list("지우지도 되돌리지도 않는 파일", point.keptFiles, false),
				(point.savedNames || []).length ? el("label", {}, [clear, " 남아 있는 값을 지우고 시작 (" + point.savedNames.join(", ") + ")"]) : null,
				el("div", { "class": "sm-actions" }, [button("취소", dialog.close, "plain"), go])]);
		}).catch(function (error) {
			Sm.fill(dialog.body, el("p", { text: error.message }));
		});
	}
});
