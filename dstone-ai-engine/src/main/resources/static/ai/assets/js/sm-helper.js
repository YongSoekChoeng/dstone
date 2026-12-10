/**
 * SM 화면의 도우미가 같이 쓰는 모양입니다. 요청서 작성(sm-request.js)과 검토·설계·개발(sm-assist.js)의 도우미가
 * 같은 머리말, 말풍선, 예시 단추, 대기 표시, 입력칸을 쓰게 해 어느 화면에서나 같은 방법으로 쓰게 합니다.
 *
 * 공통 규칙: 도우미는 사람이 부탁할 때만 일한다. Enter는 보내기, Shift+Enter는 줄바꿈. 답을 만드는 동안에는 입력을 막는다.
 * 예시 단추는 바로 보내지 않고 입력칸에 채워, 고쳐서 보낼 수 있게 한다.
 */
var DstoneSmHelper = (function () {

	var Sm = DstoneSm;
	var el = Sm.el;
	var button = Sm.button;

	/** 머리말: 이름, 지금 단계, 도와줄 수 있는 일 한 줄. action은 오른쪽 위 단추(없으면 null) */
	function head(subtitle, intro, action, when) {
		return el("div", { "class": "sm-helper-head" }, [
			el("div", { "class": "sm-between" }, [
				el("div", {}, [el("h3", { text: "도우미" }), subtitle ? el("span", { "class": "sm-tag sm-tag-info", text: subtitle }) : null]),
				action]),
			el("p", { "class": "sm-muted", text: intro }),
			when ? el("p", { "class": "sm-when", text: when }) : null]);
	}

	/** 눌러서 쓰는 예시 말. onPick(글)이 입력칸에 채운다. 없으면 null */
	function examples(label, list, onPick, disabled) {
		if (!list || !list.length) {
			return null;
		}
		return el("div", { "class": "sm-examples" }, [el("span", { "class": "sm-muted", text: label })].concat(list.map(function (text) {
			return button(text, function () { onPick(text); }, "plain", disabled);
		})));
	}

	/**
	 * 도우미가 제시한 선택지. 여러 개를 고를 수 있다. 누르면 입력칸의 커서 자리에 그 말이 끼워지고(이미 쓴 글은 그대로),
	 * 다시 누르면 그 말만 빠진다. 단추가 눌린 모양은 입력칸의 글에서 읽으므로, 입력칸을 직접 고쳐도 맞는다.
	 * 보내기는 입력칸의 [보내기]가 한다.
	 *
	 * @param getArea 입력칸(textarea)을 돌려주는 함수. 누르는 때 부르므로 아직 없는 입력칸이어도 된다
	 * @param read 입력칸의 지금 글을 돌려주는 함수
	 * @param write(글) 화면이 들고 있는 입력 글을 맞추는 함수(입력칸 값은 여기서 이미 바꿔 두었다)
	 * @param exclusive 다른 것과 같이 고를 수 없는 선택지(예: "잘 모르겠습니다"). 없으면 null
	 * @return {node, sync} sync()는 입력칸의 글이 바뀌었을 때 눌린 모양을 다시 맞춘다. 선택지가 없으면 null
	 */
	function picks(label, list, getArea, read, write, disabled, exclusive) {
		if (!list || !list.length) {
			return null;
		}
		var chips = [];
		function sync() {
			var value = String(read() || "");
			chips.forEach(function (chip) {
				chip.node.setAttribute("aria-pressed", value.indexOf(chip.text) >= 0 ? "true" : "false");
			});
		}
		/** 글에서 말 하나를 뺀다. 그 줄이 비게 되면 줄바꿈도 하나 같이 뺀다 */
		function without(value, text) {
			var at = value.indexOf(text);
			if (at < 0) {
				return value;
			}
			var before = value.slice(0, at);
			var after = value.slice(at + text.length);
			if ((!before || before.charAt(before.length - 1) === "\n") && after.charAt(0) === "\n") {
				after = after.slice(1);
			} else if (!after && before.charAt(before.length - 1) === "\n") {
				before = before.slice(0, -1);
			}
			return before + after;
		}
		function toggle(text) {
			var area = getArea();
			var value = area ? area.value : String(read() || "");
			var start = area && area.selectionStart != null ? area.selectionStart : value.length;
			var end = area && area.selectionEnd != null ? area.selectionEnd : start;
			if (value.indexOf(text) >= 0) {
				value = without(value, text);
				start = end = Math.min(start, value.length);
			} else {
				// 혼자 골라야 하는 선택지는 나머지를 빼고, 나머지를 고르면 그것을 뺀다. 빼면 커서 자리가 달라지므로 끝에 붙인다
				var kept = value;
				list.forEach(function (other) {
					if (text === exclusive ? other !== text : other === exclusive) {
						kept = without(kept, other);
					}
				});
				if (kept !== value) {
					value = kept;
					start = end = value.length;
				}
				var before = value.slice(0, start);
				var after = value.slice(end);
				var lead = before && before.charAt(before.length - 1) !== "\n" ? "\n" : "";
				var tail = after && after.charAt(0) !== "\n" ? "\n" : "";
				value = before + lead + text + tail + after;
				start = end = (before + lead + text).length;
			}
			if (area) {
				area.value = value;
				area.focus();
				area.setSelectionRange(start, end);
			}
			write(value);
			sync();
		}
		list.forEach(function (text) {
			var node = button(text, function () { toggle(text); }, "plain", disabled);
			node.setAttribute("aria-pressed", "false");
			chips.push({ text: text, node: node });
		});
		var node = el("div", { "class": "sm-examples sm-picks", role: "group", "aria-label": label }, [
			el("span", { "class": "sm-muted", text: label + " (여러 개 고를 수 있습니다)" })].concat(chips.map(function (chip) { return chip.node; })));
		sync();
		return { node: node, sync: sync };
	}

	/** 도우미가 일하는 중이라는 말. 도는 표시는 크기가 고정이라 화면이 흔들리지 않는다 */
	function waiting(text) {
		return el("div", { "class": "sm-msg sm-wait", role: "status" }, [el("span", { "class": "sm-spinner", "aria-hidden": "true" }), text]);
	}

	/** 내가 한 말 */
	function mine(body, title) {
		return el("div", { "class": "sm-msg sm-me", title: title, text: body });
	}

	/** 답을 복사하는 단추. 복사를 지원하지 않는 환경이면 null */
	function copyButton(text, done) {
		if (!navigator.clipboard) {
			return null;
		}
		return button("복사", function () {
			navigator.clipboard.writeText(text).then(function () {
				Sm.toast(done || "복사했습니다.");
			}).catch(function () {
				Sm.toast("복사하지 못했습니다. 글을 드래그해 복사해 주세요.");
			});
		}, "link");
	}

	/**
	 * 입력칸과 [보내기].
	 *
	 * @param settings {value, waiting, placeholder, maxlength, onInput(글), onSend(글), lead(왼쪽 단추), above(입력칸 위 요소들), onPaste(event)}
	 * @return {node, area}
	 */
	function composer(settings) {
		var area = el("textarea", { rows: 4, value: settings.value || "", "aria-label": "도우미에게 할 말", maxlength: settings.maxlength || 4000,
			disabled: settings.waiting,
			placeholder: settings.waiting ? "도우미가 답을 만드는 중입니다. 답이 오면 입력할 수 있습니다." : settings.placeholder,
			oninput: function () { settings.onInput(area.value); },
			onpaste: settings.onPaste,
			onkeydown: function (event) {
				// 한글을 조합하는 중의 Enter는 글자를 마치는 것이라 보내지 않는다
				if (event.key === "Enter" && !event.shiftKey && !event.isComposing) {
					event.preventDefault();
					settings.onSend(area.value);
				}
			} });
		var send = button(settings.waiting ? "답 기다리는 중" : "보내기", function () { settings.onSend(area.value); }, null, settings.waiting);
		var node = el("div", { "class": "sm-composer" + (settings.waiting ? " sm-composer-wait" : "") }, (settings.above || []).concat([
			area,
			// 입력칸이 대화 창 폭을 다 쓰도록 단추는 아래 줄에 둔다
			el("div", { "class": "sm-composer-foot" }, [settings.lead, el("span", { "class": "sm-muted sm-keys", text: "Enter 보내기 · Shift+Enter 줄바꿈" }), send])]));
		return { node: node, area: area };
	}

	return { head: head, examples: examples, picks: picks, waiting: waiting, mine: mine, copyButton: copyButton, composer: composer };
})();
