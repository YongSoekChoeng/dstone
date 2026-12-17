/**
 * 전산 쪽 화면 세 개(현업요청 검토, 설계, 개발)입니다. HTML의 #sm-app data-scope(ops / design / dev)로 구분합니다.
 * 위에는 처리할 목록, 아래에는 고른 요청의 상세를 둡니다. 설계·개발의 승인은 실행 화면(sm/run.html)에서 합니다.
 * 현업요청 검토 화면의 도우미는 하나입니다. 검토용 분석이 끝나면 그 실행의 도우미로 바뀝니다(startHelper).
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
		ops: [["목록에서 '처리 필요' 표시가 있는 요청 번호를 눌러 주세요.",
			"요청서를 읽고, 궁금하면 아래 도우미에게 묻거나 [검토용 분석 시작]으로 영향도를 먼저 확인해 주세요.",
			"모자란 내용은 '현업에게 질문'으로 물어봅니다.",
			"내용이 충분하면 [현업에 확정 요청]을 눌러 주세요.",
			"현업이 확정하면 설계자와 개발자를 고르고 [설계 시작]을 눌러 주세요."], "일이 크면 [작업 나누기]로 여러 단계로 나눌 수 있습니다."],
		design: [["목록에서 '처리 필요' 표시가 있는 요청 번호를 눌러 주세요.",
			"[결정하러 가기]를 눌러 실행 화면에서 문서를 확인합니다.",
			"실행 화면의 도우미에게 점검을 부탁한 뒤, 결정을 골라 보내 주세요."], "실행 중인 요청은 끝날 때까지 기다리면 화면이 저절로 바뀝니다."],
		dev: [["목록에서 '처리 필요' 표시가 있는 요청 번호를 눌러 주세요.",
			"[결정하러 가기]를 눌러 실행 화면에서 개발 결과를 확인합니다.",
			"실행 화면의 도우미에게 직접 확인할 순서를 물어본 뒤, 승인하거나 의견을 적어 재개발을 보내 주세요."], "개발 결과 파일은 실행 화면의 '개발 결과 받기'에서 내려받습니다."]
	};
	var RUN_STATUS = { QUEUED: "대기 중", RUNNING: "실행 중", WAITING_APPROVAL: "승인 대기", PAUSED: "일시정지", DONE: "완료", FAILED: "실패",
		CANCELLED: "취소됨", UNKNOWN: "확인할 수 없음" };

	var ANALYSIS_NOTICE = { NONE: "아직 검토용 분석을 하지 않았습니다.", STALE: "분석한 뒤에 요청 내용이 바뀌었습니다." };

	var app, scope, options, listBox, detailBox;
	var helperBox = el("div", {});   // 상세를 다시 그려도 도우미 창은 같은 자리를 쓴다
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
		if (run.reviewReason) {
			return (run.runType === "REVIEW" ? "검토용 분석" : "설계·개발") + " · 리뷰 불통과";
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
							todo ? button("처리하기", function () { open(row.requestId); }, null) : null])]);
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

		if (run) {
			var box = el("div", { "class": run.status === "FAILED" ? "sm-warn" : "sm-note" }, [
				el("div", { "class": "sm-between" }, [el("div", {}, [el("span", { text: runText(run) + " " }), approvalTag(run), runId(run)]),
					el("a", { "class": "cs-btn", href: runUrl(requestId, run), text: run.status !== "WAITING_APPROVAL" || !run.canAct ? "실행 화면 열기" : run.runType === "MAIN" ? "결정하러 가기" : "분석 문서 고치기" })]),
				run.errorMessage ? el("div", { "class": "sm-pre sm-muted", text: run.errorMessage }) : null,
				run.runType === "MAIN" && run.status === "WAITING_APPROVAL" && !run.canAct && run.pendingRole
					? el("div", { "class": "sm-muted", text: waitingText(run.pendingRole, request) }) : null,
				run.reviewReason ? Sm.reviewBox(run, {
					write: function () { location.href = runUrl(requestId, run); },
					sent: function () { loadList().then(function () { return open(requestId, true); }); }
				}) : null,
				run.runType === "REVIEW" && run.status === "WAITING_APPROVAL" && run.canAct && !run.reviewReason
					? el("div", { "class": "sm-muted", text: "분석 문서(요구 명세, 영향도분석서)가 준비되었습니다. 오른쪽 도우미가 점검하고 고칠 곳은 바로 [반영]합니다. "
						+ "어디를 고칠지 의견으로 정해야 하면 [분석 문서 고치기]에서 보냅니다. 고친 내용은 설계에 이어집니다." }) : null]);
			head.appendChild(box);
		}

		if (busy) {
			head.appendChild(el("div", { "class": "sm-note", role: "status", text: "실행 중에는 바꿀 수 없습니다. 끝나거나 결정을 기다리면 이 화면이 자동으로 바뀝니다." }));
		}

		// 현업의 답이나 확정을 기다리는 동안에는 바꾸는 단추를 보이지 않는다(서버도 거절한다). 관리자는 그대로 처리한다
		var waiting = !options.admin && ["FEEDBACK", "CONFIRM_WAIT"].indexOf(request.status) >= 0;
		if (scope === "ops" && view.ops && waiting) {
			head.appendChild(el("div", { "class": "sm-note", role: "status", text: (request.status === "FEEDBACK" ? "현업의 답변" : "현업의 확정")
				+ "을 기다리고 있어 바꿀 수 없습니다. 현업이 처리하면 다시 할 수 있습니다." }));
		}

		// 검토 단계의 작업 순서. 지금 할 일 하나만 크게, 나머지는 흐리게 둔다
		if (scope === "ops" && view.ops && ["REVIEW", "FEEDBACK", "CONFIRM_WAIT", "CONFIRMED"].indexOf(request.status) >= 0) {
			var analyzedNow = view.analysis === "CURRENT";
			var at = request.status === "CONFIRMED" ? 4 : request.status === "CONFIRM_WAIT" ? 3 : request.status === "FEEDBACK" ? 2 : analyzedNow ? 2 : 1;
			var nowText = run && run.reviewReason && request.status === "REVIEW" ? "분석 리뷰에서 고칠 것이 나왔습니다. 아래 내용을 읽고 고치면 리뷰를 다시 받고 영향도 분석으로 이어집니다."
				: request.status === "CONFIRMED" ? "설계자와 개발자를 고르고 [설계 시작]을 누르세요."
				: request.status === "CONFIRM_WAIT" ? "현업이 확정하기를 기다립니다. 확정하면 [설계 시작]을 할 수 있습니다."
				: request.status === "FEEDBACK" ? "현업이 질문에 답하기를 기다립니다. 답이 오면 요청서에 반영됩니다."
				: busy ? "검토용 분석이 도는 중입니다. 끝나면 분석 결과를 읽어 보세요."
				: analyzedNow ? "분석 문서를 읽고 오른쪽 도우미에게 점검을 받으세요. 문서가 틀렸으면 고치고, 현업이 정할 것은 질문으로 보내고, 둘 다 없으면 [현업에 확정 요청]을 누르세요."
				: "요청서를 읽은 뒤 [검토용 분석 시작]을 누르세요. 요청 내용이 바뀌었다면 다시 눌러야 합니다.";
			head.appendChild(el("div", { "class": "sm-work-steps" }, [
				el("p", { "class": "sm-work-now", text: "지금 할 일: " + nowText }),
				Sm.steps(["요청서 읽기", "검토용 분석", "질문·답변", "확정 요청", "설계 시작"], at),
				el("span", { "class": "sm-muted", text: "검토용 분석은 설계 전에 영향 범위를 미리 보는 단계이고, 질문·답변은 현업과 주고받습니다." })]));
		}

		if (scope === "ops" && view.ops) {
			var reviewing = !waiting && ["REVIEW", "FEEDBACK", "CONFIRM_WAIT"].indexOf(request.status) >= 0;
			var actions = el("div", { "class": "sm-actions" });
			// 지금 요청 내용을 분석하기 전에는 [검토용 분석 시작]을 대표 단추로 둔다
			var analyzed = view.analysis === "CURRENT";
			// 리뷰 불통과일 때 할 일은 위의 불통과 카드 하나다
			var reviewFailed = !!(run && run.reviewReason);
			if (reviewing) {
				var start = button("검토용 분석 시작", function () {
					Sm.confirmBox("검토용 분석 시작", ["지금 요청 내용으로 영향도 분석까지 실행합니다. 몇 분 걸립니다.",
						"앞서 만든 분석 문서가 있으면 이어받아 달라진 부분만 맞춥니다.", "설계로 넘어가지는 않습니다. 끝나면 이 화면에서 분석 문서를 볼 수 있습니다."], "분석 시작").then(function (ok) {
						if (ok) {
							act("/review-run", {}, "검토용 분석을 시작했습니다.", start);
						}
					});
				}, analyzed || reviewFailed ? "plain" : null, busy);
				actions.appendChild(start);
			}
			if (request.status === "REVIEW") {
				var ask = button("현업에 확정 요청", function () {
					if (analyzed) {
						Sm.confirmBox("현업에 확정 요청", ["현업에게 지금 내용으로 확정해 달라고 요청합니다.", "현업이 확정하면 설계자와 개발자를 골라 [설계 시작]을 할 수 있습니다."], "확정 요청").then(function (ok) {
							if (ok) {
								act("/confirm-request", {}, "확정을 요청했습니다.", ask);
							}
						});
						return;
					}
					Sm.promptBox("분석 없이 확정 요청", [ANALYSIS_NOTICE[view.analysis], "그래도 확정을 요청하시려면 사유를 적어 주십시오. 요청 이력에 남습니다."],
						"예: 화면 문구만 바꾸는 요청이라 분석이 필요 없습니다.", "확정 요청").then(function (reason) {
						if (reason) {
							act("/confirm-request", { reason: reason }, "확정을 요청했습니다.", ask);
						}
					});
				}, analyzed ? null : "plain", busy);
				actions.appendChild(ask);
				if (!analyzed && !busy && !reviewFailed) {
					head.appendChild(el("div", { "class": "sm-warn", text: ANALYSIS_NOTICE[view.analysis] + " [검토용 분석 시작]으로 확인한 뒤 확정을 요청하십시오." }));
				}
			}
			if (reviewing || request.status === "CONFIRMED") {
				actions.appendChild(button("작업 나누기", function () { DstoneSmSplit.open(requestId, text, view.attachments); }, "plain", busy));
				actions.appendChild(button("진행하지 않음", function () {
					Sm.promptBox("진행하지 않음", ["이 요청을 진행하지 않고 끝냅니다. 적은 사유는 현업에게 보입니다."], "진행하지 않는 사유", "진행하지 않음").then(function (note) {
						if (note) {
							act("/reject", { note: note }, "반려했습니다.");
						}
					});
				}, "link", busy));
			}
			head.appendChild(actions);

			var restart = (request.status === "DESIGN" || request.status === "DEVELOP") && run && run.runType === "MAIN"
				&& ["FAILED", "CANCELLED", "UNKNOWN"].indexOf(run.status) >= 0;
			if (request.status === "CONFIRMED" || restart) {
				var architect = userSelect("sm-architect", options.architects, request.architectId);
				var developer = userSelect("sm-developer", options.developers, request.developerId);
				var begin = button("설계 시작", function () {
					Sm.confirmBox("설계 시작", ["확정한 요청서로 설계를 처음부터 실행합니다.",
						"결정은 설계자(" + (architect.selectedOptions[0] ? architect.selectedOptions[0].text : "-") + ")와 개발자(" + (developer.selectedOptions[0] ? developer.selectedOptions[0].text : "-") + ")가 합니다."], "설계 시작").then(function (ok) {
						if (ok) {
							act("/main-run", { architectId: architect.value, developerId: developer.value }, "설계를 시작했습니다.", begin);
						}
					});
				}, null, busy || !options.architects.length || !options.developers.length);
				head.appendChild(el("div", { "class": "sm-note sm-row" }, [el("label", { "for": "sm-architect", text: "설계자" }), architect,
					el("label", { "for": "sm-developer", text: "개발자" }), developer, begin]));
			}
		}

		/* ---------- 왼쪽: 요청서, 대화, 이력 ---------- */
		var left = tabs([
			["요청서", function () { return Sm.markdown(text); }],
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
				return [one.name, function () { return Sm.markdown(one.text); }];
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

		var columns = el("div", { "class": "ai-panel" }, [docBar, left]);

		/* ---------- 질문 ---------- */
		var questions = el("div", { "class": "ai-panel" }, [el("h3", { text: "현업에게 질문" })].concat(view.feedback.map(function (one) {
			return el("div", { "class": "sm-field" }, [
				el("div", { "class": "sm-muted", text: (one.itemId || "요청 전체") + " · " + Sm.time(one.askedAt) }),
				el("div", { "class": "sm-pre", text: one.question }),
				el("div", { "class": one.answer ? "sm-pre sm-note" : "sm-muted", text: one.answer ? "답변: " + one.answer : "답변을 기다립니다." })]);
		})));
		if (scope === "ops" && view.ops && !waiting && ["REVIEW", "FEEDBACK", "CONFIRM_WAIT"].indexOf(request.status) >= 0) {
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
			}, "plain");
			var send = button("질문 보내기", function () {
				if (!question.value.trim()) {
					Sm.toast("질문을 입력해 주십시오.");
					return;
				}
				act("/feedback", { itemId: itemSelect.value || null, question: question.value }, "질문을 보냈습니다.", send);
			});
			questions.appendChild(el("div", { "class": "sm-row" }, [itemSelect, take]));
			questions.appendChild(question);
			questions.appendChild(el("div", { "class": "sm-actions" }, [polish, send]));
			questions.appendChild(specQuestionList(specQuestions(documents), view.feedback, question, busy));
			if (busy) {
				[itemSelect, take, question, polish, send].forEach(function (control) { control.disabled = true; });
			}
		} else if (!view.feedback.length) {
			questions = null;
		}

		var helping = scope === "ops" && view.ops && ["REVIEW", "FEEDBACK", "CONFIRM_WAIT", "CONFIRMED"].indexOf(request.status) >= 0;
		// 도우미는 다른 화면과 같이 오른쪽에 둔다
		Sm.fill(detailBox, helping ? [head, el("div", { "class": "sm-review-split" }, [el("div", {}, [columns, questions]), el("div", { "class": "sm-review-side" }, [helperBox])])]
			: [head, columns, questions]);
		if (helping) {
			// 지금 요청 내용으로 분석하기 전에는 도우미 점검보다 [검토용 분석 시작]이 먼저다. 분석 뒤에 점검해야 요구 명세와 영향도분석서까지 대조한다
			var canAnalyze = !waiting && ["REVIEW", "FEEDBACK", "CONFIRM_WAIT"].indexOf(request.status) >= 0;   // [검토용 분석 시작]이 보이는 때와 같다
			var first = !canAnalyze || view.analysis === "CURRENT" ? null : busy
				? "검토용 분석이 도는 중입니다. 분석이 끝난 뒤에 점검하면 요구 명세와 영향도분석서까지 대조해 드립니다."
				: "먼저 위의 [검토용 분석 시작]을 눌러 주세요. 분석이 끝난 뒤에 점검하면 요구 명세와 영향도분석서까지 대조하고, 현업에게 보낼 질문을 한 번에 모을 수 있습니다.";
			var onQuestion = question ? function (text) {
				var box = detailBox.querySelector("textarea[aria-label='질문']");
				if (!box || box.disabled) {
					Sm.toast("지금은 질문을 넣을 수 없습니다. 실행이 끝난 뒤에 다시 눌러 주세요.");
					return;
				}
				box.value = box.value ? box.value + "\n" + text : text;
				box.scrollIntoView({ behavior: "smooth", block: "center" });
				box.focus();
				box.classList.add("sm-flash-input");
				setTimeout(function () { box.classList.remove("sm-flash-input"); }, 1600);
				Sm.toast("질문 칸에 넣었습니다. 확인한 뒤 [질문 보내기]를 눌러 주세요.");
			} : null;
			// 도우미가 문서를 고치면 문서 창이 새 내용을 보이게 목록만 다시 읽는다(화면을 다시 그리면 적던 질문이 지워진다)
			var onApplied = function () {
				Sm.api("GET", Sm.requestPath(requestId, "/documents")).then(function (latest) {
					documents.splice.apply(documents, [0, documents.length].concat(latest || []));
				}).catch(function () { });
			};
			startHelper(requestId, run, first, onQuestion, onApplied);
		}
		if (isActive(run)) {
			watch(requestId, run.status);
		}
	}

	/* ---------- 도우미 ---------- */

	/**
	 * 도우미는 이 화면에 하나만 둔다.
	 * 검토용 분석이 끝나 문서를 고칠 수 있으면 그 실행의 도우미로 붙인다. 분석 문서를 점검해 [반영]하고 질문 초안도 만든다.
	 * 실행 화면의 도우미와 같은 대화라서, [분석 문서 고치기]로 옮겨 가도 이어진다.
	 * 그 밖의 때(분석 전, 분석 중, 그 승인에 도우미가 없을 때)는 요청서를 점검하는 도우미다.
	 */
	function startHelper(requestId, run, first, onQuestion, onApplied) {
		var request = { requestId: requestId, first: first, onQuestion: onQuestion };
		if (!isFixable(run) || !run.canAct) {
			DstoneSmAssist.init(helperBox, request);
			DstoneSmAssist.refresh();
			return;
		}
		var assistPath = Sm.requestPath(requestId, "/runs/" + encodeURIComponent(run.executionId) + "/assist");
		Sm.api("GET", assistPath).then(function (found) {
			if (selected !== requestId) {
				return;
			}
			if (!found || !found.active) {
				DstoneSmAssist.init(helperBox, request);
				DstoneSmAssist.refresh();
				return;
			}
			DstoneSmAssist.init(helperBox, { requestId: requestId, executionId: run.executionId, reviewRun: true, first: first, onQuestion: onQuestion,
				onApplied: onApplied,
				onOpinion: function (decision, text, stepId) { return handOpinion(requestId, run, decision, text, stepId); },
				opinionHelp: "[의견에 넣기]를 누르면 [분석 문서 고치기] 화면으로 옮겨 가 의견 칸에 넣어 둡니다. 보내는 것은 그 화면에서 합니다." });
			DstoneSmAssist.refresh();
		}).catch(function () {
			DstoneSmAssist.init(helperBox, request);
			DstoneSmAssist.refresh();
		});
	}

	/** 도우미의 의견 초안을 실행 화면의 의견 칸(그 화면이 탭에 남겨 두는 입력)에 넣고 그 화면으로 간다 */
	function handOpinion(requestId, run, decision, text, stepId) {
		var key = "sm-run|" + run.executionId + "|" + (stepId || "");
		var saved = null;
		try {
			saved = JSON.parse(sessionStorage.getItem(key));
		} catch (e) {
			saved = null;
		}
		saved = saved || { choice: null, comment: "", answers: {} };
		saved.comment = saved.comment && saved.comment.trim() ? saved.comment.trim() + "\n\n" + text : text;
		if (decision) {
			saved.choice = decision;
		}
		try {
			sessionStorage.setItem(key, JSON.stringify(saved));
		} catch (e) {
			Sm.toast("의견을 옮기지 못했습니다. [복사]해서 [분석 문서 고치기] 화면의 의견 칸에 붙여 넣어 주세요.");
			return false;
		}
		location.href = runUrl(requestId, run);
		return false;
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
	function specQuestionList(list, feedback, box, busy) {
		if (!list.length) {
			return el("span", {});
		}
		function asked(id) {
			return feedback.some(function (one) { return String(one.question || "").indexOf("[" + id + "]") >= 0; });
		}
		/** 질문 칸에 덧붙인다. 여러 질문을 한 번에 보낼 수 있게 이미 적은 글은 지우지 않는다 */
		function put(one) {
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
		return el("div", { "class": "sm-field" }, [
			el("div", { "class": "sm-muted", text: "분석이 만든 질문 " + list.length + "건 · 현업이 정해야 할 것은 칸에 넣어 보내 주세요. 보내지 않은 질문은 설계 승인에서 기본안으로 정합니다." }),
			el("ul", { "class": "sm-check-list" }, list.map(function (one) {
				return el("li", {}, [el("span", { text: one.id + " · " + one.text + (one.fallback ? " · 기본안: " + one.fallback : "") + "  " }),
					asked(one.id) ? el("span", { "class": "sm-tag", text: "보냄" }) : button("질문 칸에 넣기", function () { put(one); }, "link", busy)]);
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
				node.className = i === index ? "" : "kn-plain";
				node.setAttribute("aria-pressed", i === index ? "true" : "false");
			});
			Sm.fill(body, list[index][1]());
		}
		show(start || 0);
		return el("div", {}, [el("div", { "class": "sm-tabs" }, buttons), body]);
	}

})();
