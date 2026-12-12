/**
 * 평가 과제 화면(/ai/admin/improve/task.html). API 는 /console/management/improve/**(BenchConfigController, 관리자만).
 * 위: 평가 프로젝트 고르기. 탭: 과제·확인 항목 / 프로젝트 설정 / 승인 정책.
 * 과제 탭은 왼쪽 목록(맨 위는 모든 과제에 도는 공통 회귀)과 오른쪽 상세(요청문, 확인 항목)다.
 * 목록을 누르면 폼에 채우고, 저장하면 서버가 형식을 검사해 이유를 돌려준다.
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
	var checks = [];         // 묶음 편집 중인 항목들 {kind, name, specJson, open}
	var editingPolicy = null;
	var COMMON = "";         // 목록에서 "공통 회귀"를 고른 상태(과제 ID 는 비울 수 없어 겹치지 않는다)
	var selected = COMMON;   // 고른 과제 ID, COMMON, 또는 null(새 과제)
	var dirty = { task: false, group: false };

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

	// ------------------------------------------------------------------ 화면 전환

	function showTab(name) {
		["tasks", "project", "policy"].forEach(function (tab) {
			$("im-tab-" + tab).hidden = tab !== name;
			var button = document.querySelector(".im-tabs button[data-tab='" + tab + "']");
			button.className = tab === name ? "im-on" : "";
			button.disabled = !current && tab !== "project";
		});
	}

	function showSub(name) {
		$("im-tform").hidden = name !== "request";
		$("im-gform").hidden = name !== "checks";
		$("im-sub-request").className = "kn-plain" + (name === "request" ? " im-on" : "");
		$("im-sub-checks").className = "kn-plain" + (name === "checks" ? " im-on" : "");
		// 공통 회귀에는 요청문이 없고, 새 과제는 저장해야 확인 항목을 넣을 수 있다
		$("im-sub-request").hidden = selected === COMMON;
		$("im-sub-checks").disabled = selected === null;
	}

	/** 저장하지 않은 고친 내용이 있으면 버려도 되는지 묻는다 */
	function canLeave() {
		if ((dirty.task || dirty.group) && !window.confirm("저장하지 않은 내용이 있습니다. 버릴까요?")) {
			return false;
		}
		dirty.task = false;
		dirty.group = false;
		return true;
	}

	// ------------------------------------------------------------------ 프로젝트

	function loadProjects() {
		return api("GET", BASE + "/projects").then(function (list) {
			projects = list || [];
			if (current) {
				current = findBy(projects, "projectId", current.projectId);
			}
			fillSelect($("im-project"), projects.map(function (p) {
				return { value: p.projectId, label: p.projectId + " - " + p.projectName };
			}), current ? current.projectId : null, current ? "" : "(프로젝트를 고르세요)");
			renderSummary();
		});
	}

	function renderSummary() {
		var p = current;
		$("im-summary").innerHTML = !p ? "" : "<span class=\"im-badge\">리비전 " + esc(p.baseRevision) + "</span> <span class=\"im-badge\">DB " + esc(p.evalDbName) + "</span> "
			+ (p.evalDbConfirmedBy ? "<span class=\"im-badge im-badge-ok\">평가 전용 확인됨</span>" : "<span class=\"im-badge im-badge-warn\">평가 DB 확인 필요</span>");
		$("im-p-baseBtn").disabled = !p || !p.evalDbConfirmedBy;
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
		dirty.task = false;
		dirty.group = false;
		$("im-pform-title").textContent = "프로젝트 등록";
		["im-p-reset", "im-p-overlay", "im-p-delete", "im-p-memo"].forEach(function (id) {
			$(id).value = "";
		});
		$("im-p-confirm").textContent = "";
		$("im-p-confirmBtn").disabled = true;
		$("im-p-delBtn").hidden = true;
		$("im-p-idField").hidden = false;
		$("im-result").hidden = true;
		say("im-p-status", "");
		showTab("project");
		// 이미 등록한 프로젝트를 빼려면 목록을 먼저 다시 읽어야 한다
		return loadProjects().then(function () {
			var free = [];
			for (var i = 0; i < options.projects.length; i++) {
				if (!findBy(projects, "projectId", options.projects[i].projectId)) {
					free.push({ value: options.projects[i].projectId, label: options.projects[i].projectId + " - " + options.projects[i].projectName });
				}
			}
			fillSelect($("im-p-id"), free, null, free.length ? "(프로젝트를 고르세요)" : "(등록할 프로젝트가 없습니다)");
			fillProjectChoices("", null, null);
		});
	}

	function fillProjectForm() {
		var p = current;
		$("im-pform-title").textContent = "프로젝트 설정 - " + p.projectId;
		fillSelect($("im-p-id"), [{ value: p.projectId, label: p.projectId + " - " + p.projectName }], p.projectId);
		$("im-p-idField").hidden = true;
		fillProjectChoices(p.projectId, p.baseRevision, p.evalDbName);
		$("im-p-reset").value = p.resetScripts || "";
		$("im-p-overlay").value = p.overlayPattern || "";
		$("im-p-delete").value = p.deleteListPattern || "";
		$("im-p-memo").value = p.memo || "";
		$("im-p-confirm").innerHTML = p.evalDbConfirmedBy ? "<span class=\"im-badge im-badge-ok\">" + esc(p.evalDbConfirmedBy) + " 확인함</span>" : "<span class=\"im-badge im-badge-warn\">확인 안 됨</span>";
		$("im-p-confirmBtn").disabled = false;
		$("im-p-delBtn").hidden = false;
		say("im-p-status", "");
	}

	/** 프로젝트를 고른다. tab 을 주지 않으면 과제 탭 */
	function selectProject(projectId, tab) {
		var p = findBy(projects, "projectId", projectId);
		if (!p) {
			return;
		}
		current = p;
		dirty.task = false;
		dirty.group = false;
		editingPolicy = null;
		$("im-project").value = p.projectId;
		$("im-result").hidden = true;
		$("im-search").value = "";
		say("im-p-baseStatus", "");
		renderSummary();
		fillProjectForm();
		showTab(tab || "tasks");
		Promise.all([loadTasks(), loadGroups()]).then(prepareDetail).catch(function (e) {
			say("im-t-status", e.message, false);
		});
	}

	function saveProject(event) {
		event.preventDefault();
		var body = {
			projectId: $("im-p-id").value, baseRevision: $("im-p-rev").value, evalDbName: $("im-p-db").value, resetScripts: $("im-p-reset").value,
			overlayPattern: $("im-p-overlay").value, deleteListPattern: $("im-p-delete").value, memo: $("im-p-memo").value
		};
		api("POST", BASE + "/projects", body).then(function () {
			return loadProjects();
		}).then(function () {
			selectProject(body.projectId, "project");
			say("im-p-status", "저장했습니다.", true);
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
		$("im-result").hidden = false;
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
			fillProjectForm();
			say("im-p-status", "평가 전용으로 확인했습니다.", true);
		}).catch(function (e) {
			say("im-p-status", e.message, false);
		});
	}

	/** 지우거나 처음 열 때: 첫 프로젝트를 고르고, 하나도 없으면 등록 폼 */
	function openFirst() {
		current = null;
		return loadProjects().then(function () {
			if (projects.length === 0) {
				return resetProjectForm();
			}
			selectProject(projects[0].projectId);
		});
	}

	function deleteProject() {
		if (!current || !window.confirm("평가 프로젝트 '" + current.projectId + "'와 그 과제·확인 묶음을 모두 지웁니다. 계속할까요?")) {
			return;
		}
		api("DELETE", BASE + "/projects/" + encodeURIComponent(current.projectId)).then(openFirst).catch(function (e) {
			say("im-p-status", e.message, false);
		});
	}

	// ------------------------------------------------------------------ 과제 목록

	function loadTasks() {
		return api("GET", BASE + "/projects/" + encodeURIComponent(current.projectId) + "/tasks").then(function (list) {
			tasks = list || [];
			var choices = tasks.map(function (t) {
				return { value: t.taskId, label: t.taskId + " - " + t.title };
			});
			fillSelect($("im-g-task"), choices, null, "(공통 회귀 - 모든 과제)");
			fillSelect($("im-l-task"), choices, editingPolicy && editingPolicy.taskId !== "*" ? editingPolicy.taskId : null, "(* Workflow 기본값)");
			renderTasks();
		});
	}

	function groupsOf(taskId) {
		return groups.filter(function (g) {
			return (g.taskId || COMMON) === taskId;
		});
	}

	function checkCount(taskId) {
		return groupsOf(taskId).reduce(function (sum, g) {
			return sum + g.checks.length;
		}, 0);
	}

	function itemHtml(key, title, sub, right) {
		return "<li tabindex=\"0\" data-key=\"" + esc(key) + "\"" + (key === selected ? " class=\"im-on\"" : "") + "><div class=\"im-item-title\">" + esc(title)
			+ "</div><div class=\"im-item-sub\"><span>" + esc(sub) + "</span><span>" + right + "</span></div></li>";
	}

	function renderTasks() {
		var word = $("im-search").value.trim().toLowerCase();
		var html = itemHtml(COMMON, "공통 회귀 확인", "모든 과제에 돕니다", "항목 " + checkCount(COMMON));
		tasks.forEach(function (t) {
			if (word && (t.taskId + " " + t.title + " " + (t.kind || "")).toLowerCase().indexOf(word) < 0) {
				return;
			}
			var count = checkCount(t.taskId);
			html += itemHtml(t.taskId, t.title, t.taskId + (t.kind ? " · " + t.kind : ""),
				(t.useYn === "Y" ? "" : "<span class=\"im-badge\">안 씀</span> ") + (count ? "항목 " + count : "<span class=\"im-badge im-badge-warn\">항목 없음</span>"));
		});
		$("im-tlist").innerHTML = html;
	}

	// ------------------------------------------------------------------ 과제

	function fillTaskForm(t) {
		editingTask = t;
		$("im-t-id").value = t ? t.taskId : "";
		$("im-t-id").disabled = !!t;
		$("im-t-title").value = t ? t.title : "";
		fillSelect($("im-t-wf"), options.workflows, t ? t.workflowId : null);
		$("im-t-kind").value = t ? t.kind || "" : "";
		$("im-t-order").value = String(t ? t.sortOrder : tasks.length + 1);
		$("im-t-use").value = t ? t.useYn : "Y";
		$("im-t-text").value = t ? t.requestText : "";
		$("im-t-memo").value = t ? t.memo || "" : "";
		$("im-t-delBtn").hidden = !t;
		say("im-t-status", "");
		dirty.task = false;
	}

	/** 목록에서 고른다. key: 과제 ID, COMMON, null(새 과제). sub: 보여 줄 쪽(없으면 지금 보던 쪽) */
	function select(key, sub) {
		var t = key ? findBy(tasks, "taskId", key) : null;
		if (key && !t) {
			key = COMMON;
		}
		var keep = !$("im-gform").hidden && selected !== null ? "checks" : "request";
		selected = key;
		fillTaskForm(t);
		$("im-title").textContent = key === null ? "새 과제" : key === COMMON ? "공통 회귀 확인" : t.title;
		if (key !== null) {
			var own = groupsOf(key);
			fillGroupForm(own.length ? own[0] : null);
		}
		$("im-sub-checks").textContent = "확인 항목" + (key === null ? "" : " " + checkCount(key));
		showSub(key === COMMON ? "checks" : key === null ? "request" : sub || keep);
		renderTasks();
	}

	function saveTask(event) {
		event.preventDefault();
		var body = {
			projectId: current.projectId, taskId: $("im-t-id").value, title: $("im-t-title").value, workflowId: $("im-t-wf").value, kind: $("im-t-kind").value,
			sortOrder: $("im-t-order").value, useYn: $("im-t-use").value, requestText: $("im-t-text").value, memo: $("im-t-memo").value
		};
		api("POST", BASE + "/tasks", body).then(function () {
			return loadTasks();
		}).then(function () {
			select(body.taskId, "request");
			say("im-t-status", "저장했습니다.", true);
		}).catch(function (e) {
			say("im-t-status", e.message, false);
		});
	}

	function deleteTask() {
		if (!editingTask || !window.confirm("과제 '" + editingTask.taskId + "'와 그 과제의 확인 묶음을 지웁니다. 계속할까요?")) {
			return;
		}
		api("DELETE", BASE + "/tasks/" + encodeURIComponent(editingTask.taskId)).then(function () {
			return Promise.all([loadTasks(), loadGroups()]);
		}).then(function () {
			dirty.task = false;
			dirty.group = false;
			select(COMMON);
		}).catch(function (e) {
			say("im-t-status", e.message, false);
		});
	}

	// ------------------------------------------------------------------ 확인 묶음

	function loadGroups() {
		return api("GET", BASE + "/projects/" + encodeURIComponent(current.projectId) + "/groups").then(function (list) {
			groups = list || [];
		});
	}

	function renderGroups() {
		var html = groupsOf(selected).map(function (g) {
			var on = editingGroup && editingGroup.groupId === g.groupId;
			return "<button type=\"button\" class=\"kn-plain" + (on ? " im-on" : "") + "\" data-key=\"" + esc(g.groupId) + "\">" + esc(g.name) + " (" + g.checks.length + ")</button>";
		}).join("");
		$("im-glist").innerHTML = html + "<button type=\"button\" class=\"kn-plain" + (editingGroup ? "" : " im-on") + "\" data-new=\"1\">+ 새 묶음</button>";
	}

	/** g 가 없으면 지금 고른 과제의 새 묶음. ID·이름은 흔히 쓰는 것을 채워 둔다 */
	function fillGroupForm(g) {
		editingGroup = g;
		var id = selected === COMMON ? "reg-" + current.projectId : selected + "-accept";
		$("im-g-id").value = g ? g.groupId : findBy(groups, "groupId", id) ? "" : id;
		$("im-g-id").disabled = !!g;
		$("im-g-name").value = g ? g.name : selected === COMMON ? "회귀 확인" : "인수 확인";
		$("im-g-task").value = g ? g.taskId || "" : selected;
		$("im-g-order").value = String(g ? g.sortOrder : groups.length + 1);
		checks = g ? g.checks.map(function (c) {
			return { kind: c.kind, name: c.name, specJson: prettyJson(c.specJson), open: false };
		}) : [];
		renderChecks();
		renderGroups();
		$("im-g-delBtn").hidden = !g;
		say("im-g-status", "");
		dirty.group = false;
	}

	function pickGroup(event) {
		var button = event.target.closest("button");
		if (!button || (dirty.group && !window.confirm("저장하지 않은 확인 항목이 있습니다. 버릴까요?"))) {
			return;
		}
		fillGroupForm(button.getAttribute("data-new") ? null : findBy(groups, "groupId", button.getAttribute("data-key")));
	}

	function prettyJson(text) {
		try {
			return JSON.stringify(JSON.parse(text), null, 2);
		} catch (e) {
			return text;
		}
	}

	/** 펼쳐 둔 항목을 폼 값으로 되돌려 읽는다(다시 그리기 전에 부른다) */
	function readChecks() {
		var rows = $("im-checks").querySelectorAll(".im-check");
		for (var i = 0; i < rows.length && i < checks.length; i++) {
			if (checks[i].open) {
				checks[i].kind = rows[i].querySelector(".im-check-kind").value;
				checks[i].name = rows[i].querySelector(".im-check-name").value;
				checks[i].specJson = rows[i].querySelector(".im-check-spec").value;
			}
		}
	}

	/** 한 항목은 한 줄. 줄을 누르면 펼쳐서 고친다 */
	function renderChecks() {
		$("im-checks").innerHTML = checks.length === 0 ? "<p class=\"ai-hint\">항목이 없습니다. [항목 더하기]로 넣으세요.</p>" : checks.map(function (c, i) {
			var html = "<div class=\"im-check" + (c.open ? " im-open" : "") + "\" data-i=\"" + i + "\"><div class=\"im-check-row\" tabindex=\"0\"><span class=\"im-seq\">" + (i + 1) + "</span>"
				+ "<span class=\"im-badge im-kind\">" + esc(c.kind) + "</span><span class=\"im-check-title\">" + (c.name ? esc(c.name) : "<span class=\"ai-hint\">(이름 없음)</span>") + "</span>"
				+ "<button type=\"button\" class=\"kn-plain\" data-act=\"up\" title=\"위로\">↑</button><button type=\"button\" class=\"kn-plain\" data-act=\"down\" title=\"아래로\">↓</button>"
				+ "<button type=\"button\" class=\"kn-plain\" data-act=\"del\" title=\"빼기\">×</button></div>";
			if (c.open) {
				var kinds = options.checkKinds.map(function (k) {
					return "<option value=\"" + esc(k) + "\"" + (k === c.kind ? " selected" : "") + ">" + esc(k) + "</option>";
				}).join("");
				html += "<div class=\"im-check-edit\"><div class=\"im-fields\"><div class=\"im-field im-narrow\" style=\"flex-basis:180px\"><label>종류</label><select class=\"im-check-kind\">" + kinds + "</select></div>"
					+ "<div class=\"im-field\"><label>이름 (결과 화면에 보입니다)</label><input type=\"text\" class=\"im-check-name\" /></div></div>"
					+ "<textarea class=\"im-check-spec im-mono\" rows=\"" + Math.min(16, Math.max(5, c.specJson.split("\n").length + 1)) + "\">" + esc(c.specJson) + "</textarea></div>";
			}
			return html + "</div>";
		}).join("");
		// 이름에 따옴표가 있어도 깨지지 않게 값은 따로 넣는다
		var rows = $("im-checks").querySelectorAll(".im-check");
		for (var i = 0; i < rows.length; i++) {
			if (checks[i].open) {
				rows[i].querySelector(".im-check-name").value = checks[i].name;
			}
		}
	}

	function addCheck() {
		readChecks();
		checks.push({ kind: "HTTP", name: "", specJson: SAMPLES.HTTP, open: true });
		dirty.group = true;
		renderChecks();
		$("im-checks").lastChild.scrollIntoView({ block: "nearest" });
	}

	function checkAction(event) {
		var row = event.target.closest(".im-check-row");
		if (!row) {
			return;
		}
		readChecks();
		var i = parseInt(row.parentNode.getAttribute("data-i"), 10);
		var button = event.target.closest("button[data-act]");
		var act = button ? button.getAttribute("data-act") : "toggle";
		if (act === "toggle") {
			checks[i].open = !checks[i].open;
		} else if (act === "del") {
			checks.splice(i, 1);
			dirty.group = true;
		} else if (act === "up" && i > 0) {
			checks.splice(i - 1, 0, checks.splice(i, 1)[0]);
			dirty.group = true;
		} else if (act === "down" && i < checks.length - 1) {
			checks.splice(i + 1, 0, checks.splice(i, 1)[0]);
			dirty.group = true;
		}
		renderChecks();
	}

	/** 종류를 바꿨고 내용이 본보기 그대로(또는 비었)면 새 종류의 본보기로 바꿔 준다 */
	function kindChanged(event) {
		if (!event.target.classList.contains("im-check-kind")) {
			return;
		}
		readChecks();
		var i = parseInt(event.target.closest(".im-check").getAttribute("data-i"), 10);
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
			sortOrder: $("im-g-order").value, checks: checks.map(function (c) {
				return { kind: c.kind, name: c.name, specJson: c.specJson };
			})
		};
		api("POST", BASE + "/groups", body).then(function () {
			return loadGroups();
		}).then(function () {
			// 대상을 바꿔 저장했으면 그 과제로 따라간다. 펼쳐 둔 항목은 그대로 둔다
			var open = checks.map(function (c) {
				return c.open;
			});
			dirty.group = false;
			if (body.taskId !== selected) {
				select(body.taskId, "checks");
			}
			fillGroupForm(findBy(groups, "groupId", body.groupId));
			open.forEach(function (value, i) {
				if (checks[i]) {
					checks[i].open = value;
				}
			});
			renderChecks();
			$("im-sub-checks").textContent = "확인 항목 " + checkCount(selected);
			renderTasks();
			say("im-g-status", "저장했습니다.", true);
		}).catch(function (e) {
			say("im-g-status", e.message, false);
		});
	}

	function deleteGroup() {
		if (!editingGroup || !window.confirm("묶음 '" + editingGroup.groupId + "'와 그 항목을 지웁니다. 계속할까요?")) {
			return;
		}
		api("DELETE", BASE + "/groups/" + encodeURIComponent(editingGroup.groupId)).then(function () {
			return loadGroups();
		}).then(function () {
			dirty.group = false;
			select(selected, "checks");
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
		// 첫 과제를 요청문 쪽으로 연다. 과제가 없으면 새 과제
		select(tasks.length ? tasks[0].taskId : null, "request");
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

	/** 목록이나 표의 줄을 누르거나 Enter 로 고른다 */
	function onRow(container, handler) {
		function pick(event) {
			var row = event.target.closest("[data-key]");
			if (row) {
				handler(row.getAttribute("data-key"));
			}
		}
		$(container).addEventListener("click", pick);
		$(container).addEventListener("keydown", function (event) {
			if (event.key === "Enter") {
				pick(event);
			}
		});
	}

	onRow("im-tlist", function (key) {
		if (key !== selected && canLeave()) {
			select(key);
		}
	});
	onRow("im-plc-list", function (key) {
		selectPolicy(parseInt(key, 10));
	});
	document.querySelector(".im-tabs").addEventListener("click", function (event) {
		var tab = event.target.getAttribute("data-tab");
		if (tab) {
			showTab(tab);
		}
	});
	$("im-project").addEventListener("change", function () {
		if (!$("im-project").value || !canLeave()) {
			$("im-project").value = current ? current.projectId : "";
			return;
		}
		selectProject($("im-project").value);
	});
	$("im-search").addEventListener("input", renderTasks);
	$("im-sub-request").addEventListener("click", function () {
		showSub("request");
	});
	$("im-sub-checks").addEventListener("click", function () {
		showSub("checks");
	});
	$("im-tab-project").addEventListener("submit", saveProject);
	$("im-p-id").addEventListener("change", function () {
		fillProjectChoices($("im-p-id").value, null, null);
	});
	$("im-p-confirmBtn").addEventListener("click", confirmDb);
	$("im-p-baseBtn").addEventListener("click", runBaseCheck);
	$("im-result-close").addEventListener("click", function () {
		$("im-result").hidden = true;
	});
	$("im-p-delBtn").addEventListener("click", deleteProject);
	$("im-p-newBtn").addEventListener("click", function () {
		if (canLeave()) {
			resetProjectForm();
		}
	});
	$("im-tform").addEventListener("submit", saveTask);
	$("im-tform").addEventListener("input", function () {
		dirty.task = true;
	});
	$("im-t-newBtn").addEventListener("click", function () {
		if (canLeave()) {
			select(null);
		}
	});
	$("im-t-delBtn").addEventListener("click", deleteTask);
	$("im-gform").addEventListener("submit", saveGroup);
	$("im-gform").addEventListener("input", function () {
		dirty.group = true;
	});
	$("im-glist").addEventListener("click", pickGroup);
	$("im-g-delBtn").addEventListener("click", deleteGroup);
	$("im-c-add").addEventListener("click", addCheck);
	$("im-checks").addEventListener("click", checkAction);
	$("im-checks").addEventListener("keydown", function (event) {
		if (event.key === "Enter" && event.target.classList.contains("im-check-row")) {
			checkAction(event);
		}
	});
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
		return openFirst();
	}).catch(function (e) {
		say("im-p-status", "화면을 준비하지 못했습니다: " + e.message, false);
	});
})();
