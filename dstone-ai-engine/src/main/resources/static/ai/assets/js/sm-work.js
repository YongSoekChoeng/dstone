/**
 * 전산 쪽 화면 세 개(현업요청 검토, 설계, 개발)입니다. HTML의 #sm-app data-scope(ops / design / dev)로 구분합니다.
 * 위에는 처리할 목록, 아래에는 고른 요청의 상세를 둡니다. 설계·개발의 승인은 실행 화면(sm/run.html)에서 합니다.
 * 현업요청 검토 화면의 도우미는 현업에게 무엇을 물을지 돕습니다. 문서를 고치는 도우미는 [분석 문서 고치기] 화면에 있습니다(startHelper).
 */
(function () {

	var Sm = DstoneSm;
	var el = Sm.el;
	var button = Sm.button;

	var SCOPES = {
		ops: { title: "현업요청 검토", description: "현업이 보낸 요청을 검토해 질문하고, 확정되면 설계자와 개발자를 정해 설계를 시작합니다.",
			mine: function (row) { return row.status === "REVIEW" || row.status === "CONFIRMED" || isBroken(row.run); } },
		design: { title: "설계", description: "내가 설계를 맡은 요청입니다. 승인할 단계가 있으면 실행 화면에서 문서를 확인하고 결정합니다.",
			mine: function (row) { return row.run && row.run.pendingRole === "ARCHITECT" || row.status === "DESIGN" && isBroken(row.run); } },
		dev: { title: "개발", description: "내가 개발을 맡은 요청입니다. 승인할 단계가 있으면 실행 화면에서 결과를 확인하고 결정합니다.",
			mine: function (row) { return row.run && row.run.pendingRole === "DEVELOPER" || row.status === "DEVELOP" && isBroken(row.run); } }
	};
	/** 화면마다 [할 일 순서, 덧붙이는 말] */
	var GUIDES = {
		ops: [["'처리 필요' 표시가 있는 요청을 엽니다.",
			"'지금 할 일' 카드의 대표 단추를 차례로 누릅니다: 검토용 분석 시작 → 현업에 확정 요청 → 설계 시작.",
			"업무를 아는 사람이 정해야 할 것은 '현업에게 질문'에서 보내고 답을 기다립니다."], "'선택' 표시가 붙은 기능은 필요할 때만 쓰시면 됩니다."],
		design: [["목록에서 '처리 필요' 표시가 있는 요청 번호를 눌러 주세요.",
			"[결정하러 가기]를 눌러 실행 화면으로 갑니다.",
			"실행 화면에서 문서를 확인하고 결정을 골라 보냅니다."], "실행 중인 요청은 끝날 때까지 기다리면 화면이 저절로 바뀝니다. 결정하기 전에 도우미에게 한 번 점검을 맡기세요."],
		dev: [["목록에서 '처리 필요' 표시가 있는 요청 번호를 눌러 주세요.",
			"[결정하러 가기]를 눌러 실행 화면으로 갑니다.",
			"개발 아이템이 하나 끝날 때마다 실행 화면에서 코드를 받아 내 PC에서 확인하고, 다음으로 넘어가거나 의견을 적어 고치게 합니다."], "개발 결과 파일은 실행 화면의 '개발 결과 받기'에서 내 PC로 받고, 직접 고친 파일도 거기서 올립니다. 결정하기 전에 도우미에게 한 번 점검을 맡기세요."]
	};
	var RUN_STATUS = { QUEUED: "대기 중", RUNNING: "실행 중", WAITING_APPROVAL: "승인 대기", PAUSED: "일시정지", DONE: "완료", FAILED: "실패",
		CANCELLED: "종료", UNKNOWN: "확인할 수 없음" };

	var ANALYSIS_NOTICE = { NONE: "아직 검토용 분석을 하지 않았습니다.", STALE: "분석한 뒤에 요청 내용이 바뀌었습니다." };

	var app, scope, options, listBox, detailBox;
	var helperBox = el("div", {});   // 상세를 다시 그려도 도우미 창은 같은 자리를 쓴다
	var closedOf = {};               // 사람이 접거나 편 칸 {요청ID|칸: 접었는지}. 상세를 다시 그려도 그대로 둔다
	var selected = null;
	var page = 1;
	var timer = null;
	var listTimer = null;

	document.addEventListener("DOMContentLoaded", function () {
		app = document.getElementById("sm-app");
		scope = app.getAttribute("data-scope");
		listBox = el("div", {});
		detailBox = el("div", {});
		Sm.fill(app, [el("section", { "class": "cs-page-head" }, [el("h2", { text: SCOPES[scope].title }), el("p", { text: SCOPES[scope].description })]),
			Sm.guide(scope, GUIDES[scope][0], GUIDES[scope][1]), listBox, detailBox]);
		Sm.api("GET", "options").then(function (result) {
			options = result;
			return loadList();
		}).then(function () {
			var params = new URLSearchParams(location.search);
			var id = params.get("id");
			if (params.get("decided")) {
				Sm.toast("결정을 보냈습니다. 이어서 실행합니다.");
				history.replaceState(null, "", location.pathname + "?id=" + encodeURIComponent(id));
			}
			if (id) {
				open(id);
			}
		}).catch(function (error) {
			Sm.fill(listBox, el("div", { "class": "ai-panel", text: error.message }));
		});
	});

	function isBroken(run) {
		return !!run && run.runType === "MAIN" && (run.status === "FAILED" || run.status === "PAUSED");
	}

	function waitingText(role, request) {
		var architect = role === "ARCHITECT";
		return (architect ? "설계자(" + (request.architectName || "-") : "개발자(" + (request.developerName || "-")) + ")의 결정을 기다립니다.";
	}

	/** 검토용 분석이 끝나 문서를 고칠 수 있는 때(실행이 승인에서 기다린다) */
	function isFixable(run) {
		return !!run && run.runType === "REVIEW" && run.status === "WAITING_APPROVAL";
	}

	function isActive(run) {
		return !!run && (run.status === "QUEUED" || run.status === "RUNNING");
	}

	function runText(run) {
		if (!run) {
			return "-";
		}
		// 검토용 분석은 승인하지 않는다. 승인에서 멈춘 것은 분석이 끝나 문서를 고칠 수 있다는 뜻이다
		if (isFixable(run)) {
			return "검토용 분석 끝남 · 문서 고칠 수 있음";
		}
		return (run.runType === "REVIEW" ? "검토용 분석 " : "설계·개발 ") + (RUN_STATUS[run.status] || run.status)
			+ (run.pendingRole && run.runType === "MAIN" ? " (" + (run.pendingRole === "ARCHITECT" ? "설계자" : run.pendingRole === "DEVELOPER" ? "개발자" : run.pendingRole) + " 결정)" : "");
	}

	/** 본 실행이 어느 승인에서 기다리는지. 같은 설계자 차례라도 승인이 여럿이라 이름을 따로 보인다 */
	function approvalTag(run) {
		return run && run.runType === "MAIN" && run.pendingStepName
			? el("span", { "class": "sm-tag sm-tag-info", text: run.pendingStepName }) : null;
	}

	function runUrl(requestId, run) {
		return "/ai/sm/run.html?from=" + scope + "&requestId=" + encodeURIComponent(requestId) + "&executionId=" + encodeURIComponent(run.executionId);
	}

	/** 목록과 상세에 보이는 실행ID. 로그 확인이나 문의에 쓰도록 전체를 보이고, 누르면 통째로 선택된다 */
	function runId(run) {
		return run ? el("div", { "class": "sm-run-id", text: run.executionId }) : null;
	}

	function loadList() {
		return Sm.api("GET", "requests?scope=" + scope + "&page=" + page).then(function (result) {
			var rows = result.rows;
			page = result.page;
			var mine = SCOPES[scope].mine;
			rows.sort(function (a, b) { return (mine(b) ? 1 : 0) - (mine(a) ? 1 : 0); });
			// 실행 중인 것은 지금 처리할 수 없으므로 따로 센다
			var count = rows.filter(function (row) { return mine(row) && !isActive(row.run) && !row.assistBusy; }).length;
			var checking = rows.filter(function (row) { return row.assistBusy; }).length;
			var running = rows.filter(function (row) { return isActive(row.run); }).length;
			clearTimeout(listTimer);
			if (running || checking) {
				listTimer = setTimeout(function () { loadList().catch(function () {}); }, 7000);
			}
			var table = el("table", { "class": "document-list-table sm-work-table" }, [
				el("thead", {}, el("tr", {}, ["요청", "대상 시스템 · 요청자", "상태", "실행", "마지막 변경"].map(function (name) {
					return el("th", { text: name });
				}))),
				el("tbody", {}, rows.map(function (row) {
					var busy = isActive(row.run);
					var todo = mine(row) && !busy && !row.assistBusy;
					var marks = [row.requestId === selected ? "wa-selected" : "", busy ? "sm-row-running" : "", todo ? "sm-row-todo" : ""].join(" ").trim();
					return el("tr", { "class": marks || null, onclick: function (event) {
						if (!event.target.closest("button, a")) {
							open(row.requestId);
						}
					} }, [
						el("td", {}, [el("div", { "class": "sm-work-title" }, [el("b", { text: row.title }), busy ? el("span", { "class": "sm-tag sm-tag-running", text: RUN_STATUS[row.run.status] })
							: row.assistBusy ? el("span", { "class": "sm-tag sm-tag-running", text: "AI 점검 중" })
							: todo ? el("span", { "class": "sm-tag sm-tag-warn", text: "처리 필요" }) : null]),
							button(row.requestId, function () { open(row.requestId); }, "link")]),
						el("td", { text: (row.projectName || row.projectId) + "  ·  " + (row.requesterName || row.requesterId) }),
						el("td", {}, [Sm.statusTag(row.status, true), row.openQuestions ? el("span", { "class": "sm-muted", text: "  질문 " + row.openQuestions }) : null]),
						el("td", { title: row.run ? "실행ID " + row.run.executionId : null }, [el("span", { text: runText(row.run) + " " }), approvalTag(row.run)]),
						el("td", {}, [el("span", { text: Sm.time(row.updatedAt) }),
							todo ? button("처리하기", function () { open(row.requestId); }, "plain") : null])]);
				}))]);
			var first = rows.filter(function (row) { return mine(row) && !isActive(row.run) && !row.assistBusy; })[0];
			var banner = count && first
				? Sm.nextUp("warn", "처리할 요청이 " + count + "건 있습니다", "'처리 필요' 표시가 있는 요청입니다. 맨 위 요청부터 열어 주세요.",
					{ text: first.requestId + " 열기", onclick: function () { open(first.requestId); } })
				: running ? Sm.nextUp("info", "실행 중인 요청이 " + running + "건 있습니다", "끝나면 이 목록이 저절로 바뀝니다.")
				: Sm.nextUp("ok", "지금 처리할 요청이 없습니다", "새 요청이 오거나 결정을 기다리게 되면 이곳에 알려 드립니다.");
			Sm.fill(listBox, [banner, el("div", { "class": "ai-panel" }, [
				el("div", { "class": "sm-between" }, [el("h3", { text: "전체 " + result.total + "건" }),
					button("새로 읽기", function () { loadList().then(function () { if (selected) { open(selected, true); } }).catch(Sm.fail); }, "plain")]),
				rows.length ? el("div", { style: "overflow:auto" }, table) : el("p", { "class": "sm-muted", text: "맡은 요청이 없습니다." }),
				Sm.pager(result.page, result.pages, function (next) {
					page = next;
					loadList().catch(Sm.fail);
				})])]);
		});
	}

	/* ============================== 상세 ============================== */

	function open(requestId, keepScroll) {
		clearTimeout(timer);
		selected = requestId;
		return Promise.all([
			Sm.api("GET", Sm.requestPath(requestId)),
			Sm.api("GET", Sm.requestPath(requestId, "/document")),
			Sm.api("GET", Sm.requestPath(requestId, "/documents"))
		]).then(function (results) {
			if (selected !== requestId) {
				return;
			}
			render(results[0], results[1].text, results[2]);
			if (!keepScroll) {
				detailBox.scrollIntoView({ behavior: "smooth", block: "start" });
			}
		}).catch(Sm.fail);
	}

	/** 실행이 도는 동안에는 상태만 지켜보고, 달라지면 다시 그린다(입력하던 글이 지워지지 않게) */
	function watch(requestId, status) {
		clearTimeout(timer);
		timer = setTimeout(function () {
			Sm.api("GET", Sm.requestPath(requestId)).then(function (view) {
				if (selected !== requestId) {
					return;
				}
				var run = (view.runs || [])[0];
				if (run && run.status === status) {
					watch(requestId, status);
					return;
				}
				return loadList().then(function () { return open(requestId, true); });
			}).catch(function () { watch(requestId, status); });
		}, 7000);
	}

	function render(view, text, documents) {
		var request = view.request;
		var requestId = request.requestId;
		var run = (view.runs || [])[0];
		var question = null;
		var itemSelect = null;
		var busy = isActive(run);

		function act(path, body, message, control) {
			if (control) {
				control.disabled = true;
			}
			Sm.api("POST", Sm.requestPath(requestId, path), body).then(function () {
				Sm.toast(message);
				return loadList().then(function () { return open(requestId, true); });
			}).catch(function (error) {
				if (control) {
					control.disabled = false;
				}
				Sm.fail(error);
			});
		}

		/* ---------- 머리말과 할 일 ---------- */
		var head = el("div", { "class": "ai-panel" }, [
			el("h3", {}, [requestId + " · " + request.title + " ", Sm.statusTag(request.status, true)]),
			el("div", { "class": "sm-muted", text: "대상 시스템 " + (request.projectName || request.projectId) + "  ·  요청자 " + (request.requesterName || request.requesterId)
				+ "  ·  전산 담당 " + (request.opsName || "-") + "  ·  설계자 " + (request.architectName || "-") + "  ·  개발자 " + (request.developerName || "-") }),
			Sm.flow(request),
			request.sendReason ? el("div", { "class": "sm-warn", text: "빈 내용이 있는 채로 보낸 사유: " + request.sendReason }) : null]);

		// 검토용 분석의 문서를 고칠 수 있으면 그 단추는 아래 '분석 문서' 줄에 둔다
		var fixing = !!(scope === "ops" && view.ops && run && run.runType === "REVIEW" && run.status === "WAITING_APPROVAL" && run.canAct);
		if (run) {
			var box = el("div", { "class": run.status === "FAILED" ? "sm-warn" : "sm-note" }, [
				el("div", { "class": "sm-between" }, [el("div", {}, [el("span", { text: runText(run) + " " }), approvalTag(run), runId(run)]),
					fixing ? null : el("a", { "class": run.status !== "WAITING_APPROVAL" || !run.canAct ? "cs-btn sm-nav-link" : "cs-btn", href: runUrl(requestId, run), text: run.status !== "WAITING_APPROVAL" || !run.canAct ? "실행 화면 열기" : run.runType === "MAIN" ? "결정하러 가기" : "분석 문서 고치기" })]),
				run.errorMessage ? el("div", { "class": "sm-pre sm-muted", text: run.errorMessage }) : null,
				run.runType === "MAIN" && run.status === "WAITING_APPROVAL" && !run.canAct && run.pendingRole
					? el("div", { "class": "sm-muted", text: waitingText(run.pendingRole, request) }) : null,
				run.runType === "REVIEW" && run.status === "WAITING_APPROVAL" && run.canAct
					? el("div", { "class": "sm-muted", text: "요구 명세가 준비되었습니다. AI가 점검해 찾은 것까지 반영했습니다. "
						+ (request.status === "CONFIRMED" ? "설계를 시작하면 설계자가 이 명세를 먼저 보고 바꿀 것을 정합니다." : "틀린 곳이 있으면 [분석 문서 고치기]에서 고칩니다. 고친 내용은 설계에 이어집니다.") }) : null]);
			head.appendChild(box);
		}

		// 검토 단계(ops)에서는 아래 '지금 할 일' 카드가 같은 사정을 알린다
		var todoStates = scope === "ops" && view.ops && ["REVIEW", "FEEDBACK", "CONFIRM_WAIT", "CONFIRMED"].indexOf(request.status) >= 0;
		if (busy && !todoStates) {
			head.appendChild(el("div", { "class": "sm-note", role: "status", text: "실행 중에는 바꿀 수 없습니다. 끝나거나 결정을 기다리면 이 화면이 자동으로 바뀝니다." }));
		}

		// 현업의 답이나 확정을 기다리는 동안에는 바꾸는 단추를 보이지 않는다(서버도 거절한다). 관리자는 그대로 처리한다
		var waiting = !options.admin && ["FEEDBACK", "CONFIRM_WAIT"].indexOf(request.status) >= 0;

		/* ---------- 지금 할 일 카드(현업요청 검토): 단계 막대 + 카드 하나 ---------- */
		var drawTodo = null;   // 점검 결과를 읽으면 카드를 다시 그린다(startHelper의 onView)
		if (scope === "ops" && view.ops) {
			var todoBox = el("div", {});
			var reviewing = !waiting && ["REVIEW", "FEEDBACK", "CONFIRM_WAIT"].indexOf(request.status) >= 0;
			var analyzed = view.analysis === "CURRENT";
			var canRerun = reviewing;
			var unsent = analyzed && request.status === "REVIEW" && !waiting && !busy
				? unsentQuestions(specQuestions(documents), view.feedback) : [];
			// 기본안이 있는 질문은 묻지 않아도 진행된다. 기본안이 없는 것만 꼭 할 일로 올린다
			var needed = unsent.filter(function (one) { return !one.fallback; });

			// 단추는 상태에 따라 필요한 것만 만들어 쓴다(동작과 확인 창은 예전과 같다)
			var analysisName = view.analysis === "NONE" ? "검토용 분석 시작" : "다시 분석";   // 이름이 같으면 이미 한 일인지 알 수 없다
			var startAnalysis = function (control) {
				Sm.confirmBox(analysisName, ["지금 요청 내용으로 요구 명세를 만들고 AI가 점검까지 합니다. 몇 분 걸립니다.",
					"앞서 만든 분석 문서가 있으면 이어받아 달라진 부분만 맞춥니다.", "설계로 넘어가지는 않습니다. 끝나면 이 화면에서 분석 문서를 볼 수 있습니다."], "분석 시작").then(function (ok) {
					if (ok) {
						act("/review-run", {}, "검토용 분석을 시작했습니다.", control);
					}
				});
			};
			var start = button(analysisName, function () { startAnalysis(start); }, null, busy);
			var rerun = button(analysisName, function () { startAnalysis(rerun); }, "plain", busy);
			var askAs = function (kind) {
				var control = button("현업에 확정 요청", function () {
					Sm.confirmBox("현업에 확정 요청", ["현업에게 지금 내용으로 확정해 달라고 요청합니다.", "현업이 확정하면 설계자와 개발자를 골라 [설계 시작]을 할 수 있습니다."], "확정 요청").then(function (ok) {
						if (ok) {
							act("/confirm-request", {}, "확정을 요청했습니다.", control);
						}
					});
				}, kind, busy);
				return control;
			};
			var askWithoutAnalysis = button("분석 없이 확정 요청", function () {
				Sm.promptBox("분석 없이 확정 요청", [ANALYSIS_NOTICE[view.analysis], "그래도 확정을 요청하시려면 사유를 적어 주십시오. 요청 이력에 남습니다."],
					"예: 화면 문구만 바꾸는 요청이라 분석이 필요 없습니다.", "확정 요청").then(function (reason) {
					if (reason) {
						act("/confirm-request", { reason: reason }, "확정을 요청했습니다.", askWithoutAnalysis);
					}
				});
			}, "plain", busy);
			var reject = button("진행하지 않음", function () {
				Sm.promptBox("진행하지 않음", ["이 요청을 진행하지 않고 끝냅니다. 적은 사유는 현업에게 보입니다."], "진행하지 않는 사유", "진행하지 않음").then(function (note) {
					if (note) {
						act("/reject", { note: note }, "반려했습니다.");
					}
				});
			}, "plain", busy);
			var askHelper = button("도우미에게 묻기", function () {
				helperBox.scrollIntoView({ behavior: "smooth", block: "start" });
			}, "optional");
			var fixDocument = button("분석 문서 고치기", function () { location.href = runUrl(requestId, run); }, "optional");
			var helperLine = { button: askHelper, when: "현업에게 무엇을 물을지 막막할 때", minutes: "보통 1~5분" };
			var rare = [];
			if (reviewing || request.status === "CONFIRMED") {
				rare = [reject];
			}
			var spec = null;

			var restart = (request.status === "DESIGN" || request.status === "DEVELOP") && run && run.runType === "MAIN"
				&& ["FAILED", "CANCELLED", "UNKNOWN"].indexOf(run.status) >= 0;
			if (!todoStates && !restart) {
				spec = null;
			} else if (request.status === "CONFIRMED" || restart) {
				var architect = userSelect("sm-architect", options.architects, request.architectId);
				var developer = userSelect("sm-developer", options.developers, request.developerId);
				var begin = button("설계 시작", function () {
					var lines = ["확정한 요청서로 처음부터 실행합니다. 설계자가 요구 명세를 보고 승인하면 설계를 만듭니다.",
						"결정은 설계자(" + (architect.selectedOptions[0] ? architect.selectedOptions[0].text : "-") + ")와 개발자(" + (developer.selectedOptions[0] ? developer.selectedOptions[0].text : "-") + ")가 합니다."];
					// 도우미가 분석 문서에 고칠 것이 있다고 했는데 아직 그대로면 먼저 보여 준다. 설계를 시작하면 검토용 실행이 끝나고
					// 지금 문서가 그대로 설계로 넘어가서, 도우미와 확인한 사실이 사라진다(REQ-20261228-001)
					Sm.api("GET", Sm.requestPath(requestId, "/assist")).then(function (assist) {
						return assist && assist.openFixes ? assist.openFixes : [];
					}, function () {
						return [];
					}).then(function (fixes) {
						if (fixes.length) {
							lines = [el("div", { "class": "sm-warn" }, [
								el("p", { text: "도우미가 분석 문서에서 고칠 것이 있다고 했는데, 문서가 아직 그대로입니다." }),
								el("ul", {}, fixes.map(function (fix) { return el("li", { text: fix }); })),
								el("p", { text: "설계자가 '요구 명세 승인'에서 고칠 수 있습니다. 위 내용을 설계자에게 알려 주세요." })])].concat(lines);
						}
						return Sm.confirmBox("설계 시작", lines, "설계 시작", fixes.length > 0);
					}).then(function (ok) {
						if (ok) {
							act("/main-run", { architectId: architect.value, developerId: developer.value }, "설계를 시작했습니다.", begin);
						}
					});
				}, null, busy || !options.architects.length || !options.developers.length);
				spec = { title: "설계자와 개발자를 고르고 설계를 시작하세요", text: restart ? "지난 실행이 끝까지 가지 못했습니다. 처음부터 다시 시작할 수 있습니다." : "현업이 확정했습니다. 설계자와 개발자를 고릅니다.",
					extra: [el("label", { "for": "sm-architect", text: "설계자" }), architect, el("label", { "for": "sm-developer", text: "개발자" }), developer],
					primary: begin, rare: rare };
			} else if (request.status === "CONFIRM_WAIT" || request.status === "FEEDBACK") {
				var confirmWait = request.status === "CONFIRM_WAIT";
				spec = { title: confirmWait ? "현업의 확정을 기다립니다" : "현업의 답변을 기다립니다",
					text: confirmWait ? "현업이 확정하면 [설계 시작]을 할 수 있습니다." : "현업이 질문에 답하면 요청서에 반영됩니다.",
					rare: rare };
				if (waiting) {
					spec.text += " 그동안은 바꿀 수 없고, 현업이 처리하면 다시 할 수 있습니다.";
				} else if (canRerun) {
					spec.rare = [rerun].concat(rare);
				}
			} else if (busy) {
				spec = { title: "검토용 분석이 도는 중입니다", text: "끝나면 이 화면이 저절로 바뀝니다. 실행 중에는 바꿀 수 없습니다.", rare: rare };
			} else if (!analyzed) {
				spec = { title: view.analysis === "NONE" ? "요청서를 읽고 검토용 분석을 시작하세요" : "바뀐 요청서로 다시 분석하세요",
					text: (ANALYSIS_NOTICE[view.analysis] ? ANALYSIS_NOTICE[view.analysis] + " " : "") + "분석을 시작하면 무엇을 만들지 정리하고, 지금 시스템과 맞지 않는 곳까지 찾아 드립니다.",
					primary: start, optional: [helperLine], rare: [askWithoutAnalysis].concat(rare) };
			} else {
				var showQuestions = button(needed.length ? "질문 " + needed.length + "건 보기" : "질문 보기", function () {
					if (question) {
						questions.fold.set(false);
						question.scrollIntoView({ behavior: "smooth", block: "center" });
						question.classList.add("sm-flash-input");
						setTimeout(function () { question.classList.remove("sm-flash-input"); }, 1600);
					}
				}, needed.length ? null : "optional");
				var fixLine = fixing ? [{ button: fixDocument, when: "문서가 틀렸을 때" }] : [];
				if (needed.length) {
					spec = { title: "분석이 남긴 질문 " + needed.length + "건을 확인하세요", text: "답이 있어야 정할 수 있는 질문입니다. 아래 '현업에게 질문'에서 보낼 수 있습니다.",
						primary: showQuestions, alternative: { button: askAs("plain"), text: "또는" },
						optional: fixLine.concat([helperLine]), rare: [rerun].concat(rare) };
				} else {
					var questionLine = unsent.length ? [{ button: showQuestions, when: "분석이 남긴 질문 " + unsent.length + "건이 궁금할 때 · 묻지 않으면 기본안대로 진행합니다" }] : [];
					var answered = view.feedback.filter(function (one) { return one.answer; }).length;
					spec = { title: "아래 '이렇게 만듭니다'를 현업에게 보여 주고 확정을 받으세요",
						text: (answered ? "현업의 답 " + answered + "건을 넣어 분석했고, " : "") + "꼭 물어야 할 질문은 없습니다. 부탁한 것과 맞는지는 현업이 같은 그림을 보고 확정합니다.",
						primary: askAs(null), optional: fixLine.concat(questionLine, [helperLine]), rare: [rerun].concat(rare) };
				}
				if (fixing && request.status === "REVIEW") {
					var usualSpec = spec;
					drawTodo = function (opinion) {
						Sm.fill(todoBox, Sm.todoCard(!opinion ? usualSpec : {
							title: "점검이 찾은 것을 분석 문서에 반영하세요", text: "누르면 권하는 글이 의견 칸에 들어간 화면이 열립니다. 읽고 고친 뒤 [결정 보내기]를 누르세요.",
							primary: button(FIX_WITH_CHECK, function () { fixWithCheck(requestId, run, opinion); }),
							optional: [{ button: askAs("optional"), when: "고치지 않고 지금 문서대로 진행할 때" }, helperLine], rare: [rerun].concat(rare) }));
					};
				}
			}
			if (todoStates) {
				var at = request.status === "CONFIRMED" ? 4 : request.status === "CONFIRM_WAIT" ? 3 : request.status === "FEEDBACK" ? 2 : analyzed ? 2 : 1;
				head.appendChild(el("div", { "class": "sm-work-steps" }, [Sm.steps(["요청서 읽기", "검토용 분석", "질문·답변", "확정 요청", "설계 시작"], at)]));
			}
			if (spec) {
				Sm.fill(todoBox, Sm.todoCard(spec));
				head.appendChild(todoBox);
			}
		}

		var canAsk = scope === "ops" && view.ops && !waiting && ["REVIEW", "FEEDBACK", "CONFIRM_WAIT"].indexOf(request.status) >= 0;

		/** 그림에서 누른 곳을 현업에게 할 질문에 채운다. 문서 창에서 눌렀으면 창을 닫는다. 질문할 수 없는 때에는 누를 수 없다 */
		function pickInto(dialog) {
			return canAsk ? function (where) {
				if (dialog) {
					dialog.close();
				}
				intoQuestion(where + ": ");
			} : null;
		}

		/* ---------- 왼쪽: 요청서, 대화, 이력 ---------- */
		var left = tabs([
			["요청서", function () { return DstoneSmScreen.inDocument(text, { pick: pickInto(null) }); }],
			["대화", function () {
				return el("div", {}, view.messages.map(function (message) {
					return el("div", { "class": "sm-msg" + (message.role === "user" ? " sm-me" : ""), text: message.body });
				}));
			}],
			["첨부 " + view.attachments.length, function () {
				return el("div", {}, view.attachments.length ? view.attachments.map(function (file) {
					return el("div", { "class": "sm-field" }, [
						el("a", { href: "/console/sm/" + Sm.requestPath(requestId, "/attachments/" + file.attachmentId), target: "_blank", text: "📎 " + file.fileName }),
						el("div", { "class": "sm-pre sm-muted", text: file.contentText || "읽은 내용이 없습니다." })]);
				}) : el("p", { "class": "sm-muted", text: "첨부가 없습니다." }));
			}],
			["이력", function () {
				return el("ul", {}, view.history.map(function (one) {
					return el("li", { text: Sm.time(one.createdAt) + " · " + (one.note || one.status) + (one.actorName ? " (" + one.actorName + ")" : "") });
				}));
			}]
		]);

		/* ---------- 분석·설계 문서: 단추만 두고 누르면 넓은 창으로 ---------- */
		// 문서를 옆 칸에 두면 둘 다 좁아져 표가 읽기 어렵다. 요청서는 전체 너비로 보이고 문서는 창으로 연다
		var picked = "";   // 요청서나 문서 창에서 드래그해 고른 글. [고른 글 가져오기]가 질문 칸에 옮긴다
		function showDocument(index) {
			var dialog = Sm.modal("분석·설계 문서");
			dialog.body.parentNode.classList.add("sm-modal-wide");
			var body = tabs(documents.map(function (one) {
				return [one.name, function () { return DstoneSmScreen.inDocument(one.text, { pick: pickInto(dialog) }); }];
			}), index, "sm-doc-scroll");
			var parts = [body];
			if (question) {
				parts.push(el("div", { "class": "sm-actions" }, [button("고른 글을 질문 칸에 넣기", function () {
					var chosen = String(window.getSelection()).trim();
					if (!chosen) {
						Sm.toast("먼저 문서에서 글을 드래그해 골라 주십시오.");
						return;
					}
					question.value = (question.value ? question.value + "\n" : "") + "\"" + chosen.slice(0, 500) + "\" ";
					dialog.close();
					questions.fold.set(false);
					question.scrollIntoView({ behavior: "smooth", block: "center" });
					question.focus();
				}, "plain")]));
			}
			Sm.fill(dialog.body, parts);
		}
		var docBar = documents.length ? el("div", { "class": "sm-doc-bar" }, [el("span", { "class": "sm-muted", text: "분석·설계 문서" })]
			.concat(documents.map(function (one, index) {
				return button(one.name, function () { showDocument(index); }, "plain");
			})))
			: isActive(run) ? el("p", { "class": "sm-muted sm-doc-bar", text: "분석 중입니다. 문서가 만들어지면 여기에 단추로 보입니다." }) : null;

		/** 보조 칸. '지금 할 일'이 먼저 보이게 접어 둔다 */
		function auxiliary(title, children, stateOf) {
			var key = requestId + "|" + title;
			var panel = el("section", { "class": "ai-panel", "aria-label": title }, [el("div", { "class": "sm-step-head" }, [el("h3", { text: title })])].concat(children));
			return { node: panel, fold: Sm.foldable(panel, closedOf[key] !== false, stateOf, function (closed) { closedOf[key] = closed; }) };
		}

		var columns = auxiliary("요청서와 문서", [docBar, left], function () { return documents.length ? { text: "분석·설계 문서 " + documents.length + "건" } : null; }).node;

		/* ---------- 질문 ---------- */
		var questionBody = el("div", {}, view.feedback.map(function (one) {
			return el("div", { "class": "sm-field" }, [
				el("div", { "class": "sm-muted", text: (one.itemId || "요청 전체") + " · " + Sm.time(one.askedAt) }),
				el("div", { "class": "sm-pre", text: one.question }),
				el("div", { "class": one.answer ? "sm-pre sm-note" : "sm-muted", text: one.answer ? "답변: " + one.answer : "답변을 기다립니다." })]);
		}));
		var questions = auxiliary("현업에게 질문", [questionBody], function () {
			var asked = view.feedback.filter(function (one) { return !one.answer; }).length;
			return asked ? { text: "답변을 기다리는 질문 " + asked + "건" } : needed && needed.length ? { text: "물어볼 것 " + needed.length + "건", need: true }
				: unsent && unsent.length ? { text: "분석이 남긴 질문 " + unsent.length + "건 · 묻지 않아도 됩니다" } : view.feedback.length ? { text: "보낸 질문 " + view.feedback.length + "건" } : null;
		});
		if (canAsk) {
			itemSelect = el("select", { "aria-label": "질문할 항목" }, [el("option", { value: "", text: "요청 전체" })].concat(view.content.items.map(function (item) {
				return el("option", { value: item.id, text: item.id + " " + (item.name || "") });
			})));
			question = el("textarea", { rows: 3, maxlength: 4000, "aria-label": "질문",
				placeholder: "질문을 적으십시오. 위 요청서에서 글을 드래그해 고르면 [고른 글 가져오기]로, 문서 창에서는 [고른 글을 질문 칸에 넣기]로 옮길 수 있습니다." });
			var take = button("고른 글 가져오기", function () {
				if (!picked) {
					Sm.toast("먼저 위의 요청서에서 글을 드래그해 골라 주십시오.");
					return;
				}
				question.value = (question.value ? question.value + "\n" : "") + "\"" + picked + "\" ";
				question.focus();
			}, "link");
			columns.addEventListener("mouseup", function () {
				var chosen = String(window.getSelection()).trim();
				if (chosen) {
					picked = chosen.slice(0, 500);
				}
			});
			var polish = button("쉬운 말로 바꾸기", function () {
				if (!question.value.trim()) {
					Sm.toast("바꿀 질문을 입력해 주십시오.");
					return;
				}
				polish.disabled = true;
				// 질문 번호([Q-01])는 다음 분석이 답을 그 질문에 잇는 표시라 잃으면 안 된다.
				// 번호가 맨 앞에 하나뿐이면 떼었다가 다시 붙이고, 여럿이면 둔 채로 다듬고 빠진 번호가 있으면 바꾸지 않는다
				var original = question.value;
				var tags = original.match(SPEC_QUESTION_TAGS) || [];
				var lead = tags.length === 1 ? (original.match(SPEC_QUESTION_TAG) || [""])[0] : "";
				Sm.api("POST", Sm.requestPath(requestId, "/feedback/polish"), { itemId: itemSelect.value, question: original.slice(lead.length) }).then(function (result) {
					var changed = String((typeof result.question === "string" ? result.question : result.question && result.question.question) || "").trim();
					if (!changed) {
						return;
					}
					if (lead) {
						changed = lead + changed.replace(SPEC_QUESTION_TAG, "");
					}
					var lost = tags.filter(function (tag) { return changed.indexOf(tag) < 0; });
					if (lost.length) {
						Sm.toast("바꾼 질문에서 질문 번호(" + lost.join(", ") + ")가 빠져 바꾸지 않았습니다. 질문을 하나씩 다듬어 주십시오.");
						return;
					}
					question.value = changed;
					Sm.toast("바꾼 질문을 확인한 뒤 보내십시오.");
				}).catch(Sm.fail).then(function () { polish.disabled = false; });
			}, "optional");
			var send = button("질문 보내기", function () {
				if (!question.value.trim()) {
					Sm.toast("질문을 입력해 주십시오.");
					return;
				}
				act("/feedback", { itemId: itemSelect.value || null, question: question.value }, "질문을 보냈습니다.", send);
			}, "plain");
			questionBody.appendChild(el("div", { "class": "sm-row" }, [itemSelect, take]));
			questionBody.appendChild(question);
			questionBody.appendChild(el("div", { "class": "sm-actions" }, [polish, send]));
			questionBody.appendChild(specQuestionList(specQuestions(documents), view.feedback, question, busy));
			if (busy) {
				[itemSelect, take, question, polish, send].forEach(function (control) { control.disabled = true; });
			}
		} else if (!view.feedback.length) {
			questions = { node: null };
		}

		var helping = scope === "ops" && view.ops && ["REVIEW", "FEEDBACK", "CONFIRM_WAIT", "CONFIRMED"].indexOf(request.status) >= 0;
		var decidedBox = el("div", {});
		var planBox = el("div", {});
		// 도우미는 다른 화면과 같이 오른쪽에 둔다
		Sm.fill(detailBox, helping ? [head, el("div", { "class": "sm-review-split" }, [el("div", {}, [decidedBox, planBox, columns, questions.node]), el("div", { "class": "sm-review-side" }, [helperBox])])]
			: [head, columns, questions.node]);
		if (helping && view.analysis === "CURRENT" && !busy) {
			DstoneSmScreen.plan(requestId).then(function (plan) {
				if (selected === requestId && plan) {
					Sm.fill(planBox, DstoneSmScreen.panels(plan, "현업에게도 그대로 보입니다. 이상한 것만 물어보세요.",
						question ? { label: "현업에게 묻기", run: function (text) { askAboutDecided({ text: text }); },
							pick: function (where) { intoQuestion(where + ": "); } } : null));
				}
			}).catch(function () {
				if (selected === requestId) {
					Sm.fill(planBox, el("div", { "class": "sm-note", text: "만들 화면을 읽지 못했습니다. 화면을 새로 고쳐 주세요." }));
				}
			});
		}
		if (helping) {
			showDecided(requestId, decidedBox, question ? function (one) { askAboutDecided(one); } : null);
			// 지금 요청 내용으로 분석하기 전에는 도우미 점검보다 [검토용 분석 시작]이 먼저다. 분석이 점검까지 한다
			var canAnalyze = !waiting && ["REVIEW", "FEEDBACK", "CONFIRM_WAIT"].indexOf(request.status) >= 0;   // [검토용 분석 시작]이 보이는 때와 같다
			var first = !canAnalyze || view.analysis === "CURRENT" ? null : busy
				? "검토용 분석이 도는 중입니다. 분석이 점검까지 합니다."
				: "먼저 위의 [" + (view.analysis === "NONE" ? "검토용 분석 시작" : "다시 분석") + "]을 눌러 주세요. 분석이 점검까지 하고, 현업에게 보낼 질문도 함께 모아 드립니다.";
			var onQuestion = question ? intoQuestion : null;
			startHelper(requestId, first, onQuestion, drawTodo, drawTodo ? function (decision, text) {
				fixWithCheck(requestId, run, { decision: decision, text: text });
				return false;
			} : null);
		}
		if (isActive(run)) {
			watch(requestId, run.status);
		}

		/** 질문 칸에 글을 이어 넣는다. 보내는 것은 사람이다 */
		function intoQuestion(text) {
			var box = detailBox.querySelector("textarea[aria-label='질문']");
			if (!box || box.disabled) {
				Sm.toast("지금은 질문을 넣을 수 없습니다. 실행이 끝난 뒤에 다시 눌러 주세요.");
				return;
			}
			questions.fold.set(false);
			box.value = box.value ? box.value + "\n" + text : text;
			box.scrollIntoView({ behavior: "smooth", block: "center" });
			box.focus();
			box.classList.add("sm-flash-input");
			setTimeout(function () { box.classList.remove("sm-flash-input"); }, 1600);
			Sm.toast("질문 칸에 넣었습니다. 확인한 뒤 [질문 보내기]를 눌러 주세요.");
		}

		function askAboutDecided(one) {
			intoQuestion("요청서에는 없지만 다음과 같이 하려고 합니다. 괜찮으신가요?\n" + one.text);
		}
	}

	/** 분석 문서를 고치며 정한 것. 요청한 사람은 모를 수 있어 확정을 요청하기 전에 보인다 */
	function showDecided(requestId, target, ask) {
		Sm.api("GET", Sm.requestPath(requestId, "/decided")).then(function (result) {
			if (selected === requestId && (result.items || []).length) {
				Sm.fill(target, el("div", { "class": "ai-panel" }, [Sm.decidedList("요청서에 없던 결정", "분석 문서를 고치며 정한 것이라 요구 명세에 들어 있습니다. 요청한 사람은 아직 모를 수 있으니, 애매하면 현업에게 물어보세요.",
					result.items, ask ? { label: "현업에게 묻기", run: ask } : null)]));
			}
		}).catch(function () {
			if (selected === requestId) {
				Sm.fill(target, el("div", { "class": "sm-note", text: "요청서에 없던 결정을 읽지 못했습니다. 화면을 새로 고쳐 주세요." }));
			}
		});
	}

	/* ---------- 도우미 ---------- */

	/**
	 * 이 화면의 도우미는 현업에게 무엇을 물을지, 확정을 요청해도 되는지를 돕는다. 분석 문서도 읽지만 고치지 않는다.
	 * 점검이 권한 글은 [이 내용으로 문서 고치기]로 의견 칸에 옮긴다. 문서를 고치는 도우미(수정 제안, 의견 초안)는 의견 칸과 결정이 있는 [분석 문서 고치기] 화면에 있고, 대화도 따로다.
	 */
	function startHelper(requestId, first, onQuestion, drawTodo, onOpinion) {
		DstoneSmAssist.init(helperBox, { requestId: requestId, first: first, onQuestion: onQuestion, onOpinion: onOpinion,
			opinionLabel: FIX_WITH_CHECK, opinionHelp: "누르면 이 글이 의견 칸에 들어간 화면이 열립니다. 거기서 읽고 고친 뒤 보냅니다.",
			onView: function (seen) {
				if (drawTodo) {
					drawTodo(seen && seen.openOpinion);
				}
			} });
		DstoneSmAssist.refresh();
	}

	var FIX_WITH_CHECK = "이 내용으로 문서 고치기";

	/** 점검이 권한 글을 가지고 문서를 고치는 화면으로 간다. 보내는 것은 그 화면에서 사람이 한다 */
	function fixWithCheck(requestId, run, opinion) {
		Sm.carryOpinion(run.executionId, opinion);
		location.href = runUrl(requestId, run);
	}

	/* ---------- 요구 명세의 질문 ---------- */

	/** 분석이 질문을 적는 문서와 질문 앞에 붙이는 번호 표시. 고객 화면(sm-list.js)은 이 표시를 떼고 보인다 */
	var SPEC_DOCUMENT = "01.customer_requirement.md";
	var SPEC_QUESTION_TAG = /^\[Q-\d+\]\s*/;
	var SPEC_QUESTION_TAGS = /\[Q-\d+\]/g;

	/**
	 * 검토용 분석의 요구 명세에서 '결정 필요 사항' 표의 질문을 읽는다. [{id, text, fallback}]
	 * 표 칸은 머리글 이름(ID, 질문, 기본안)으로 찾는다
	 */
	function specQuestions(documents) {
		var spec = (documents || []).filter(function (one) { return one.name === SPEC_DOCUMENT; })[0];
		var found = [];
		var open = false;
		var header = null;
		String(spec ? spec.text : "").split(/\r?\n/).forEach(function (line) {
			if (/^#{1,6}\s/.test(line)) {
				open = /결정\s*필요/.test(line);
				header = null;
				return;
			}
			if (!open || !/^\|/.test(line)) {
				return;
			}
			var cells = line.trim().replace(/^\||\|$/g, "").split("|").map(function (cell) { return plain(cell.trim()); });
			if (!header) {
				header = cells;
				return;
			}
			var row = {};
			header.forEach(function (name, i) { row[name] = cells[i] || ""; });
			if (/^Q-\d+$/.test(row.ID || "")) {
				found.push({ id: row.ID, text: row["질문"] || "", fallback: row["기본안"] || "" });
			}
		});
		return found;
	}

	/** 문서 템플릿이 HTML 문자로 바꿔 둔 글(&quot; 등)을 원래 글자로 */
	function plain(text) {
		var box = document.createElement("textarea");
		box.innerHTML = text;
		return box.value;
	}

	/**
	 * 요구 명세의 질문을 한 줄씩 보이고, 현업에게 물을 것은 [질문 칸에 넣기]로 초안을 채운다.
	 * 보내지 않은 질문은 설계 승인에서 기본안으로 정하므로, 업무 판단이 필요한 것은 여기서 현업에게 묻는다
	 */
	/** 아직 현업에게 보내지 않은 질문. 보낸 질문에는 [Q-01] 같은 번호가 남는다 */
	function unsentQuestions(list, feedback) {
		return list.filter(function (one) {
			return !feedback.some(function (sent) { return String(sent.question || "").indexOf("[" + one.id + "]") >= 0; });
		});
	}

	/** 질문 칸에 덧붙인다. 여러 질문을 한 번에 보낼 수 있게 이미 적은 글은 지우지 않는다 */
	function putQuestion(one, box) {
		if (box.value.indexOf("[" + one.id + "]") >= 0) {
			Sm.toast(one.id + "는 이미 질문 칸에 있습니다.");
			return;
		}
		var draft = "[" + one.id + "] " + one.text + (one.fallback ? "\n정하지 않으시면 '" + one.fallback + "'(으)로 진행합니다." : "");
		box.value = box.value.trim() ? box.value.replace(/\s+$/, "") + "\n\n" + draft : draft;
		box.scrollIntoView({ behavior: "smooth", block: "center" });
		box.focus();
		Sm.toast("질문 칸 끝에 넣었습니다. 확인한 뒤 [질문 보내기]를 눌러 주세요.");
	}

	function specQuestionList(list, feedback, box, busy) {
		if (!list.length) {
			return el("span", {});
		}
		return el("div", { "class": "sm-field" }, [
			el("div", { "class": "sm-muted", text: "분석이 만든 질문 " + list.length + "건 · 현업이 정해야 할 것은 칸에 넣어 보내 주세요. 보내지 않은 질문은 설계 승인에서 기본안으로 정합니다." }),
			unsentQuestions(list, feedback).length > 1 ? button("보내지 않은 질문 모두 넣기", function () {
				unsentQuestions(list, feedback).forEach(function (one) { putQuestion(one, box); });
			}, "plain", busy) : null,
			el("ul", { "class": "sm-check-list" }, list.map(function (one) {
				return el("li", {}, [el("span", { text: one.id + " · " + one.text + (one.fallback ? " · 기본안: " + one.fallback : "") + "  " }),
					unsentQuestions([one], feedback).length === 0 ? el("span", { "class": "sm-tag", text: "보냄" }) : button("질문 칸에 넣기", function () { putQuestion(one, box); }, "link", busy)]);
			}))]);
	}

	function userSelect(id, users, current) {
		var select = el("select", { id: id }, users.map(function (user) {
			return el("option", { value: user.userId, text: user.userName });
		}));
		if (current) {
			select.value = current;
		}
		return select;
	}

	/** [이름, 내용을 만드는 함수] 목록을 탭으로 보여 준다. start는 처음 펼칠 탭(기본 0), scrollClass는 내용 칸의 높이 제한 */
	function tabs(list, start, scrollClass) {
		var body = el("div", { "class": scrollClass || "sm-scroll" });
		var buttons = list.map(function (one, index) {
			return button(one[0], function () { show(index); }, "plain");
		});
		function show(index) {
			buttons.forEach(function (node, i) {
				node.className = i === index ? "kn-plain sm-tab-on" : "kn-plain";
				node.setAttribute("aria-pressed", i === index ? "true" : "false");
			});
			Sm.fill(body, list[index][1]());
		}
		show(start || 0);
		return el("div", {}, [el("div", { "class": "sm-tabs" }, buttons), body]);
	}

})();
