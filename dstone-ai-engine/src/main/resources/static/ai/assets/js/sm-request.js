/**
 * 고객요청서 작성(ai/sm/request-write.html). 왼쪽은 대화와 첨부, 오른쪽은 요청서입니다.
 * 주소에 ?id=요청번호 가 있으면 그 요청을 이어서 쓰고, 없으면 새 요청을 시작합니다.
 * 원본은 서버의 요청 초안입니다. 직접 고친 내용은 바로 저장하고, 저장은 한 줄로 세워 순서대로 보냅니다.
 */
(function () {

	var Sm = DstoneSm;
	var el = Sm.el;
	var button = Sm.button;

	var Helper = DstoneSmHelper;
	/** 도우미에게 처음 건넬 만한 말 */
	var EXAMPLES = ["화면에 항목을 하나 더 보여 주면 좋겠습니다.", "무엇을 써야 할지 모르겠습니다.", "오류가 나서 신고하고 싶습니다."];

	var app, options, view, requestId, messageInput;
	var openTurns = {};   // 눌러서 펼쳐 둔 지난 대화
	// findings: undefined=아직 점검을 부탁하지 않음, null=살펴보는 중, 목록=결과, Error=실패. 다시 점검하기 전까지 남긴다
	// checked: 점검을 부탁할 때의 요청서. 지금과 다르면 결과가 낡았다고 알린다. prefill: 지적을 입력칸에 채워 둔 글
	var state = { step: 1, current: 0, tab: "chat", busy: null, changed: [], undo: [], pending: [], typed: "", findings: undefined, checked: null, prefill: null };
	var saving = Promise.resolve();
	var freeTimer = null;

	document.addEventListener("DOMContentLoaded", function () {
		app = document.getElementById("sm-app");
		requestId = new URLSearchParams(location.search).get("id");
		Sm.api("GET", "options").then(function (result) {
			options = result;
			if (!requestId) {
				showStart();
				return;
			}
			return reload().then(function () {
				if (!view.editable) {
					location.replace("/ai/sm/request-list.html?id=" + encodeURIComponent(requestId));
					return;
				}
				render();
			});
		}).catch(function (error) {
			Sm.fill(app, el("div", { "class": "ai-panel", text: error.message }));
		});
	});

	/* ============================== 시작 ============================== */

	/**
	 * <pre>
	 * 새 요청 시작: 먼저 시스템을 고르고(카드), 그다음 어떤 일인지 고릅니다.
	 * 시스템 카드에는 현업에게 보이는 설명과, 전에 요청한 시스템이면 "최근에 요청함"이 붙습니다.
	 * 처음에는 아무것도 고르지 않은 상태라 잘못 고른 채 시작하지 않습니다(시스템이 하나뿐이면 골라 둡니다).
	 * </pre>
	 */
	function showStart() {
		if (!options.projects.length) {
			Sm.fill(app, el("div", { "class": "ai-panel", text: "요청서를 쓸 수 있는 시스템이 없습니다. 전산팀에 문의해 주십시오." }));
			return;
		}
		var chosen = options.projects.length === 1 ? options.projects[0].projectId : null;
		var systems = el("div", { "class": "sm-systems", role: "radiogroup", "aria-label": "대상 시스템" });
		var kinds = el("div", { "class": "sm-start" });
		var free = el("p", {});
		function start(title, mode) {
			if (!chosen) {
				Sm.toast("먼저 시스템을 골라 주세요.");
				return;
			}
			Sm.api("POST", "requests", { projectId: chosen, title: title, mode: mode }).then(function (result) {
				location.href = "/ai/sm/request-write.html?id=" + encodeURIComponent(result.requestId);
			}).catch(Sm.fail);
		}
		function card(title, description) {
			return el("button", { type: "button", onclick: function () { start(null, "talk"); } },
				[el("b", { text: title }), el("span", { "class": "sm-muted", text: description })]);
		}
		function draw() {
			Sm.fill(systems, options.projects.map(function (one) {
				return el("button", { type: "button", role: "radio", "aria-pressed": chosen === one.projectId ? "true" : "false",
					onclick: function () { chosen = one.projectId; draw(); } }, [
					el("div", {}, [el("b", { text: one.projectName }), one.lastRequestedAt ? el("span", { "class": "sm-recent", text: " 최근에 요청함" }) : null]),
					el("span", { "class": "sm-muted", text: one.userDescription || "" })]);
			}));
			kinds.className = "sm-start" + (chosen ? "" : " sm-locked");
			Sm.fill(kinds, [
				card("화면 개선", "항목 추가, 순서 변경, 내려받기"),
				card("새 기능 요청", "지금은 수작업으로 하는 업무를 시스템에서"),
				card("오류 신고", "동작하지 않거나 값이 이상한 경우")]);
			Sm.fill(free, button("정해진 순서 없이 자유롭게 작성하기", function () { start(null, "free"); }, "optional", !chosen));
		}
		draw();
		Sm.fill(app, [
			el("section", { "class": "cs-page-head" }, [el("h2", { text: "무엇을 도와드릴까요?" }),
				el("p", { text: "바꾸고 싶은 시스템을 고르고, 가까운 일을 선택해 주십시오. 한 요청에 여러 사안을 담을 수 있습니다." })]),
			Sm.guide("write-start", ["1. 바꾸고 싶은 시스템을 골라 주세요.",
				"2. 가장 가까운 일을 누르면 도우미와 대화하며 요청서를 씁니다.",
				"직접 쓰고 싶으면 맨 아래 '자유롭게 작성하기'를 눌러 주세요."], "시스템은 보내기 전까지 바꿀 수 있습니다. 내용도 나중에 자유롭게 고칠 수 있습니다."),
			el("h3", { "class": "sm-start-step", text: "1. 어느 시스템을 바꾸고 싶으신가요?" }),
			systems,
			el("h3", { "class": "sm-start-step", text: "2. 어떤 일인가요?" }),
			kinds,
			free
		]);
	}

	/** 보내기 전에 대상 시스템을 바꾼다. 첨부 파일도 서버가 함께 옮긴다 */
	function changeSystem() {
		var dialog = Sm.modal("대상 시스템 바꾸기");
		var chosen = view.request.projectId;
		var list = el("div", { "class": "sm-systems" });
		var ok = button("이 시스템으로 바꾸기", function () {
			if (chosen === view.request.projectId) {
				dialog.close();
				return;
			}
			ok.disabled = true;
			flush().then(function () {
				return Sm.api("POST", Sm.requestPath(requestId, "/project"), { projectId: chosen });
			}).then(function () {
				dialog.close();
				Sm.toast("대상 시스템을 바꿨습니다. 첨부 파일도 함께 옮겼습니다.");
				return reload().then(render);
			}).catch(function (error) {
				ok.disabled = false;
				Sm.fail(error);
			});
		});
		function draw() {
			Sm.fill(list, options.projects.map(function (one) {
				return el("button", { type: "button", "aria-pressed": chosen === one.projectId ? "true" : "false", onclick: function () { chosen = one.projectId; draw(); } }, [
					el("b", { text: one.projectName }), el("span", { "class": "sm-muted", text: one.userDescription || "" })]);
			}));
		}
		draw();
		Sm.fill(dialog.body, [el("p", { "class": "sm-muted", text: "보내기 전까지 바꿀 수 있습니다. 적은 내용과 첨부 파일은 그대로 남습니다." }), list,
			el("div", { "class": "sm-actions" }, [button("취소", dialog.close, "plain"), ok])]);
	}

	/* ============================== 읽기와 저장 ============================== */

	function reload() {
		return Sm.api("GET", Sm.requestPath(requestId)).then(function (result) {
			view = result;
			state.current = Math.min(state.current, view.content.items.length - 1);
			if (view.content.items.length === 1 && view.content.items[0].mode === "free" && view.messages.length <= 1) {
				state.tab = "draft";
			}
		});
	}

	function item() {
		return view.content.items[state.current];
	}

	function itemName(one) {
		return one.id + " " + (one.name || "새 항목");
	}

	function copy(value) {
		return JSON.parse(JSON.stringify(value));
	}

	/** 바꾸기 전 모습을 남긴다([되돌리기]) */
	function remember(content) {
		state.undo.push(content || copy(view.content));
		if (state.undo.length > 20) {
			state.undo.shift();
		}
	}

	/** 지금 화면의 내용을 저장한다. quiet면 입력 중이므로 화면을 다시 그리지 않는다 */
	function save(quiet) {
		clearTimeout(freeTimer);
		freeTimer = null;
		saving = saving.then(function () {
			var revision = view.request.revision;
			return Sm.api("PUT", Sm.requestPath(requestId), { title: view.request.title, content: view.content, revision: revision }).then(function () {
				view.request.revision = revision + 1;
				if (view.request.status === "CONFIRM_WAIT") {
					view.request.status = "REVIEW";
				}
			});
		}).catch(function (error) {
			Sm.fail(error);
			return reload().then(render);
		});
		if (!quiet) {
			render();
		}
		return saving;
	}

	/** 아직 보내지 않은 입력을 저장하고 끝날 때까지 기다린다 */
	function flush() {
		if (freeTimer) {
			save(true);
		}
		return saving;
	}

	function change(action) {
		if (state.busy) {
			return;
		}
		remember();
		action();
		save();
	}

	function undo() {
		var last = state.undo.pop();
		if (!last || state.busy) {
			return;
		}
		last.seq = Math.max(last.seq, view.content.seq);
		view.content = last;
		state.current = Math.min(state.current, last.items.length - 1);
		Sm.toast("방금 변경한 내용을 되돌렸습니다.");
		save();
	}

	/* ============================== 대화 ============================== */

	function say(text, attachmentIds, after) {
		if (state.busy) {
			return;
		}
		if (state.prefill && text === state.prefill.trim() && !state.pending.length) {
			Sm.toast("'제 답:' 뒤에 답을 적어 주세요.");
			return;
		}
		var ids = attachmentIds || state.pending.map(function (file) { return file.attachmentId; });
		if (!text && !ids.length) {
			return;
		}
		var before = copy(view.content);
		var sent = state.pending;
		state.busy = ids.length ? "첨부 파일을 확인하고 있습니다…" : "요청서에 정리하고 있습니다…";
		state.typed = "";
		state.pending = [];
		view.messages.push({ role: "user", body: text + sent.map(function (file) { return "\n📎 " + file.fileName; }).join("") });
		render();
		flush().then(function () {
			return Sm.api("POST", Sm.requestPath(requestId, "/messages"), { itemId: item().id, text: text, attachmentIds: ids });
		}).then(function (result) {
			return reload().then(function () {
				state.busy = null;
				state.changed = result.changed || [];
				if (state.changed.length) {
					remember(before);
				}
				if (after) {
					after();
				}
				render();
				if (result.newItem) {
					suggestItem(result.newItem);
				}
			});
		}).catch(function (error) {
			// 입력한 말과 첨부는 그대로 되돌려, 다시 보낼 수 있게 한다.
			state.busy = null;
			state.typed = text;
			state.pending = sent;
			view.messages.pop();
			Sm.fail(error);
			render();
		});
	}

	function suggestItem(title) {
		var window_ = Sm.modal("새 사안을 따로 정리하시겠습니까?");
		Sm.fill(window_.body, [
			el("p", { text: "말씀하신 내용 중 \"" + title + "\"은(는) 다른 사안으로 보입니다." }),
			el("div", { "class": "sm-actions" }, [
				button("지금 항목에 그대로 둡니다", window_.close, "plain"),
				button("새 항목으로 추가", function () {
					window_.close();
					addItem(title);
				})
			])
		]);
	}

	function upload(files) {
		if (state.busy || !files.length) {
			return;
		}
		// 크기 상한을 넘는 파일은 보내지 않는다(서버가 받다 말고 연결을 끊어 원인이 안 보일 수 있다)
		var limit = options.maxFileBytes || 0;
		var tooLarge = [];
		var list = Array.prototype.slice.call(files).filter(function (file) {
			if (limit && file.size > limit) {
				tooLarge.push(file.name + "(" + (file.size / 1048576).toFixed(1) + "MB)");
				return false;
			}
			return true;
		});
		if (tooLarge.length) {
			Sm.fail(new Error("파일 하나는 " + Math.floor(limit / 1048576) + "MB까지 올릴 수 있습니다: " + tooLarge.join(", ")));
		}
		if (!list.length) {
			return;
		}
		state.busy = "파일을 올리고 있습니다…";
		render();
		var chain = flush();
		list.forEach(function (file) {
			chain = chain.then(function () {
				var form = new FormData();
				form.append("file", file, file.name || "capture.png");
				form.append("itemId", item().id);
				return Sm.api("POST", Sm.requestPath(requestId, "/attachments"), form).then(function (result) {
					state.pending.push({ attachmentId: result.attachmentId, fileName: file.name || "capture.png" });
				});
			});
		});
		chain.catch(Sm.fail).then(function () {
			return reload();
		}).then(function () {
			state.busy = null;
			render();
		}).catch(Sm.fail);
	}

	function removeAttachment(attachment) {
		if (state.busy) {
			return;
		}
		Sm.confirmBox("첨부 파일 삭제", [attachment.fileName + " 파일을 삭제합니다."], "삭제", true).then(function (ok) {
			if (!ok) {
				return;
			}
			Sm.api("DELETE", Sm.requestPath(requestId, "/attachments/" + attachment.attachmentId)).then(function () {
				state.pending = state.pending.filter(function (file) { return file.attachmentId !== attachment.attachmentId; });
				return reload();
			}).then(render).catch(Sm.fail);
		});
	}

	/* ============================== 항목 ============================== */

	function addItem(name) {
		change(function () {
			var content = view.content;
			var seq = content.seq + 1;
			content.seq = seq;
			content.items.push({ id: "R-" + (seq < 10 ? "0" : "") + seq, name: name || "", mode: "talk", free: "", fields: {}, extra: [] });
			state.current = content.items.length - 1;
			state.tab = "draft";
		});
	}

	function removeItem() {
		if (state.busy) {
			return;
		}
		Sm.confirmBox("항목 삭제", [itemName(item()) + " 항목을 삭제합니다.", "[되돌리기]로 되살릴 수 있습니다."], "삭제", true).then(function (ok) {
			if (!ok) {
				return;
			}
			change(function () {
				view.content.items.splice(state.current, 1);
				state.current = Math.max(0, state.current - 1);
			});
		});
	}

	function isBlank(one) {
		return !(one.free || "").trim() && !Object.keys(one.fields).length && !one.extra.length;
	}

	/** 비워 두고 보내도 되는 칸인가 */
	function optional(key) {
		return options.optionalFields.indexOf(key) >= 0;
	}

	function remaining(one) {
		if (one.mode === "free") {
			return [];
		}
		return Object.keys(options.fields).filter(function (key) {
			return one.fields[key] ? one.fields[key].status === "assumed" : !optional(key);
		}).map(function (key) { return options.fields[key]; });
	}

	/** 자유 작성 글을 칸으로 나눠 달라고 한다. 방식은 답을 받은 뒤에 바꿔, 나눈 내용이 모두 '확인 필요'가 되게 한다 */
	function organize() {
		var target = item();
		if (!(target.free || "").trim()) {
			Sm.toast("먼저 내용을 작성해 주십시오.");
			return;
		}
		var id = target.id;
		say(id + " 항목의 자유 작성 글을 항목별 칸으로 나눠 정리해 주십시오.", [], function () {
			view.content.items.forEach(function (one) {
				if (one.id === id && Object.keys(one.fields).length) {
					one.mode = "talk";
					save(true);
				}
			});
		});
	}

	/* ============================== 화면: 작성 ============================== */

	function render() {
		if (state.step === 2) {
			renderCheck();
		} else if (state.step === 3) {
			renderSend();
		} else {
			renderWrite();
		}
		state.changed = [];
	}

	function go(step) {
		return flush().then(function () {
			state.step = step;
			render();
			window.scrollTo(0, 0);
		});
	}

	function draft() {
		return view.request.status === "DRAFT";
	}

	function head() {
		var title = el("input", { type: "text", "class": "sm-title", "aria-label": "요청 제목", value: view.request.title, maxlength: 200,
			disabled: !!state.busy, onchange: function () {
				if (title.value.trim()) {
					view.request.title = title.value.trim();
					save();
				}
			} });
		var parts = [title,
			el("div", { "class": "sm-sysbar" }, [el("span", { "class": "sm-muted", text: "대상 시스템" }), el("b", { text: view.request.projectName || view.request.projectId }),
				draft() && options.projects.length > 1 ? button("바꾸기", changeSystem, "plain", !!state.busy) : null,
				el("span", { "class": "sm-muted", text: (draft() ? "보내기 전까지 바꿀 수 있습니다  ·  " : "") + "자동 저장됩니다  ·  지금 차례: "
					+ Sm.turnOf(view.request.status) + "  ·  항목 " + view.content.items.length + "건" }), Sm.statusTag(view.request.status)])];
		if (draft()) {
			parts.push(Sm.steps(["작성", "확인", "보내기"], state.step - 1));
		} else {
			parts.push(el("div", { "class": "sm-note", text: "전산팀에 보낸 요청입니다. 고친 내용은 바로 전달됩니다." }));
		}
		return el("div", {}, parts);
	}

	function openQuestions() {
		return view.feedback.filter(function (one) { return !one.answer; });
	}

	function renderWrite() {
		var tabs = el("div", { "class": "sm-tabs sm-mobile-tabs" }, [["chat", "대화"], ["draft", "요청서"]].map(function (one) {
			var tab = button(one[1], function () { state.tab = one[0]; render(); }, "plain");
			if (state.tab === one[0]) {
				tab.classList.add("sm-tab-on");
			}
			return tab;
		}));
		var questions = openQuestions().length ? el("div", { "class": "sm-warn sm-between" }, [
			el("span", { text: "전산팀의 질문이 " + openQuestions().length + "건 있습니다." }),
			el("a", { href: "/ai/sm/request-list.html?id=" + encodeURIComponent(requestId), text: "답변하러 가기" })]) : null;
		var guide = Sm.guide("write", ["오른쪽 도우미에게 하고 싶은 일을 말하듯 적어 주세요. 왼쪽 요청서가 채워집니다.",
			"'확인 필요' 칸은 맞으면 [맞습니다], 틀리면 [직접 수정]을 눌러 주세요.",
			"다 되었으면 [전체 확인]을 눌러 보내기로 넘어갑니다."], "파일 첨부, 항목별 정리 맡기기, 칸 추가는 필요할 때만 쓰세요. 내용은 자동으로 저장됩니다.");
		Sm.fill(app, [head(), guide, questions, tabs, el("div", { "class": "sm-cols", "data-tab": state.tab }, [draftPanel(), chatPanel()])]);
		Helper.follow(app.querySelector(".sm-log"));
		var changed = app.querySelector(".sm-flash");
		var fields = app.querySelector(".sm-fields");
		// 그림이 바뀌었으면 그림으로, 아니면 바뀐 칸이 보이지 않을 때만 그 칸으로 옮긴다.
		if (state.changed.indexOf(item().id + ".desired") >= 0 && toDrawing()) {
			return;
		}
		if (changed && changed.offsetTop + changed.offsetHeight > fields.clientHeight) {
			fields.scrollTop = changed.offsetTop - 8;
		}
	}

	/** 그림에서 누른 곳을 도우미에게 할 말에 채운다 */
	function pickOptions(one) {
		return { news: one.news, pick: state.busy ? null : function (where) {
			var typed = messageInput ? messageInput.value.trim() : "";
			askHelper((typed ? typed + "\n" : "") + where + ": ");
		} };
	}

	/**
	 * 지금 요청서에 있는 그림과 같은 그림이 든 말이면 그림 자리에 [그림 보기]를 둔다. 대화 창은 좁아 표가 잘린다.
	 * 그 뒤에 고쳐진 옛 그림은 글로 둔다
	 */
	function drawnMessage(message) {
		for (var i = 0; i < view.content.items.length; i++) {
			var desired = view.content.items[i].fields.desired;
			var drawing = desired ? DstoneSmScreen.drawingOf(desired.text) : "";
			var at = drawing ? message.body.indexOf(drawing) : -1;
			if (at >= 0) {
				return [el("div", { text: message.body.slice(0, at).trim() }), button("그림 보기", showDrawing.bind(null, i), "plain"),
					el("div", { text: message.body.slice(at + drawing.length).trim() })];
			}
		}
		return null;
	}

	function showDrawing(index) {
		if (!state.busy) {
			state.current = index;
			state.tab = "draft";
			render();
		}
		toDrawing();
	}

	/** 요청서를 그림이 있는 곳으로 옮긴다 */
	function toDrawing() {
		var fields = app.querySelector(".sm-fields");
		var drawing = fields && fields.querySelector(".sm-draw");
		if (drawing) {
			fields.scrollTop += drawing.closest(".sm-field").getBoundingClientRect().top - fields.getBoundingClientRect().top - 8;
		}
		return !!drawing;
	}

	function chatPanel() {
		var log = el("div", { "class": "sm-log", "aria-live": "polite" }, Helper.conversation(view.messages, { open: openTurns, node: function (message) {
			if (message.role === "user") {
				return Helper.mine(message.body);
			}
			var drawn = drawnMessage(message);
			return el("div", drawn ? { "class": "sm-msg sm-msg-drawn" } : { "class": "sm-msg", text: message.body }, drawn || []);
		} }));
		var last = view.messages[view.messages.length - 1];
		var waiting = !!state.busy;
		var picker = null;
		if (waiting) {
			log.appendChild(Helper.waiting(state.busy));
		} else if (last && last.role === "assistant" && last.choices && last.choices.length) {
			// 여러 개를 고를 수 있다. 고른 것은 입력칸에 쌓이고 [보내기]로 한꺼번에 보낸다
			picker = Helper.picks("고를 수 있는 답", last.choices.concat("잘 모르겠습니다").map(String), function () { return messageInput; }, function () { return state.typed; }, function (text) {
				state.typed = text;
			}, false, "잘 모르겠습니다");
			log.appendChild(picker.node);
		}
		var file = el("input", { type: "file", multiple: true, hidden: true, onchange: function () { upload(file.files); } });
		var pending = state.pending.length ? el("div", { "class": "sm-files" }, [el("span", { "class": "sm-muted", text: "[보내기]를 누르면 함께 확인합니다:" })]
			.concat(state.pending.map(function (one) { return el("span", { text: "📎 " + one.fileName }); }))) : null;
		var started = view.messages.some(function (message) { return message.role === "user"; });
		var composer = Helper.composer({ value: state.typed, waiting: waiting, maxlength: 8000,
			placeholder: "하고 싶은 일을 편하게 적어 주세요.",
			onInput: function (text) {
				state.typed = text;
				if (picker) {
					picker.sync();
				}
			},
			onSend: function (text) { say(text.trim()); },
			onPaste: function (event) {
				if (event.clipboardData.files.length) {
					event.preventDefault();
					upload(event.clipboardData.files);
				}
			},
			lead: button("파일 첨부", function () { file.click(); }, "optional", waiting),
			above: [started ? null : Helper.examples("이렇게 시작해 보세요", EXAMPLES, function (text) {
				state.typed = text;
				messageInput.value = text;
				messageInput.focus();
			}, waiting),
				el("div", { "class": "sm-muted", text: "화면 캡처는 붙여 넣거나(Ctrl+V) 끌어다 놓으세요. 이름·연락처 같은 개인정보는 가리고 올려 주세요." }), pending, file] });
		messageInput = composer.area;
		var node = composer.node;
		node.ondragover = function (event) { event.preventDefault(); node.classList.add("sm-drag"); };
		node.ondragleave = function () { node.classList.remove("sm-drag"); };
		node.ondrop = function (event) { event.preventDefault(); node.classList.remove("sm-drag"); upload(event.dataTransfer.files); };
		return el("section", { "class": "ai-panel sm-chat", "aria-label": "도우미 대화" },
			[Helper.head("요청서 작성", "말씀하신 내용을 요청서로 정리해 드리고, 모자란 것은 여쭤 봅니다.", null), log, node]);
	}

	function box(label, tag, bodyText, actions, flash) {
		return el("div", { "class": "sm-field" + (flash ? " sm-flash" : "") }, [
			el("div", { "class": "sm-field-head" }, [el("span", { text: label }), tag]),
			bodyText && typeof bodyText !== "string" ? el("div", {}, bodyText)
				: el("div", { "class": bodyText ? "sm-pre" : "sm-empty", text: bodyText || "아직 작성하지 않았습니다" }),
			actions ? el("div", { "class": "sm-actions" }, actions) : null]);
	}

	/** 칸 하나를 그 자리에서 고친다 */
	function edit(target, label, value, apply) {
		if (state.busy) {
			return;
		}
		var area = el("textarea", { "aria-label": label, value: value, rows: 4 });
		Sm.fill(target, [el("div", { "class": "sm-field-head", text: label }), area, el("div", { "class": "sm-actions" }, [
			button("취소", render, "link"),
			button("저장", function () { change(function () { apply(area.value.trim()); }); })])]);
		area.focus();
	}

	/** 오른쪽 도우미 입력칸에 물을 말을 채우고 눈에 띄게 한다(좁은 화면이면 대화 탭으로 옮긴다) */
	function askHelper(text) {
		state.typed = text;
		if (state.tab !== "chat" && window.matchMedia("(max-width: 900px)").matches) {
			state.tab = "chat";
			render();
		}
		if (messageInput) {
			messageInput.value = text;
			messageInput.focus();
			messageInput.classList.add("sm-flash-input");
			setTimeout(function () { messageInput.classList.remove("sm-flash-input"); }, 1600);
		}
	}

	function fieldBox(one, key) {
		var value = one.fields[key];
		var label = options.fields[key];
		var tag = !value ? (optional(key) ? el("span", { "class": "sm-tag sm-tag-off", text: "비워도 됩니다" }) : null) : value.status === "assumed" ? el("span", { "class": "sm-tag sm-tag-warn", text: "확인 필요" })
			: el("span", { "class": "sm-tag sm-tag-ok", text: "✔ 작성됨" });
		var node;
		var actions = [];
		if (value && value.status === "assumed") {
			actions.push(button("맞습니다", function () { change(function () { value.status = "confirmed"; }); }, "link", !!state.busy));
		}
		if (!value) {
			// 빈 칸은 무엇을 적을지 도우미에게 물어보게 한다(입력칸에 채우기만 하고 보내는 것은 사람이다)
			actions.push(button("도우미에게 묻기", function () { askHelper("'" + label + "'에는 무엇을 적으면 되나요? 제 요청에 맞게 예를 들어 주세요."); }, "link", !!state.busy));
		}
		actions.push(button("직접 수정", function () {
			edit(node, label, value ? value.text : "", function (text) {
				if (text) {
					one.fields[key] = { text: text, status: "confirmed", source: "user" };
				} else {
					delete one.fields[key];
				}
			});
		}, "link", !!state.busy));
		var drawn = value && key === "desired" ? DstoneSmScreen.inText(value.text, DstoneSmScreen.drawingOf(value.text), pickOptions(one)) : null;
		if (drawn) {
			drawn.push(el("p", { "class": "sm-muted", text: "고칠 곳이 있으면 그림에서 그곳을 눌러 도우미에게 말해 주세요." }));
		}
		node = box(label, tag, drawn || value && value.text, actions, state.changed.indexOf(one.id + "." + key) >= 0);
		if (value && value.suggestion) {
			node.appendChild(el("div", { "class": "sm-warn" }, [
				el("div", { "class": "sm-muted", text: "도우미의 수정 제안" }), el("div", { "class": "sm-pre", text: value.suggestion }),
				el("div", { "class": "sm-actions" }, [
					button("그대로 둡니다", function () { change(function () { delete value.suggestion; }); }, "link", !!state.busy),
					button("제안대로 바꿉니다", function () {
						change(function () { value.text = value.suggestion; delete value.suggestion; value.status = "confirmed"; });
					}, "link", !!state.busy)])]));
		}
		return node;
	}

	function extraBox(one, extra, index) {
		var node;
		node = box(extra.label, el("span", { "class": "sm-tag sm-tag-info", text: "직접 추가" }), extra.text, [
			button("삭제", function () { change(function () { one.extra.splice(index, 1); }); }, "link", !!state.busy),
			button("직접 수정", function () { edit(node, extra.label, extra.text, function (text) { extra.text = text; }); }, "link", !!state.busy)]);
		return node;
	}

	function addExtra(one, list) {
		if (state.busy) {
			return;
		}
		var name = el("input", { type: "text", "class": "sm-wide", maxlength: 100, placeholder: "칸 이름 (받고 싶은 내용을 짧게)", "aria-label": "칸 이름" });
		var form = el("div", { "class": "sm-field" }, [name, el("div", { "class": "sm-actions" }, [button("취소", render, "link"), button("추가", function () {
			if (name.value.trim()) {
				change(function () { one.extra.push({ label: name.value.trim(), text: "" }); });
			}
		})])]);
		list.appendChild(form);
		list.scrollTop = list.scrollHeight;
		name.focus();
	}

	function attachmentList(one) {
		var mine = view.attachments.filter(function (file) { return file.itemId === one.id || !file.itemId; });
		if (!mine.length) {
			return null;
		}
		return el("div", { "class": "sm-field" }, [el("div", { "class": "sm-field-head", text: "첨부" })].concat(mine.map(function (file) {
			var read = file.contentText ? "도우미가 읽은 내용" : "내용을 읽지 않았습니다";
			return el("div", {}, [el("div", { "class": "sm-row" }, [
				el("a", { href: "/console/sm/" + Sm.requestPath(requestId, "/attachments/" + file.attachmentId), target: "_blank", text: "📎 " + file.fileName }),
				button("삭제", function () { removeAttachment(file); }, "link", !!state.busy)]),
				el("details", {}, [el("summary", { "class": "sm-muted", text: read }), el("div", { "class": "sm-pre sm-muted", text: file.contentText || "" })])]);
		})));
	}

	function draftPanel() {
		var one = item();
		var left = remaining(one);
		var tabs = el("div", { "class": "sm-itemtabs" }, view.content.items.map(function (other, index) {
			var mark = isBlank(other) || remaining(other).length ? "● " : "✔ ";
			return el("button", { type: "button", "class": index === state.current ? "sm-on" : "kn-plain", text: mark + itemName(other), title: itemName(other),
				disabled: !!state.busy, onclick: function () { flush().then(function () { state.current = index; render(); }); } });
		}).concat(button("+ 항목 추가", function () { addItem(""); }, "link", !!state.busy)));
		var name = el("input", { type: "text", "class": "sm-wide", maxlength: 200, placeholder: "항목 이름", "aria-label": "항목 이름", value: one.name,
			disabled: !!state.busy, onchange: function () { change(function () { one.name = name.value.trim(); }); } });
		var mode = el("div", { "class": "sm-mode", role: "radiogroup", "aria-label": "작성 방식" }, [["talk", "항목별 작성"], ["free", "자유 작성"]].map(function (kind) {
			var radio = el("input", { type: "radio", name: "sm-mode", checked: one.mode === kind[0], disabled: !!state.busy,
				onchange: function () { change(function () { one.mode = kind[0]; }); } });
			return el("label", {}, [radio, " " + kind[1]]);
		}));
		var list = el("div", { "class": "sm-fields" }, [findingsNote(one), name]);
		if (one.mode === "free") {
			var free = el("textarea", { "aria-label": "자유 작성 내용", rows: 9, maxlength: 20000, value: one.free, disabled: !!state.busy,
				placeholder: "원하는 대로 작성해 주십시오. 메일이나 메신저 내용을 붙여 넣으셔도 됩니다.",
				oninput: function () {
					one.free = free.value;
					clearTimeout(freeTimer);
					freeTimer = setTimeout(function () { save(true); }, 1500);
				},
				onchange: function () {
					if (freeTimer) {
						save(true);
					}
				} });
			list.appendChild(free);
			list.appendChild(el("div", { "class": "sm-actions" }, button("도우미에게 항목별 정리 맡기기", organize, "optional", !!state.busy)));
		} else {
			if ((one.free || "").trim()) {
				list.appendChild(box("작성한 원문", null, one.free));
			}
			Object.keys(options.fields).forEach(function (key) { list.appendChild(fieldBox(one, key)); });
		}
		one.extra.forEach(function (extra, index) { list.appendChild(extraBox(one, extra, index)); });
		list.appendChild(el("div", { "class": "sm-actions" }, button("+ 칸 추가", function () { addExtra(one, list); }, "link", !!state.busy)));
		var files = attachmentList(one);
		if (files) {
			list.appendChild(files);
		}
		var note = one.mode === "free" ? "자유 작성 항목은 작성한 내용 그대로 보낼 수 있습니다."
			: left.length ? "다음 내용을 알려 주시면 정확히 전달됩니다: " + left.join(", ") : "이 항목에 필요한 내용이 모두 작성되었습니다.";
		return el("section", { "class": "ai-panel sm-draft", "aria-label": "요청서" }, [
			el("div", { "class": "sm-between" }, [el("h3", { text: "요청서" }), el("div", {}, [
				state.undo.length ? button("↶ 되돌리기", undo, "link", !!state.busy) : null,
				view.content.items.length > 1 ? button("항목 삭제", removeItem, "link", !!state.busy) : null])]),
			tabs, mode, list,
			el("div", { "class": left.length ? "sm-warn" : "sm-note", text: note }),
			el("div", { "class": draft() ? "sm-actions sm-spread-ends" : "sm-actions" }, draft()
				? [button("삭제", remove, "link", !!state.busy), button("전체 확인", function () { go(2); }, null, !!state.busy)]
				: [el("a", { "class": "cs-btn", href: "/ai/sm/request-list.html?id=" + encodeURIComponent(requestId), text: "요청 상세 보기" })])]);
	}

	function remove() {
		Sm.removeDraft(requestId, view.request.title, function () {
			location.href = "/ai/sm/request-list.html";
		});
	}

	/* ============================== 화면: 확인 ============================== */

	/** 점검이 보는 것(요청서 내용과 첨부) */
	function snapshot() {
		return JSON.stringify([view.content.items, view.attachments.map(function (file) { return file.attachmentId; })]);
	}

	function outdated() {
		return state.checked !== null && state.checked !== snapshot();
	}

	function check() {
		state.findings = null;
		state.checked = snapshot();
		render();
		Sm.api("POST", Sm.requestPath(requestId, "/check")).then(function (result) {
			state.findings = result.findings || [];
		}).catch(function (error) {
			state.findings = error;
		}).then(function () {
			if (state.step === 2) {
				render();
			}
		});
	}

	function itemIndex(itemId) {
		return view.content.items.map(function (one) { return one.id; }).indexOf(itemId);
	}

	/** 항목 하나의 지금 내용 */
	function itemText(itemId) {
		var index = itemIndex(itemId);
		return index < 0 ? null : JSON.stringify(view.content.items[index]);
	}

	/** 고치러 갔다가 항목이 바뀌어 돌아온 지적인가. 항목을 지웠어도 고친 것으로 본다 */
	function touched(finding) {
		return finding.at !== undefined && finding.at !== itemText(finding.itemId);
	}

	/** 점검에서 짚은 곳에 답한 말의 머리글. SmChatService.FINDING_PREFIX와 같아야 한다 */
	var FINDING_PREFIX = "[점검에서 짚은 곳] ";

	/** 이 지적에 이미 답을 보냈는가. 답이 "지금 내용이 맞다"이면 요청서는 바뀌지 않아 대화에서 찾는다 */
	function answered(finding) {
		return view.messages.some(function (message) {
			return message.role === "user" && (message.body || "").indexOf(FINDING_PREFIX + finding.message) === 0;
		});
	}

	/** 짚은 곳을 고치러 간다. 답만 덧붙이면 되게 입력칸에 지적을 채워 두되, 보내지 않은 글이 있으면 건드리지 않는다 */
	function fix(finding) {
		finding.at = itemText(finding.itemId); // 고치러 간 때의 항목. 돌아와서 달라졌으면 고친 것으로 본다
		if (!state.typed.trim() || state.typed === state.prefill) {
			state.prefill = FINDING_PREFIX + finding.message + "\n제 답: ";
			state.typed = state.prefill;
		}
		goEdit(itemIndex(finding.itemId)).then(function () {
			if (messageInput && !messageInput.disabled && state.typed === state.prefill) {
				messageInput.focus({ preventScroll: true });
				messageInput.setSelectionRange(messageInput.value.length, messageInput.value.length);
			}
		});
	}

	/** 작성 화면의 요청서 위에, 이 항목과 요청 전체에 대한 지적을 보여 준다. 없으면 null */
	function findingsNote(one) {
		if (!draft() || !Array.isArray(state.findings)) {
			return null;
		}
		var mine = state.findings.filter(function (finding) { return finding.itemId === one.id || itemIndex(finding.itemId) < 0; });
		if (!mine.length) {
			return null;
		}
		return el("div", { "class": "sm-note sm-findings-note" }, [
			el("b", { text: "도우미가 짚은 곳" }),
			outdated() ? el("div", { "class": "sm-muted", text: "고치기 전의 점검 결과입니다." }) : null,
			el("ul", { "class": "sm-findings" }, mine.map(function (finding) {
				return el("li", { text: (finding.itemId ? "" : "요청 전체 · ") + finding.message });
			})),
			el("div", { "class": "sm-actions" }, button("확인 화면으로 돌아가기", function () { go(2); }, "plain", !!state.busy))]);
	}

	function goEdit(index) {
		state.current = index;
		state.tab = "draft";
		return go(1);
	}

	function summary(one, index) {
		var panel = el("div", { "class": "ai-panel" }, el("div", { "class": "sm-between" }, [el("h3", { text: itemName(one) }),
			button("수정", function () { goEdit(index); }, "link")]));
		if ((one.free || "").trim()) {
			panel.appendChild(box("작성한 원문", null, one.free));
		}
		Object.keys(options.fields).forEach(function (key) {
			var value = one.fields[key];
			if (one.mode === "free" && (!value || value.status === "assumed") || !value && optional(key)) {
				return;
			}
			var row = box(options.fields[key], null, value && value.text);
			if (value && value.status === "assumed") {
				row.appendChild(el("div", { "class": "sm-warn" }, ["도우미가 짐작해 작성했습니다. 확인하기 전에는 요청서에 넣지 않습니다.",
					el("div", { "class": "sm-actions" }, [button("수정", function () { goEdit(index); }, "plain"),
						button("맞습니다", function () { change(function () { value.status = "confirmed"; }); })])]));
			}
			panel.appendChild(row);
		});
		one.extra.forEach(function (extra) { panel.appendChild(box(extra.label, null, extra.text)); });
		if (isBlank(one)) {
			panel.appendChild(el("div", { "class": "sm-warn", text: "내용이 없는 항목입니다. 작성하거나 삭제해 주십시오." }));
		}
		return panel;
	}

	/** 도우미 점검. 부탁할 때만 살펴보고, 짚은 곳은 바로 고치러 갈 수 있게 한다 */
	function findingsPanel() {
		var found = state.findings;
		var body;
		if (found === undefined) {
			body = el("p", { "class": "sm-muted", text: "원하시면 보내기 전에 한 번 살펴 드립니다. 점검을 받지 않고 바로 보내셔도 됩니다." });
		} else if (found === null) {
			body = Helper.waiting("요청서를 살펴보고 있습니다…");
		} else if (found instanceof Error) {
			body = el("p", { text: "지금은 살펴보지 못했습니다. 다시 눌러 보시거나 그대로 진행하셔도 됩니다." });
		} else if (!found.length) {
			body = el("p", { text: "더 확인할 내용을 찾지 못했습니다. 이대로 보내셔도 좋습니다." });
		} else {
			body = el("ul", { "class": "sm-findings" }, found.map(function (finding) {
				var index = itemIndex(finding.itemId);
				var changed = touched(finding);
				var done = changed || answered(finding);
				return el("li", { "class": done ? "sm-finding-done" : "" }, [
					done ? el("b", { "class": "sm-finding-mark", text: changed ? "✓ 고침 " : "✓ 답함 " }) : null,
					el("span", { "class": "sm-finding-text", text: (finding.itemId ? finding.itemId + " · " : "") + finding.message }), " ",
					index >= 0 ? button(done ? "다시 고치기" : "이 항목 고치기", function () { fix(finding); }, "link") : null]);
			}));
		}
		return el("div", { "class": "ai-panel" }, [
			Helper.head("보내기 전 점검", "모호하거나 서로 어긋난 곳, 빠진 곳을 짚어 드립니다. 참고용이며 판정이 아닙니다.",
				button(found === undefined ? "점검 요청" : "다시 점검 요청", check, "plain", found === null)),
			Array.isArray(found) && outdated() ? el("div", { "class": "sm-warn", text: "점검한 뒤에 요청서가 바뀌었습니다. 아래는 고치기 전의 결과입니다." }) : null,
			body]);
	}

	function renderCheck() {
		var guide = Sm.guide("write-check", ["아래 내용이 전산팀에 그대로 전달됩니다. 읽고 틀린 곳은 [수정]해 주세요.",
			"원하면 도우미에게 [점검 요청]을 해 보세요.", "괜찮으면 [다음: 보내기]를 눌러 주세요."]);
		Sm.fill(app, el("div", { "class": "sm-narrow" }, [head(), guide, findingsPanel(),
			el("p", { "class": "sm-muted", text: "전산팀에는 아래 내용으로 전달됩니다." })]
			.concat(view.content.items.map(summary), [
				view.attachments.length ? el("p", { "class": "sm-muted",
					text: "첨부: " + view.attachments.map(function (file) { return file.fileName; }).join(", ") }) : null,
				el("div", { "class": "sm-actions" }, [button("← 계속 작성", function () { go(1); }, "plain"),
					button("다음: 보내기", function () { go(3); })])])));
	}

	/* ============================== 화면: 보내기 ============================== */

	function renderSend() {
		var blank = view.content.items.filter(isBlank);
		var left = view.content.items.filter(function (one) { return !isBlank(one) && remaining(one).length; });
		var who = el("select", { id: "sm-ops" }, options.opsUsers.map(function (user) {
			return el("option", { value: user.userId, text: user.userName });
		}));
		var reason = left.length ? el("textarea", { id: "sm-reason", rows: 3, maxlength: 1000, placeholder: "예: 자세한 내용은 회의에서 설명하겠습니다",
			oninput: function () { send.disabled = blank.length > 0 || !reason.value.trim(); } }) : null;
		var send = button("전산팀에 보내기", function () {
			send.disabled = true;
			Sm.api("POST", Sm.requestPath(requestId, "/send"), { opsId: who.value, reason: reason ? reason.value : null }).then(function () {
				location.href = "/ai/sm/request-list.html?sent=" + encodeURIComponent(requestId);
			}).catch(function (error) {
				send.disabled = false;
				Sm.fail(error);
			});
		}, null, blank.length > 0 || left.length > 0 || !options.opsUsers.length);
		var panel = el("div", { "class": "ai-panel" }, [el("h3", { text: "전산 담당자를 선택해 주십시오 (항목 " + view.content.items.length + "건)" }),
			el("div", { "class": "sm-row" }, [el("label", { "for": "sm-ops", text: "전산 담당자" }), who]),
			options.opsUsers.length ? null : el("div", { "class": "sm-warn", text: "지정할 수 있는 전산 담당자가 없습니다. 관리자에게 문의해 주십시오." })]);
		if (blank.length) {
			panel.appendChild(el("div", { "class": "sm-warn",
				text: "내용이 없는 항목은 작성하거나 삭제해야 보낼 수 있습니다: " + blank.map(itemName).join(", ") }));
		}
		if (left.length) {
			panel.appendChild(el("div", { "class": "sm-warn sm-pre", text: "작성하거나 확인하지 않은 내용이 있습니다.\n"
				+ left.map(function (one) { return "· " + itemName(one) + ": " + remaining(one).join(", "); }).join("\n") }));
			panel.appendChild(el("label", { "for": "sm-reason", text: "이대로 보내시려면 사유를 적어 주십시오." }));
			panel.appendChild(reason);
		}
		var guide = Sm.guide("write-send", ["이 요청을 맡을 전산 담당자를 골라 주세요.", "[전산팀에 보내기]를 누르면 끝납니다.",
			"보낸 뒤 전산팀의 질문이 오면 '요청목록' 맨 위에 표시됩니다."]);
		Sm.fill(app, el("div", { "class": "sm-narrow" }, [head(), guide, panel,
			el("div", { "class": "sm-actions" }, [button("← 다시 확인", function () { go(2); }, "plain"), send])]));
	}

})();
