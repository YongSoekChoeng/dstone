/**
 * 평가 과제 화면(/ai/admin/improve/task.html). API 는 /console/management/improve/**(BenchConfigController, 관리자만).
 * 위에서 아래로: 평가 프로젝트 → 과제 → 확인 묶음(항목 편집) → 승인 정책.
 * 줄을 누르면 아래 폼에 채우고, 저장하면 서버가 형식을 검사해 이유를 돌려준다.
 */
(function () {
	var api = DstoneAi.api;
	var esc = DstoneAi.escapeHtml;
	var BASE = "/console/management/improve";

	var options = { projects: [], workflows: [], checkKinds: [] };
	var projects = [];
	var current = null;      // 고른 평가 프로젝트 행
	var tasks = [];
	var groups = [];
	var policies = [];
	var steps = [];          // 승인 정책 Workflow의 step(APPROVAL)
	var editingTask = null;
	var editingGroup = null;
	var checks = [];         // 묶음 편집 중인 항목들 {kind, name, specJson}
	var editingPolicy = null;

	// 항목 종류별 새로 만들 때의 본보기
	var SAMPLES = {
		HTTP: "{\n  \"method\": \"GET\",\n  \"path\": \"/api/\",\n  \"expect\": [ { \"path\": \"$\", \"exists\": true } ]\n}",
		SQL: "{\n  \"db\": \"eval\",\n  \"sql\": \"SELECT COUNT(*) FROM \",\n  \"expect\": [ { \"path\": \"$[0][0]\", \"equals\": 1 } ]\n}",
		FRONTEND_BUILD: "{}",
		MANUAL: "{\n  \"guide\": \"무엇을 눈으로 확인하는지\"\n}"
	};

	function $(id) {
		return document.getElementById(id);
	}

	function say(id, text, ok) {
		var el = $(id);
		el.textContent = text || "";
		el.className = "workflow-status" + (text ? (ok ? " mg-ok" : " mg-error") : "");
	}

	function fillSelect(select, items, selected, blankLabel) {
		var html = blankLabel ? "<option value=\"\">" + esc(blankLabel) + "</option>" : "";
		for (var i = 0; i < items.length; i++) {
			var value = typeof items[i] === "string" ? items[i] : items[i].value;
			var label = typeof items[i] === "string" ? items[i] : items[i].label;
			html += "<option value=\"" + esc(value) + "\"" + (value === selected ? " selected" : "") + ">" + esc(label) + "</option>";
		}
		select.innerHTML = html;
	}

	function findBy(list, key, value) {
		for (var i = 0; i < list.length; i++) {
			if (list[i][key] === value) {
				return list[i];
			}
		}
		return null;
	}

	// ------------------------------------------------------------------ 프로젝트

	function loadProjects() {
		return api("GET", BASE + "/projects").then(function (list) {
			projects = list || [];
			$("im-pcount").textContent = projects.length + "건";
			$("im-plist").innerHTML = projects.length === 0 ? "<tr><td colspan=\"5\">등록된 평가 프로젝트가 없습니다.</td></tr>" : projects.map(function (p) {
				var on = current && current.projectId === p.projectId;
				var confirmed = p.evalDbConfirmedBy ? "<span class=\"im-badge im-badge-ok\">" + esc(p.evalDbConfirmedBy) + " 확인</span>" : "<span class=\"im-badge im-badge-warn\">확인 안 됨</span>";
				return "<tr class=\"ev-row" + (on ? " ev-row-on" : "") + "\" tabindex=\"0\" data-key=\"" + esc(p.projectId) + "\"><td>" + esc(p.projectId) + " <span class=\"ai-hint\">" + esc(p.projectName) + "</span></td><td>"
					+ esc(p.baseRevision) + "</td><td>" + esc(p.evalDbName) + "</td><td>" + confirmed + "</td><td>" + esc(p.frontendDir || "-") + "</td></tr>";
			}).join("");
		}).catch(function (e) {
			say("im-p-status", "목록을 읽지 못했습니다: " + e.message, false);
		});
	}

	function optionOf(projectId) {
		return findBy(options.projects, "projectId", projectId);
	}

	/** 프로젝트를 바꾸면 리비전·DB 선택지를 그 프로젝트 것으로 바꾼다 */
	function fillProjectChoices(projectId, rev, db) {
		var opt = optionOf(projectId) || { revisions: [], dbNames: [] };
		fillSelect($("im-p-rev"), opt.revisions, rev, opt.revisions.length ? "" : "(빌드에 성공한 리비전이 없습니다)");
		fillSelect($("im-p-db"), opt.dbNames, db, opt.dbNames.length ? "" : "(등록된 DB가 없습니다)");
	}

	function resetProjectForm() {
		current = null;
		editingTask = null;
		editingGroup = null;
		editingPolicy = null;
		$("im-pform-title").textContent = "프로젝트 등록";
		$("im-detail").className = "im-hidden";
		["im-p-reset", "im-p-overlay", "im-p-delete", "im-p-front", "im-p-memo"].forEach(function (id) {
			$(id).value = "";
		});
		$("im-p-confirm").textContent = "";
		$("im-p-confirmBtn").disabled = true;
		$("im-p-baseBtn").disabled = true;
		$("im-p-delBtn").hidden = true;
		say("im-p-status", "");
		// 이미 등록한 프로젝트를 빼려면 목록을 먼저 다시 읽어야 한다
		return loadProjects().then(function () {
			var free = [];
			for (var i = 0; i < options.projects.length; i++) {
				if (!findBy(projects, "projectId", options.projects[i].projectId)) {
					free.push({ value: options.projects[i].projectId, label: options.projects[i].projectId + " - " + options.projects[i].projectName });
				}
			}
			fillSelect($("im-p-id"), free, null, free.length ? "(프로젝트를 고르세요)" : "(등록할 프로젝트가 없습니다)");
			$("im-p-id").disabled = false;
			fillProjectChoices("", null, null);
		});
	}

	function selectProject(projectId) {
		var p = findBy(projects, "projectId", projectId);
		if (!p) {
			return;
		}
		current = p;
		$("im-pform-title").textContent = "프로젝트 설정 - " + p.projectId;
		fillSelect($("im-p-id"), [{ value: p.projectId, label: p.projectId + " - " + p.projectName }], p.projectId);
		$("im-p-id").disabled = true;
		fillProjectChoices(p.projectId, p.baseRevision, p.evalDbName);
		$("im-p-reset").value = p.resetScripts || "";
		$("im-p-overlay").value = p.overlayPattern || "";
		$("im-p-delete").value = p.deleteListPattern || "";
		$("im-p-front").value = p.frontendDir || "";
		$("im-p-memo").value = p.memo || "";
		$("im-p-confirm").innerHTML = p.evalDbConfirmedBy ? "<span class=\"im-badge im-badge-ok\">" + esc(p.evalDbConfirmedBy) + " 확인함</span>" : "<span class=\"im-badge im-badge-warn\">확인 안 됨</span>";
		$("im-p-confirmBtn").disabled = false;
		$("im-p-baseBtn").disabled = !p.evalDbConfirmedBy;
		$("im-p-delBtn").hidden = false;
		$("im-detail").className = "";
		say("im-p-status", "");
		editingTask = null;
		editingGroup = null;
		editingPolicy = null;
		loadProjects();
		Promise.all([loadTasks(), loadGroups()]).then(prepareDetail);
	}

	function saveProject(event) {
		event.preventDefault();
		var body = {
			projectId: $("im-p-id").value, baseRevision: $("im-p-rev").value, evalDbName: $("im-p-db").value, resetScripts: $("im-p-reset").value,
			overlayPattern: $("im-p-overlay").value, deleteListPattern: $("im-p-delete").value, frontendDir: $("im-p-front").value, memo: $("im-p-memo").value
		};
		api("POST", BASE + "/projects", body).then(function () {
			say("im-p-status", "저장했습니다.", true);
			return loadProjects();
		}).then(function () {
			selectProject(body.projectId);
		}).catch(function (e) {
			say("im-p-status", e.message, false);
		});
	}

	var baseTimer = null;

	/** 기준 리비전에서 돌려 보기: 시작하고 끝날 때까지 3초마다 결과를 읽어 보여 준다 */
	function runBaseCheck() {
		if (!current) {
			return;
		}
		var ok = window.confirm("평가 DB '" + current.evalDbName + "'를 초기화한 뒤 기준 리비전 그대로 확인 항목을 돌립니다. 계속할까요?");
		if (!ok) {
			return;
		}
		$("im-p-baseBtn").disabled = true;
		$("im-p-baseResult").textContent = "";
		api("POST", BASE + "/projects/" + encodeURIComponent(current.projectId) + "/base-check", {}).then(function (answer) {
			say("im-p-baseStatus", "돌리는 중...", true);
			watchRun(answer.runId);
		}).catch(function (e) {
			say("im-p-baseStatus", e.message, false);
			$("im-p-baseBtn").disabled = false;
		});
	}

	function watchRun(runId) {
		if (baseTimer) {
			window.clearTimeout(baseTimer);
		}
		api("GET", BASE + "/runs/" + encodeURIComponent(runId)).then(function (run) {
			var lines = [];
			for (var i = 0; i < run.tasks.length; i++) {
				var t = run.tasks[i];
				lines.push(t.taskId + " 회차 " + t.round + ": " + t.status + (t.message ? " - " + t.message : ""));
			}
			var results = run.results || [];
			var pass = 0, fail = 0, indistinct = 0;
			for (var r = 0; r < results.length; r++) {
				if (results[r].result === "PASS") { pass++; }
				if (results[r].result === "FAIL" || results[r].result === "ERROR") { fail++; }
				if (results[r].indistinct) { indistinct++; }
			}
			lines.push("항목: 통과 " + pass + ", 실패·오류 " + fail + (indistinct ? ", 개발 전에도 통과함 - 변별력 없음 " + indistinct : ""));
			$("im-p-baseResult").textContent = lines.join("\n");
			if (run.status === "QUEUED" || run.status === "RUNNING") {
				baseTimer = window.setTimeout(function () { watchRun(runId); }, 3000);
				return;
			}
			say("im-p-baseStatus", run.status === "DONE" ? "끝났습니다." : "멈췄습니다: " + (run.stopReason || run.status), run.status === "DONE");
			$("im-p-baseBtn").disabled = false;
		}).catch(function (e) {
			say("im-p-baseStatus", e.message, false);
			$("im-p-baseBtn").disabled = false;
		});
	}

	function confirmDb() {
		if (!current) {
			return;
		}
		var ok = window.confirm("'" + current.evalDbName + "' DB가 평가 전용이며, 평가가 테이블과 뷰를 모두 지우고 다시 만들어도 되는 것이 맞습니까?");
		if (!ok) {
			return;
		}
		api("POST", BASE + "/projects/" + encodeURIComponent(current.projectId) + "/confirm-db").then(function () {
			return loadProjects();
		}).then(function () {
			selectProject(current.projectId);
			say("im-p-status", "평가 전용으로 확인했습니다.", true);
		}).catch(function (e) {
			say("im-p-status", e.message, false);
		});
	}

	function deleteProject() {
		if (!current || !window.confirm("평가 프로젝트 '" + current.projectId + "'와 그 과제·확인 묶음을 모두 지웁니다. 계속할까요?")) {
			return;
		}
		api("DELETE", BASE + "/projects/" + encodeURIComponent(current.projectId)).then(function () {
			resetProjectForm();
		}).catch(function (e) {
			say("im-p-status", e.message, false);
		});
	}

	// ------------------------------------------------------------------ 과제

	function loadTasks() {
		return api("GET", BASE + "/projects/" + encodeURIComponent(current.projectId) + "/tasks").then(function (list) {
			tasks = list || [];
			$("im-tcount").textContent = tasks.length + "건";
			$("im-tlist").innerHTML = tasks.length === 0 ? "<tr><td colspan=\"6\">과제가 없습니다.</td></tr>" : tasks.map(function (t) {
				var on = editingTask && editingTask.taskId === t.taskId;
				return "<tr class=\"ev-row" + (on ? " ev-row-on" : "") + "\" tabindex=\"0\" data-key=\"" + esc(t.taskId) + "\"><td>" + esc(String(t.sortOrder)) + "</td><td>" + esc(t.taskId) + "</td><td>" + esc(t.title)
					+ "</td><td>" + esc(t.workflowId) + "</td><td>" + esc(t.kind || "-") + "</td><td>" + (t.useYn === "Y" ? "예" : "아니오") + "</td></tr>";
			}).join("");
			fillSelect($("im-g-task"), tasks.map(function (t) {
				return { value: t.taskId, label: t.taskId + " - " + t.title };
			}), editingGroup ? editingGroup.taskId : null, "(회귀 묶음 - 모든 과제)");
			fillSelect($("im-l-task"), tasks.map(function (t) {
				return { value: t.taskId, label: t.taskId + " - " + t.title };
			}), editingPolicy && editingPolicy.taskId !== "*" ? editingPolicy.taskId : null, "(* Workflow 기본값)");
		});
	}

	function newTask() {
		editingTask = null;
		$("im-tform-title").textContent = "새 과제";
		$("im-t-id").value = "";
		$("im-t-id").disabled = false;
		$("im-t-title").value = "";
		fillSelect($("im-t-wf"), options.workflows, null);
		$("im-t-kind").value = "";
		$("im-t-order").value = String(tasks.length + 1);
		$("im-t-use").value = "Y";
		$("im-t-text").value = "";
		$("im-t-memo").value = "";
		$("im-t-delBtn").hidden = true;
		say("im-t-status", "");
	}

	function selectTask(taskId) {
		var t = findBy(tasks, "taskId", taskId);
		if (!t) {
			return;
		}
		editingTask = t;
		$("im-tform-title").textContent = "과제 - " + t.taskId;
		$("im-t-id").value = t.taskId;
		$("im-t-id").disabled = true;
		$("im-t-title").value = t.title;
		fillSelect($("im-t-wf"), options.workflows, t.workflowId);
		$("im-t-kind").value = t.kind || "";
		$("im-t-order").value = String(t.sortOrder);
		$("im-t-use").value = t.useYn;
		$("im-t-text").value = t.requestText;
		$("im-t-memo").value = t.memo || "";
		$("im-t-delBtn").hidden = false;
		say("im-t-status", "");
		loadTasks();
	}

	function saveTask(event) {
		event.preventDefault();
		var body = {
			projectId: current.projectId, taskId: $("im-t-id").value, title: $("im-t-title").value, workflowId: $("im-t-wf").value, kind: $("im-t-kind").value,
			sortOrder: $("im-t-order").value, useYn: $("im-t-use").value, requestText: $("im-t-text").value, memo: $("im-t-memo").value
		};
		api("POST", BASE + "/tasks", body).then(function () {
			say("im-t-status", "저장했습니다.", true);
			return loadTasks();
		}).then(function () {
			selectTask(body.taskId);
		}).catch(function (e) {
			say("im-t-status", e.message, false);
		});
	}

	function deleteTask() {
		if (!editingTask || !window.confirm("과제 '" + editingTask.taskId + "'와 그 과제의 확인 묶음을 지웁니다. 계속할까요?")) {
			return;
		}
		api("DELETE", BASE + "/tasks/" + encodeURIComponent(editingTask.taskId)).then(function () {
			newTask();
			return Promise.all([loadTasks(), loadGroups()]);
		}).catch(function (e) {
			say("im-t-status", e.message, false);
		});
	}

	// ------------------------------------------------------------------ 확인 묶음

	function loadGroups() {
		return api("GET", BASE + "/projects/" + encodeURIComponent(current.projectId) + "/groups").then(function (list) {
			groups = list || [];
			$("im-gcount").textContent = groups.length + "건";
			$("im-glist").innerHTML = groups.length === 0 ? "<tr><td colspan=\"5\">확인 묶음이 없습니다.</td></tr>" : groups.map(function (g) {
				var on = editingGroup && editingGroup.groupId === g.groupId;
				return "<tr class=\"ev-row" + (on ? " ev-row-on" : "") + "\" tabindex=\"0\" data-key=\"" + esc(g.groupId) + "\"><td>" + esc(g.groupId) + "</td><td>" + esc(g.name) + "</td><td>"
					+ (g.taskId ? esc(g.taskId) : "<span class=\"im-badge\">회귀</span>") + "</td><td>" + esc(String(g.checks.length)) + "</td><td>" + esc(String(g.sortOrder)) + "</td></tr>";
			}).join("");
		});
	}

	function newGroup() {
		editingGroup = null;
		$("im-gform-title").textContent = "새 묶음";
		$("im-g-id").value = "";
		$("im-g-id").disabled = false;
		$("im-g-name").value = "";
		$("im-g-task").value = "";
		$("im-g-order").value = String(groups.length + 1);
		checks = [];
		renderChecks();
		$("im-g-delBtn").hidden = true;
		say("im-g-status", "");
	}

	function selectGroup(groupId) {
		var g = findBy(groups, "groupId", groupId);
		if (!g) {
			return;
		}
		editingGroup = g;
		$("im-gform-title").textContent = "묶음 - " + g.groupId;
		$("im-g-id").value = g.groupId;
		$("im-g-id").disabled = true;
		$("im-g-name").value = g.name;
		$("im-g-task").value = g.taskId || "";
		$("im-g-order").value = String(g.sortOrder);
		checks = g.checks.map(function (c) {
			return { kind: c.kind, name: c.name, specJson: prettyJson(c.specJson) };
		});
		renderChecks();
		$("im-g-delBtn").hidden = false;
		say("im-g-status", "");
		loadGroups();
	}

	function prettyJson(text) {
		try {
			return JSON.stringify(JSON.parse(text), null, 2);
		} catch (e) {
			return text;
		}
	}

	/** 편집 중인 항목을 폼 값으로 되돌려 읽는다(순서를 바꾸거나 지우기 전에 부른다) */
	function readChecks() {
		var rows = $("im-checks").querySelectorAll(".im-check");
		for (var i = 0; i < rows.length && i < checks.length; i++) {
			checks[i].kind = rows[i].querySelector(".im-check-kind").value;
			checks[i].name = rows[i].querySelector(".im-check-name").value;
			checks[i].specJson = rows[i].querySelector(".im-check-spec").value;
		}
	}

	function renderChecks() {
		$("im-checks").innerHTML = checks.length === 0 ? "<p class=\"ai-hint\">항목이 없습니다. [항목 더하기]로 넣으세요.</p>" : checks.map(function (c, i) {
			var kinds = options.checkKinds.map(function (k) {
				return "<option value=\"" + esc(k) + "\"" + (k === c.kind ? " selected" : "") + ">" + esc(k) + "</option>";
			}).join("");
			return "<div class=\"im-check\"><div class=\"im-check-head\"><span class=\"im-seq\">" + (i + 1) + "</span><select class=\"im-check-kind\">" + kinds + "</select>"
				+ "<input type=\"text\" class=\"im-check-name\" value=\"" + esc(c.name) + "\" placeholder=\"결과 화면에 보일 이름\" />"
				+ "<button type=\"button\" class=\"kn-plain\" data-act=\"up\" data-i=\"" + i + "\">위로</button><button type=\"button\" class=\"kn-plain\" data-act=\"down\" data-i=\"" + i + "\">아래로</button>"
				+ "<button type=\"button\" class=\"kn-plain\" data-act=\"del\" data-i=\"" + i + "\">빼기</button></div>"
				+ "<textarea class=\"im-check-spec\" rows=\"" + Math.min(14, Math.max(4, c.specJson.split("\n").length + 1)) + "\">" + esc(c.specJson) + "</textarea></div>";
		}).join("");
	}

	function addCheck() {
		readChecks();
		checks.push({ kind: "HTTP", name: "", specJson: SAMPLES.HTTP });
		renderChecks();
	}

	function checkAction(event) {
		var button = event.target.closest("button[data-act]");
		if (!button) {
			return;
		}
		readChecks();
		var i = parseInt(button.getAttribute("data-i"), 10);
		var act = button.getAttribute("data-act");
		if (act === "del") {
			checks.splice(i, 1);
		} else if (act === "up" && i > 0) {
			checks.splice(i - 1, 0, checks.splice(i, 1)[0]);
		} else if (act === "down" && i < checks.length - 1) {
			checks.splice(i + 1, 0, checks.splice(i, 1)[0]);
		}
		renderChecks();
	}

	/** 종류를 바꿨고 내용이 본보기 그대로(또는 비었)면 새 종류의 본보기로 바꿔 준다 */
	function kindChanged(event) {
		if (!event.target.classList.contains("im-check-kind")) {
			return;
		}
		readChecks();
		var rows = Array.prototype.slice.call($("im-checks").querySelectorAll(".im-check"));
		var i = rows.indexOf(event.target.closest(".im-check"));
		var old = checks[i].specJson.trim();
		var untouched = old === "" || old === "{}";
		for (var k in SAMPLES) {
			untouched = untouched || SAMPLES[k] === checks[i].specJson;
		}
		if (untouched) {
			checks[i].specJson = SAMPLES[checks[i].kind] || "{}";
		}
		renderChecks();
	}

	function saveGroup(event) {
		event.preventDefault();
		readChecks();
		var body = {
			projectId: current.projectId, groupId: $("im-g-id").value, name: $("im-g-name").value, taskId: $("im-g-task").value,
			sortOrder: $("im-g-order").value, checks: checks
		};
		api("POST", BASE + "/groups", body).then(function () {
			say("im-g-status", "저장했습니다.", true);
			return loadGroups();
		}).then(function () {
			selectGroup(body.groupId);
		}).catch(function (e) {
			say("im-g-status", e.message, false);
		});
	}

	function deleteGroup() {
		if (!editingGroup || !window.confirm("묶음 '" + editingGroup.groupId + "'와 그 항목을 지웁니다. 계속할까요?")) {
			return;
		}
		api("DELETE", BASE + "/groups/" + encodeURIComponent(editingGroup.groupId)).then(function () {
			newGroup();
			return loadGroups();
		}).catch(function (e) {
			say("im-g-status", e.message, false);
		});
	}

	// ------------------------------------------------------------------ 승인 정책

	/** 과제·묶음을 읽은 뒤, 빈 폼과 승인 정책 Workflow 선택지(이 프로젝트 과제가 쓰는 것을 먼저)를 준비한다 */
	function prepareDetail() {
		var ids = [];
		tasks.forEach(function (t) {
			if (ids.indexOf(t.workflowId) < 0) {
				ids.push(t.workflowId);
			}
		});
		options.workflows.forEach(function (w) {
			if (ids.indexOf(w) < 0) {
				ids.push(w);
			}
		});
		fillSelect($("im-wf"), ids, ids.length ? ids[0] : null);
		newTask();
		newGroup();
		newPolicy();
		loadPolicies();
	}

	function loadPolicies() {
		var workflowId = $("im-wf").value;
		if (!workflowId) {
			return;
		}
		Promise.all([
			api("GET", BASE + "/policies?workflowId=" + encodeURIComponent(workflowId)),
			api("GET", "/api/ai/workflow/" + encodeURIComponent(workflowId) + "/steps").catch(function () {
				return { steps: [] };
			})
		]).then(function (answers) {
			policies = answers[0].policies || [];
			var setting = answers[0].setting || {};
			$("im-s-path").value = setting.selfVerdictPath || "";
			$("im-s-field").value = setting.selfVerdictField || "";
			steps = (answers[1].steps || []).filter(function (s) {
				return s.type === "APPROVAL";
			});
			fillSelect($("im-l-step"), steps.map(function (s) {
				return { value: s.id, label: s.name + " (" + s.id + ")" };
			}), editingPolicy ? editingPolicy.stepId : null);
			$("im-plc-list").innerHTML = policies.length === 0 ? "<tr><td colspan=\"6\">이 Workflow의 승인 정책이 없습니다.</td></tr>" : policies.map(function (p, i) {
				var step = findBy(steps, "id", p.stepId);
				var on = editingPolicy && editingPolicy.taskId === p.taskId && editingPolicy.stepId === p.stepId && editingPolicy.visit === p.visit;
				return "<tr class=\"ev-row" + (on ? " ev-row-on" : "") + "\" tabindex=\"0\" data-key=\"" + i + "\"><td>" + esc(p.taskId) + "</td><td>" + esc(step ? step.name : p.stepId)
					+ " <span class=\"ai-hint\">" + esc(p.stepId) + "</span></td><td>" + (p.visit === 0 ? "매번" : esc(String(p.visit)) + "번째") + "</td><td>" + esc(p.route)
					+ "</td><td>" + esc(p.comment || "-") + "</td><td>" + (p.actionJson ? "있음" : "-") + "</td></tr>";
			}).join("");
		}).catch(function (e) {
			say("im-l-status", e.message, false);
		});
	}

	function newPolicy() {
		editingPolicy = null;
		$("im-l-task").value = "";
		$("im-l-visit").value = "1";
		$("im-l-route").value = "";
		$("im-l-comment").value = "";
		$("im-l-action").value = "";
		$("im-l-delBtn").hidden = true;
		say("im-l-status", "");
	}

	function selectPolicy(index) {
		var p = policies[index];
		if (!p) {
			return;
		}
		editingPolicy = p;
		$("im-l-task").value = p.taskId === "*" ? "" : p.taskId;
		$("im-l-step").value = p.stepId;
		$("im-l-visit").value = String(p.visit);
		$("im-l-route").value = p.route;
		$("im-l-comment").value = p.comment || "";
		$("im-l-action").value = p.actionJson ? prettyJson(p.actionJson) : "";
		$("im-l-delBtn").hidden = false;
		say("im-l-status", "");
		loadPolicies();
	}

	function savePolicy(event) {
		event.preventDefault();
		var body = {
			workflowId: $("im-wf").value, taskId: $("im-l-task").value || "*", stepId: $("im-l-step").value, visit: $("im-l-visit").value,
			route: $("im-l-route").value, comment: $("im-l-comment").value, actionJson: $("im-l-action").value
		};
		api("POST", BASE + "/policies", body).then(function () {
			say("im-l-status", "저장했습니다.", true);
			newPolicy();
			loadPolicies();
		}).catch(function (e) {
			say("im-l-status", e.message, false);
		});
	}

	function deletePolicy() {
		if (!editingPolicy) {
			return;
		}
		var q = "?workflowId=" + encodeURIComponent(editingPolicy.workflowId) + "&taskId=" + encodeURIComponent(editingPolicy.taskId)
			+ "&stepId=" + encodeURIComponent(editingPolicy.stepId) + "&visit=" + editingPolicy.visit;
		api("DELETE", BASE + "/policies" + q).then(function () {
			newPolicy();
			loadPolicies();
		}).catch(function (e) {
			say("im-l-status", e.message, false);
		});
	}

	function saveSetting(event) {
		event.preventDefault();
		api("POST", BASE + "/workflow-settings/" + encodeURIComponent($("im-wf").value), { selfVerdictPath: $("im-s-path").value, selfVerdictField: $("im-s-field").value }).then(function () {
			say("im-s-status", "저장했습니다.", true);
		}).catch(function (e) {
			say("im-s-status", e.message, false);
		});
	}

	// ------------------------------------------------------------------ 연결

	/** 표의 줄을 누르거나 Enter 로 고른다 */
	function onRow(tbody, handler) {
		function pick(event) {
			var row = event.target.closest("tr[data-key]");
			if (row) {
				handler(row.getAttribute("data-key"));
			}
		}
		$(tbody).addEventListener("click", pick);
		$(tbody).addEventListener("keydown", function (event) {
			if (event.key === "Enter") {
				pick(event);
			}
		});
	}

	onRow("im-plist", selectProject);
	onRow("im-tlist", selectTask);
	onRow("im-glist", selectGroup);
	onRow("im-plc-list", function (key) {
		selectPolicy(parseInt(key, 10));
	});
	$("im-pform").addEventListener("submit", saveProject);
	$("im-p-id").addEventListener("change", function () {
		fillProjectChoices($("im-p-id").value, null, null);
	});
	$("im-p-confirmBtn").addEventListener("click", confirmDb);
	$("im-p-baseBtn").addEventListener("click", runBaseCheck);
	$("im-p-delBtn").addEventListener("click", deleteProject);
	$("im-p-newBtn").addEventListener("click", resetProjectForm);
	$("im-tform").addEventListener("submit", saveTask);
	$("im-t-newBtn").addEventListener("click", newTask);
	$("im-t-delBtn").addEventListener("click", deleteTask);
	$("im-gform").addEventListener("submit", saveGroup);
	$("im-g-newBtn").addEventListener("click", newGroup);
	$("im-g-delBtn").addEventListener("click", deleteGroup);
	$("im-c-add").addEventListener("click", addCheck);
	$("im-checks").addEventListener("click", checkAction);
	$("im-checks").addEventListener("change", kindChanged);
	$("im-wf").addEventListener("change", function () {
		newPolicy();
		loadPolicies();
	});
	$("im-plc-form").addEventListener("submit", savePolicy);
	$("im-l-newBtn").addEventListener("click", newPolicy);
	$("im-l-delBtn").addEventListener("click", deletePolicy);
	$("im-wfs-form").addEventListener("submit", saveSetting);

	api("GET", BASE + "/options").then(function (answer) {
		options = answer;
		return loadProjects();
	}).then(function () {
		resetProjectForm();
	}).catch(function (e) {
		say("im-p-status", "화면을 준비하지 못했습니다: " + e.message, false);
	});
})();
