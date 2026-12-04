/**
 * 전산 쪽 화면 세 개(현업요청 검토, 설계, 개발)입니다. HTML의 #sm-app data-scope(ops / design / dev)로 구분합니다.
 * 위에는 처리할 목록, 아래에는 고른 요청의 상세를 둡니다. 설계·개발의 승인은 실행 화면(sm/run.html)에서 합니다.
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
	var RUN_STATUS = { QUEUED: "대기 중", RUNNING: "실행 중", WAITING_APPROVAL: "승인 대기", PAUSED: "일시정지", DONE: "완료", FAILED: "실패",
		CANCELLED: "취소됨", UNKNOWN: "확인할 수 없음" };

	var ANALYSIS_NOTICE = { NONE: "아직 검토용 분석을 하지 않았습니다.", STALE: "분석한 뒤에 요청 내용이 바뀌었습니다." };

	var app, scope, options, listBox, detailBox;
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
			listBox, detailBox]);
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

	function isActive(run) {
		return !!run && (run.status === "QUEUED" || run.status === "RUNNING");
	}

	function runText(run) {
		if (!run) {
			return "-";
		}
		return (run.runType === "REVIEW" ? "검토용 분석 " : "설계·개발 ") + (RUN_STATUS[run.status] || run.status)
			+ (run.pendingRole && run.runType === "MAIN" ? " (" + (run.pendingRole === "ARCHITECT" ? "설계자" : run.pendingRole === "DEVELOPER" ? "개발자" : run.pendingRole) + " 결정)" : "");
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
			var count = rows.filter(function (row) { return mine(row) && !isActive(row.run); }).length;
			var running = rows.filter(function (row) { return isActive(row.run); }).length;
			clearTimeout(listTimer);
			if (running) {
				listTimer = setTimeout(function () { loadList().catch(function () {}); }, 7000);
			}
			var table = el("table", { "class": "document-list-table" }, [
				el("thead", {}, el("tr", {}, ["요청 번호", "제목", "대상 시스템", "상태", "요청자", "실행 · 실행ID", "마지막 변경"].map(function (name) {
					return el("th", { text: name });
				}))),
				el("tbody", {}, rows.map(function (row) {
					var busy = isActive(row.run);
					var marks = [row.requestId === selected ? "wa-selected" : "", busy ? "sm-row-running" : ""].join(" ").trim();
					return el("tr", { "class": marks || null }, [
						el("td", {}, button(row.requestId, function () { open(row.requestId); }, "link")),
						el("td", {}, [busy ? el("span", { "class": "sm-tag sm-tag-running", text: RUN_STATUS[row.run.status] })
							: mine(row) ? el("span", { "class": "sm-tag sm-tag-warn", text: "처리 필요" }) : null, " " + row.title]),
						el("td", { text: row.projectName || row.projectId }),
						el("td", {}, [Sm.statusTag(row.status, true), row.openQuestions ? " 질문 " + row.openQuestions : null]),
						el("td", { text: row.requesterName || row.requesterId }),
						el("td", {}, [runText(row.run), runId(row.run)]),
						el("td", { text: Sm.time(row.updatedAt) })]);
				}))]);
			Sm.fill(listBox, el("div", { "class": "ai-panel" }, [
				el("div", { "class": "sm-between" }, [el("h3", { text: "전체 " + result.total + "건 / 이 쪽에서 처리할 것 " + count + "건" + (running ? " / 실행 중 " + running + "건" : "") }),
					button("새로 읽기", function () { loadList().then(function () { if (selected) { open(selected, true); } }).catch(Sm.fail); }, "plain")]),
				rows.length ? el("div", { style: "overflow:auto" }, table) : el("p", { "class": "sm-muted", text: "맡은 요청이 없습니다." }),
				Sm.pager(result.page, result.pages, function (next) {
					page = next;
					loadList().catch(Sm.fail);
				})]));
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

	/* ============================== 작업 나누기(초안) ============================== */

	function splitDialog(requestId) {
		var dialog = Sm.modal("작업 나누기(초안)");
		var current = el("textarea", { rows: 5, maxlength: 4000, "aria-label": "지금 앱에 있는 것",
			placeholder: "예) 로그인은 구현됨. 상품 목록 화면은 있으나 데이터는 예시. 주문 기능과 관리 화면은 없음." });
		var output = el("div", {});
		var make = button("초안 만들기", function () {
			make.disabled = true;
			Sm.fill(output, el("p", { "class": "sm-muted", role: "status", text: "요청서와 첨부를 읽고 나누고 있습니다. 1~2분 걸립니다…" }));
			Sm.api("POST", Sm.requestPath(requestId, "/split-draft"), { current: current.value }).then(function (result) {
				renderSplit(output, result);
			}).catch(function (error) {
				Sm.fill(output, el("p", { "class": "sm-warn", text: error.message }));
			}).then(function () {
				make.disabled = false;
				make.textContent = "다시 만들기";
			});
		});
		Sm.fill(dialog.body, [
			el("p", { "class": "sm-muted", text: "넓은 요청을 단계로 나눠 본 초안입니다. 저장하지 않으며 요청 내용도 바뀌지 않습니다. 빠진 기능이 있을 수 있으니 첨부 화면과 대조해 주십시오." }),
			el("div", { "class": "sm-field" }, [el("label", { text: "지금 앱에 있는 것(적을수록 '다시 만들기'가 줄어듭니다)" }), current]),
			el("div", { "class": "sm-actions" }, make),
			output]);
	}

	function renderSplit(output, result) {
		var draft = result.draft;
		var names = {};
		(draft.features || []).forEach(function (one) { names[one.id] = one; });
		function feature(id) {
			var one = names[id];
			return el("li", { text: one ? one.name + (one.state === "일부" ? " (일부 있음)" : "") + " — " + one.screen : id });
		}
		function section(title, rows) {
			return rows.length ? el("div", { "class": "sm-field" }, [el("h3", { text: title })].concat(rows)) : null;
		}
		var stages = (draft.stages || []).map(function (stage) {
			var features = stage.featureIds || [];
			return el("div", { "class": "sm-field" }, [
				el("b", { text: stage.step + "단계. " + stage.title + " (기능 " + features.length + "개)" }),
				el("ul", {}, features.map(feature)),
				el("div", { "class": "sm-muted", text: "확인 방법: " + stage.check }),
				(stage.after || []).length ? el("div", { "class": "sm-muted", text: "먼저 끝날 단계: " + stage.after.join(", ") + (stage.why ? " — " + stage.why : "") }) : null]);
		});
		var parts = [
			result.problems.length ? el("div", { "class": "sm-warn" }, [el("div", { text: "기계 검사에서 걸린 것" }),
				el("ul", {}, result.problems.map(function (text) { return el("li", { text: text }); }))]) : null,
			section("모든 단계에 걸치는 것", (draft.common || []).map(function (one) {
				return el("p", { text: one.name + " (" + one.firstStage + "단계부터): " + one.detail });
			})),
			section("단계 " + stages.length + "개 · 기능 " + (draft.features || []).length + "개", stages),
			section("만들지 않는 것", (draft.excluded || []).map(function (one) {
				return el("p", { text: (names[one.featureId] ? names[one.featureId].name : one.featureId) + " — " + one.reason });
			})),
			section("현업에게 물을 것", (draft.businessQuestions || []).map(function (one) {
				return el("p", { text: "[" + one.stage + "단계] " + one.text + " (답이 없으면: " + one["default"] + ")" });
			})),
			section("전산 메모", (draft.itNotes || []).map(function (text) { return el("p", { text: text }); }))];
		var body = el("div", {}, parts);
		var copy = button("글로 복사", function () {
			navigator.clipboard.writeText(body.innerText).then(function () { Sm.toast("복사했습니다."); },
				function () { Sm.toast("복사하지 못했습니다. 글을 직접 선택해 주십시오."); });
		}, "plain");
		Sm.fill(output, [el("div", { "class": "sm-actions" }, copy), body]);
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
			Sm.stageBar(request.status),
			request.sendReason ? el("div", { "class": "sm-warn", text: "빈 내용이 있는 채로 보낸 사유: " + request.sendReason }) : null]);

		if (run) {
			var box = el("div", { "class": run.status === "FAILED" ? "sm-warn" : "sm-note" }, [
				el("div", { "class": "sm-between" }, [el("div", {}, [el("span", { text: runText(run) }), runId(run)]),
					el("a", { "class": "cs-btn", href: runUrl(requestId, run), text: run.status !== "WAITING_APPROVAL" || !run.canAct ? "실행 화면 열기" : run.runType === "MAIN" ? "결정하러 가기" : "의견 주고 문서 고치기" })]),
				run.errorMessage ? el("div", { "class": "sm-pre sm-muted", text: run.errorMessage }) : null,
				run.runType === "MAIN" && run.status === "WAITING_APPROVAL" && !run.canAct && run.pendingRole
					? el("div", { "class": "sm-muted", text: waitingText(run.pendingRole, request) }) : null,
				run.runType === "REVIEW" && run.status === "WAITING_APPROVAL" && run.canAct
					? el("div", { "class": "sm-muted", text: "분석 문서가 준비되었습니다. 잘못된 내용이 있으면 [의견 주고 문서 고치기]에서 바로잡으십시오. 고친 내용은 설계에 이어집니다." }) : null]);
			head.appendChild(box);
		}

		if (busy) {
			head.appendChild(el("div", { "class": "sm-note", role: "status", text: "실행 중에는 바꿀 수 없습니다. 끝나거나 결정을 기다리면 이 화면이 자동으로 바뀝니다." }));
		}

		if (scope === "ops" && view.ops) {
			var reviewing = ["REVIEW", "FEEDBACK", "CONFIRM_WAIT"].indexOf(request.status) >= 0;
			var actions = el("div", { "class": "sm-actions" });
			// 지금 요청 내용을 분석하기 전에는 [검토용 분석 시작]을 대표 단추로 둔다
			var analyzed = view.analysis === "CURRENT";
			if (reviewing) {
				var start = button("검토용 분석 시작", function () {
					if (confirm("지금 요청 내용으로 영향도 분석까지 실행합니다. 앞서 만든 분석 문서가 있으면 이어받아 달라진 부분을 맞춥니다. 몇 분 걸립니다. 시작하시겠습니까?")) {
						act("/review-run", {}, "검토용 분석을 시작했습니다.", start);
					}
				}, analyzed ? "plain" : null, busy);
				actions.appendChild(start);
			}
			if (request.status === "REVIEW") {
				var ask = button("현업에 확정 요청", function () {
					if (analyzed) {
						if (confirm("현업에게 지금 내용으로 확정해 달라고 요청합니다.")) {
							act("/confirm-request", {}, "확정을 요청했습니다.", ask);
						}
						return;
					}
					var reason = prompt(ANALYSIS_NOTICE[view.analysis] + "\n그래도 확정을 요청하시려면 사유를 적어 주십시오. 요청 이력에 남습니다.");
					if (reason === null) {
						return;
					}
					if (!reason.trim()) {
						Sm.toast("사유를 적어야 확정을 요청할 수 있습니다.");
						return;
					}
					act("/confirm-request", { reason: reason }, "확정을 요청했습니다.", ask);
				}, analyzed ? null : "plain", busy);
				actions.appendChild(ask);
				if (!analyzed && !busy) {
					head.appendChild(el("div", { "class": "sm-warn", text: ANALYSIS_NOTICE[view.analysis] + " [검토용 분석 시작]으로 확인한 뒤 확정을 요청하십시오." }));
				}
			}
			if (reviewing || request.status === "CONFIRMED") {
				actions.appendChild(button("작업 나누기", function () { splitDialog(requestId); }, "plain", busy));
				actions.appendChild(button("진행하지 않음", function () {
					var note = prompt("진행하지 않는 사유를 적어 주십시오. 현업에게 보입니다.");
					if (note && note.trim()) {
						act("/reject", { note: note }, "반려했습니다.");
					}
				}, "link", busy));
			}
			head.appendChild(actions);

			var restart = (request.status === "DESIGN" || request.status === "DEVELOP") && run && run.runType === "MAIN"
				&& ["FAILED", "CANCELLED", "UNKNOWN"].indexOf(run.status) >= 0;
			if (request.status === "CONFIRMED" || restart) {
				var architect = userSelect("sm-architect", options.architects, request.architectId);
				var developer = userSelect("sm-developer", options.developers, request.developerId);
				var begin = button("설계 시작", function () {
					if (confirm("확정한 요청서로 설계를 처음부터 실행합니다. 승인은 지정한 설계자와 개발자가 합니다.")) {
						act("/main-run", { architectId: architect.value, developerId: developer.value }, "설계를 시작했습니다.", begin);
					}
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

		/* ---------- 오른쪽: 분석·설계 문서 ---------- */
		var right = documents.length ? tabs(documents.map(function (one) {
			return [one.name, function () { return Sm.markdown(one.text); }];
		})) : el("p", { "class": "sm-muted", text: isActive(run) ? "분석 중입니다. 문서가 만들어지면 자동으로 보여 줍니다." : "아직 만든 문서가 없습니다." });

		var columns = el("div", { "class": "sm-two" }, [el("div", { "class": "ai-panel" }, left), el("div", { "class": "ai-panel" }, right)]);

		/* ---------- 질문 ---------- */
		var questions = el("div", { "class": "ai-panel" }, [el("h3", { text: "현업에게 질문" })].concat(view.feedback.map(function (one) {
			return el("div", { "class": "sm-field" }, [
				el("div", { "class": "sm-muted", text: (one.itemId || "요청 전체") + " · " + Sm.time(one.askedAt) }),
				el("div", { "class": "sm-pre", text: one.question }),
				el("div", { "class": one.answer ? "sm-pre sm-note" : "sm-muted", text: one.answer ? "답변: " + one.answer : "답변을 기다립니다." })]);
		})));
		if (scope === "ops" && view.ops && ["REVIEW", "FEEDBACK", "CONFIRM_WAIT"].indexOf(request.status) >= 0) {
			itemSelect = el("select", { "aria-label": "질문할 항목" }, [el("option", { value: "", text: "요청 전체" })].concat(view.content.items.map(function (item) {
				return el("option", { value: item.id, text: item.id + " " + (item.name || "") });
			})));
			question = el("textarea", { rows: 3, maxlength: 4000, "aria-label": "질문",
				placeholder: "질문을 적으십시오. 위 문서에서 글을 드래그해 고르면 [고른 글 가져오기]로 옮길 수 있습니다." });
			var picked = "";
			var take = button("고른 글 가져오기", function () {
				if (!picked) {
					Sm.toast("먼저 위의 문서에서 글을 드래그해 골라 주십시오.");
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
				Sm.api("POST", Sm.requestPath(requestId, "/feedback/polish"), { itemId: itemSelect.value, question: question.value }).then(function (result) {
					var changed = String((typeof result.question === "string" ? result.question : result.question && result.question.question) || "").trim();
					if (changed) {
						question.value = changed;
						Sm.toast("바꾼 질문을 확인한 뒤 보내십시오.");
					}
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
			if (busy) {
				[itemSelect, take, question, polish, send].forEach(function (control) { control.disabled = true; });
			}
		} else if (!view.feedback.length) {
			questions = null;
		}

		Sm.fill(detailBox, [head, columns, questions]);
		if (isActive(run)) {
			watch(requestId, run.status);
		}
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

	/** [이름, 내용을 만드는 함수] 목록을 탭으로 보여 준다 */
	function tabs(list) {
		var body = el("div", { "class": "sm-scroll" });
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
		show(0);
		return el("div", {}, [el("div", { "class": "sm-tabs" }, buttons), body]);
	}

})();
