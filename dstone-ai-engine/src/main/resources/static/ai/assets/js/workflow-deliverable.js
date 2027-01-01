/*
 * 개발 결과 받기 (실행 관리 화면)
 *
 * 승인 step의 approval.deliverable이 가리키는 결과 파일을 다룬다. 어떤 Workflow인지는 모른다.
 *  - [ZIP으로 다운로드]  바뀐 파일, 삭제 목록, 문서를 받는다(모든 브라우저)
 *  - [로컬 맵핑]         내 PC의 어느 폴더에 반영할지 고른다(폴더 하나, 또는 폴더별로). 같은 key(프로젝트)면 다시 쓴다
 *  - [로컬에 반영]       폴더를 정한 뒤 처음에는 비교 목록을 보여 주고, 고른 것만 맵핑한 폴더에 쓴다
 *                        그 뒤로는 바뀐 파일을 바로 쓰고, 사람이 정할 것이 있을 때만 목록을 보여 준다
 *  - [로컬에서 고친 것 올리기]  승인을 기다리는 동안, 내 PC에서 직접 고친 파일을 서버의 결과 폴더로 올린다
 *
 * 로컬 폴더 쓰기는 File System Access API를 쓴다(Chrome·Edge, https 또는 localhost).
 * 폴더 핸들은 localStorage에 담을 수 없어 IndexedDB에 둔다.
 * 해시는 서버(WorkFlowDeliverableService)와 같게 계산한다: 글자 파일은 CRLF를 LF로 바꾼 뒤 SHA-256.
 */
var DstoneAiDeliverable = (function () {

	var DB_NAME = "dstone-ai-deliverable";
	var STORE_MAPPINGS = "mappings";
	var STORE_APPLIED = "applied";

	// 상태별 표시. checked: 처음에 고른 채로 둘지, selectable: 고를 수 있는지
	var STATES = {
		create:   { label: "새 파일", checked: true, selectable: true },
		update:   { label: "수정", checked: true, selectable: true },
		missing:  { label: "로컬에 원본 없음", checked: false, selectable: true },
		conflict: { label: "충돌(로컬에서 고침)", checked: false, selectable: true },
		remove:   { label: "삭제", checked: false, selectable: true },
		removeConflict: { label: "삭제(로컬에서 고친 파일)", checked: false, selectable: true },
		same:     { label: "같음", checked: false, selectable: false },
		gone:     { label: "이미 없음", checked: false, selectable: false },
		unmapped: { label: "맵핑 없음", checked: false, selectable: false },
		overlap:  { label: "같은 로컬 파일에 겹침", checked: false, selectable: false },
		error:    { label: "읽기 실패", checked: false, selectable: false }
	};

	// 맵핑 저장소에서, 그 폴더에 목록을 보고 반영한 적이 있는지 적어 두는 key의 꼬리
	var CONFIRMED = "#confirmed";

	// 반영 목록에서 사람이 판단할 것이 위에 오게 하는 순서
	var APPLY_ORDER = ["conflict", "removeConflict", "missing", "error", "overlap", "unmapped", "remove", "update", "create", "same", "gone"];

	// 올리기 목록의 상태. 적은 순서대로 보인다
	var UPLOAD_STATES = {
		both:     { label: "서버와 내 PC가 다름(어느 쪽이 새것인지 모름)", checked: false, selectable: true },
		edited:   { label: "내 PC에서 고침", checked: true, selectable: true },
		added:    { label: "내 PC에만 있는 파일", checked: true, selectable: true },
		error:    { label: "읽기 실패", checked: false, selectable: false },
		overlap:  { label: "같은 로컬 파일에 겹침", checked: false, selectable: false },
		unmapped: { label: "맵핑 없음", checked: false, selectable: false },
		older:    { label: "아직 반영하지 않음(서버가 새것)", checked: false, selectable: false },
		absent:   { label: "내 PC에 없음", checked: false, selectable: false },
		same:     { label: "같음", checked: false, selectable: false }
	};

	/* ====================================================================== 순수 계산 */

	function isBinary(bytes) {
		return bytes.indexOf(0) >= 0;
	}

	// CRLF → LF. 바이트로 다루므로 글자셋(UTF-8, MS949)에 상관없다
	function toLf(bytes) {
		var out = new Uint8Array(bytes.length);
		var size = 0;
		for (var i = 0; i < bytes.length; i++) {
			if (bytes[i] === 13 && bytes[i + 1] === 10) {
				continue;
			}
			out[size++] = bytes[i];
		}
		return out.subarray(0, size);
	}

	function toCrlf(bytes) {
		var lf = toLf(bytes);
		var out = new Uint8Array(lf.length * 2);
		var size = 0;
		for (var i = 0; i < lf.length; i++) {
			if (lf[i] === 10) {
				out[size++] = 13;
			}
			out[size++] = lf[i];
		}
		return out.subarray(0, size);
	}

	function hasCrlf(bytes) {
		for (var i = 1; i < bytes.length; i++) {
			if (bytes[i] === 10 && bytes[i - 1] === 13) {
				return true;
			}
		}
		return false;
	}

	// 쓸 내용. 글자 파일이고 로컬 파일이 있으면 줄바꿈을 로컬 파일에 맞춘다
	function contentToWrite(incoming, local) {
		if (!local || isBinary(incoming) || isBinary(local) || local.indexOf(10) < 0) {
			return incoming;
		}
		return hasCrlf(local) ? toCrlf(incoming) : toLf(incoming);
	}

	function comparableHash(bytes) {
		var target = isBinary(bytes) ? bytes : toLf(bytes);
		return crypto.subtle.digest("SHA-256", target).then(function (digest) {
			return Array.prototype.map.call(new Uint8Array(digest), function (b) {
				return (b < 16 ? "0" : "") + b.toString(16);
			}).join("");
		});
	}

	function normalizePrefix(prefix) {
		return String(prefix || "").trim().replace(/\\/g, "/").replace(/^\/+|\/+$/g, "");
	}

	function isSafePath(path) {
		return path.split("/").every(function (part) {
			return part !== "" && part !== "." && part !== "..";
		});
	}

	// path가 폴더 prefix 아래에 있는지. 빈 prefix는 전부
	function covers(prefix, path) {
		return prefix === "" || path.indexOf(prefix + "/") === 0;
	}

	function folderOf(path) {
		return path.substring(0, Math.max(path.lastIndexOf("/"), 0));
	}

	// '폴더별로 반영'에서 처음에 보일 폴더들. 모든 파일의 공통 폴더에서 갈라지는 바로 아래 폴더다
	function groupsOf(paths) {
		if (paths.length === 0) {
			return [];
		}
		var common = folderOf(paths[0]);
		paths.forEach(function (path) {
			while (!covers(common, path)) {
				common = folderOf(common);
			}
		});
		var direct = paths.some(function (path) { return folderOf(path) === common; });
		if (direct && common !== "") {
			return [common];
		}
		var seen = {};
		paths.forEach(function (path) {
			var rest = common === "" ? path : path.substring(common.length + 1);
			var slash = rest.indexOf("/");
			var group = slash < 0 ? common : (common === "" ? "" : common + "/") + rest.substring(0, slash);
			seen[group] = true;
		});
		return Object.keys(seen).sort();
	}

	// 폴더 경계로 맞는 줄 가운데 가장 긴 것을 고른다. rest는 그 폴더 아래의 경로
	function mapPath(path, rows) {
		var best = null;
		rows.forEach(function (row, index) {
			var prefix = normalizePrefix(row.prefix);
			if (!row.handle || !covers(prefix, path)) {
				return;
			}
			if (best === null || prefix.length > best.prefix.length) {
				best = { index: index, prefix: prefix, rest: prefix === "" ? path : path.substring(prefix.length + 1), row: row };
			}
		});
		return best;
	}

	// 새 내용(item.hash), 원본(item.baseHash), 지난번에 쓴 것(applied), 로컬(localHash, 없으면 null)로 상태를 정한다
	function classifyFile(item, localHash, applied) {
		if (localHash === null) {
			// 원본에 있던 파일이 로컬에 없으면 폴더를 잘못 골랐을 수 있다
			return item.baseHash && !applied ? "missing" : "create";
		}
		if (localHash === item.hash) {
			return "same";
		}
		return localHash === item.baseHash || localHash === applied ? "update" : "conflict";
	}

	// 묻지 않고 반영해도 되는 항목인지. 로컬에서 따로 고쳤거나 지운 것, 파일을 지우는 것, 위치를 모르는 것은 사람이 정한다
	function needsPerson(item, applied) {
		if (item.state === "same" || item.state === "gone" || item.state === "update") {
			return false;
		}
		// 전에 반영한 파일이 로컬에 없으면 사람이 지운 것이다
		return item.state !== "create" || !!applied[item.path];
	}

	function classifyDeletion(item, localHash, applied) {
		if (localHash === null) {
			return "gone";
		}
		return localHash === item.baseHash || localHash === applied ? "remove" : "removeConflict";
	}

	/**
	 * 로컬 파일을 올릴 것인지 정한다. item.hash가 없으면 결과에는 없고 로컬만 살펴볼 파일(watch)이다.
	 * 지난번에 로컬에 쓴 것(applied)이 지금 서버 것과 같을 때만 "내 PC에서 고쳤다"고 확신할 수 있다.
	 * 그 기록이 없거나 그 뒤 서버도 바뀌었으면, 서버의 새 내용을 덮을 수 있어 사람이 고르게 한다
	 */
	function classifyUpload(item, localHash, applied) {
		if (localHash === null) {
			return "absent";
		}
		if (!item.hash) {
			return localHash === item.baseHash ? "same" : item.baseHash ? "edited" : "added";
		}
		if (localHash === item.hash) {
			return "same";
		}
		if (applied === item.hash) {
			return "edited";
		}
		return localHash === item.baseHash || localHash === applied ? "older" : "both";
	}

	/* ---------- ZIP(압축 없이 담기). 백업용 ---------- */

	function crc32(bytes) {
		var table = crc32.table;
		if (!table) {
			table = crc32.table = [];
			for (var n = 0; n < 256; n++) {
				var c = n;
				for (var k = 0; k < 8; k++) {
					c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
				}
				table[n] = c >>> 0;
			}
		}
		var crc = 0xffffffff;
		for (var i = 0; i < bytes.length; i++) {
			crc = table[(crc ^ bytes[i]) & 255] ^ (crc >>> 8);
		}
		return (crc ^ 0xffffffff) >>> 0;
	}

	function zipParts(entries) {
		var encoder = new TextEncoder();
		var parts = [];
		var directory = [];
		var offset = 0;
		var now = new Date();
		var dosTime = (now.getHours() << 11) | (now.getMinutes() << 5) | (now.getSeconds() >> 1);
		var dosDate = ((now.getFullYear() - 1980) << 9) | ((now.getMonth() + 1) << 5) | now.getDate();
		function record(size, fields) {
			var view = new DataView(new ArrayBuffer(size));
			fields.forEach(function (field) {
				if (field[1] === 2) {
					view.setUint16(field[0], field[2], true);
				} else {
					view.setUint32(field[0], field[2], true);
				}
			});
			return new Uint8Array(view.buffer);
		}
		entries.forEach(function (entry) {
			var name = encoder.encode(entry.name);
			var crc = crc32(entry.bytes);
			var length = entry.bytes.length;
			// 0x0800: 파일 이름이 UTF-8
			var local = record(30, [[0, 4, 0x04034b50], [4, 2, 20], [6, 2, 0x0800], [10, 2, dosTime], [12, 2, dosDate],
				[14, 4, crc], [18, 4, length], [22, 4, length], [26, 2, name.length]]);
			directory.push(record(46, [[0, 4, 0x02014b50], [4, 2, 20], [6, 2, 20], [8, 2, 0x0800], [12, 2, dosTime], [14, 2, dosDate],
				[16, 4, crc], [20, 4, length], [24, 4, length], [28, 2, name.length], [42, 4, offset]]), name);
			parts.push(local, name, entry.bytes);
			offset += local.length + name.length + length;
		});
		var directorySize = 0;
		directory.forEach(function (part) { directorySize += part.length; });
		var end = record(22, [[0, 4, 0x06054b50], [8, 2, entries.length], [10, 2, entries.length], [12, 4, directorySize], [16, 4, offset]]);
		return parts.concat(directory, [end]);
	}

	/* ====================================================================== 로컬 폴더 */

	// 상대경로의 파일을 읽는다. 없으면 null
	function readLocal(root, rest) {
		var parts = rest.split("/");
		var name = parts.pop();
		var chain = Promise.resolve(root);
		parts.forEach(function (part) {
			chain = chain.then(function (dir) { return dir.getDirectoryHandle(part); });
		});
		return chain
			.then(function (dir) { return dir.getFileHandle(name); })
			.then(function (handle) { return handle.getFile(); })
			.then(function (file) { return file.arrayBuffer(); })
			.then(function (buffer) { return new Uint8Array(buffer); })
			.catch(function (err) {
				if (err && err.name === "NotFoundError") {
					return null;
				}
				throw err;
			});
	}

	function parentOf(root, rest, create) {
		var parts = rest.split("/");
		var name = parts.pop();
		var chain = Promise.resolve(root);
		parts.forEach(function (part) {
			chain = chain.then(function (dir) { return dir.getDirectoryHandle(part, { create: create }); });
		});
		return chain.then(function (dir) { return { dir: dir, name: name }; });
	}

	function writeLocal(root, rest, bytes) {
		return parentOf(root, rest, true)
			.then(function (parent) { return parent.dir.getFileHandle(parent.name, { create: true }); })
			.then(function (handle) { return handle.createWritable(); })
			.then(function (writable) {
				return writable.write(bytes).then(function () { return writable.close(); });
			});
	}

	function removeLocal(root, rest) {
		return parentOf(root, rest, false).then(function (parent) { return parent.dir.removeEntry(parent.name); });
	}

	function exists(promise) {
		return promise.then(function (found) { return found !== null; }).catch(function () { return false; });
	}

	// 고른 폴더가 맞는지 본다. files: [{rest(폴더 아래 경로), modified(원본에 있던 파일인지)}]
	function inspectFolder(root, files) {
		var modified = files.filter(function (file) { return file.modified; });
		var targets = modified.length > 0 ? modified : files;
		var found = 0;
		return inOrder(targets, function (file) {
			var slash = file.rest.indexOf("/");
			// 고칠 파일이 있으면 그 파일을, 새 파일뿐이면 첫 폴더가 있는지를 본다
			var look = modified.length > 0 ? readLocal(root, file.rest)
				: slash < 0 ? Promise.resolve(true) : root.getDirectoryHandle(file.rest.substring(0, slash));
			return exists(look).then(function (yes) {
				if (yes) {
					found++;
				}
			});
		}).then(function () {
			if (modified.length > 0) {
				if (found === modified.length) {
					return { ok: true, text: "✔ 고칠 파일 " + found + "개를 모두 찾았습니다." };
				}
				return { ok: false, text: "고칠 파일 " + modified.length + "개 중 " + found + "개만 있습니다. 한 단계 위나 아래 폴더를 고른 것이 아닌지 확인하세요." };
			}
			if (found > 0) {
				return { ok: true, text: "✔ 폴더 구조가 맞습니다." };
			}
			return { ok: false, text: "생성 파일의 폴더가 하나도 없어 모두 새로 만듭니다. 맞는 폴더인지 확인하세요." };
		});
	}

	// 배열을 차례로 처리한다(파일 쓰기를 한꺼번에 하지 않는다)
	function inOrder(items, work) {
		var chain = Promise.resolve();
		items.forEach(function (item, index) {
			chain = chain.then(function () { return work(item, index); });
		});
		return chain;
	}

	// 서로 다른 줄이 같은 폴더를 가리키는지 보고, 줄마다 대표 줄 번호를 돌려준다
	function sameFolderIndex(rows) {
		var result = [];
		return inOrder(rows, function (row, index) {
			result[index] = index;
			return inOrder(rows.slice(0, index), function (other, otherIndex) {
				if (!row.handle || !other.handle || result[index] !== index) {
					return null;
				}
				return row.handle.isSameEntry(other.handle).then(function (same) {
					if (same) {
						result[index] = result[otherIndex];
					}
				});
			});
		}).then(function () { return result; });
	}

	// 결과 파일마다 로컬의 지금 상태를 보고 할 일을 정한다
	function buildPlan(data, rows, applied) {
		var items = data.files.map(function (file) { return { source: file, deletion: false }; })
			.concat(data.deletes.map(function (file) { return { source: file, deletion: true }; }));
		return compareLocal(items, rows, function (item, hash) {
			return item.deletion ? classifyDeletion(item.source, hash, applied[item.path]) : classifyFile(item.source, hash, applied[item.path]);
		});
	}

	// 결과 파일과 살펴볼 파일(watch) 가운데 로컬에서 올릴 것을 정한다
	function buildUploadPlan(data, rows, applied) {
		var items = data.files.concat(data.watch || []).map(function (file) { return { source: file, deletion: false }; });
		return compareLocal(items, rows, function (item, hash) { return classifyUpload(item.source, hash, applied[item.path]); });
	}

	// 항목마다 맵핑한 로컬 파일을 읽어 local, localHash를 채우고 classify(item, localHash)로 상태를 정한다
	function compareLocal(items, rows, classify) {
		var used = {};
		var folders;
		return sameFolderIndex(rows).then(function (result) {
			folders = result;
			return inOrder(items, function (item) {
				item.path = item.source.path;
				var mapped = isSafePath(item.path) ? mapPath(item.path, rows) : null;
				if (!mapped) {
					item.state = "unmapped";
					return null;
				}
				item.root = mapped.row.handle;
				item.rest = mapped.rest;
				item.target = mapped.row.handle.name + "/" + mapped.rest;
				var targetKey = folders[mapped.index] + ":" + mapped.rest;
				if (used[targetKey]) {
					item.state = "overlap";
					return null;
				}
				used[targetKey] = true;
				return readLocal(item.root, item.rest).then(function (local) {
					item.local = local;
					return (local === null ? Promise.resolve(null) : comparableHash(local)).then(function (hash) {
						item.localHash = hash;
						item.state = classify(item, hash);
					});
				}).catch(function (err) {
					item.state = "error";
					item.error = err.message || String(err);
				});
			});
		}).then(function () { return items; });
	}

	// 고른 항목을 반영한다. 미리 본 뒤에 로컬이 바뀐 파일은 건드리지 않는다
	function applyPlan(items, applied) {
		var report = { written: 0, removed: 0, failed: [] };
		return inOrder(items, function (item) {
			if (item.state === "same") {
				applied[item.path] = item.source.hash;
				return null;
			}
			if (!item.selected) {
				return null;
			}
			return readLocal(item.root, item.rest).then(function (local) {
				return (local === null ? Promise.resolve(null) : comparableHash(local)).then(function (hash) {
					if (hash !== item.localHash) {
						throw new Error("비교한 뒤에 로컬 파일이 바뀌었습니다. 다시 반영하세요.");
					}
					if (item.deletion) {
						return removeLocal(item.root, item.rest).then(function () {
							delete applied[item.path];
							report.removed++;
						});
					}
					return writeLocal(item.root, item.rest, contentToWrite(item.bytes, local)).then(function () {
						applied[item.path] = item.source.hash;
						report.written++;
					});
				});
			}).catch(function (err) {
				report.failed.push(item.path + ": " + (err.message || err.name));
			});
		}).then(function () { return report; });
	}

	/* ====================================================================== IndexedDB */

	function openDb() {
		return new Promise(function (resolve, reject) {
			var request = indexedDB.open(DB_NAME, 1);
			request.onupgradeneeded = function () {
				request.result.createObjectStore(STORE_MAPPINGS);
				request.result.createObjectStore(STORE_APPLIED);
			};
			request.onsuccess = function () { resolve(request.result); };
			request.onerror = function () { reject(request.error); };
		});
	}

	function dbRun(store, mode, work) {
		return openDb().then(function (db) {
			return new Promise(function (resolve, reject) {
				var tx = db.transaction(store, mode);
				var request = work(tx.objectStore(store));
				tx.oncomplete = function () { db.close(); resolve(request.result); };
				tx.onerror = tx.onabort = function () { db.close(); reject(tx.error); };
			});
		});
	}

	function dbGet(store, key) {
		return dbRun(store, "readonly", function (s) { return s.get(key); });
	}

	function dbPut(store, key, value) {
		return dbRun(store, "readwrite", function (s) { return s.put(value, key); });
	}

	/* ====================================================================== 화면 */

	var panel, summaryEl, noticeEl, zipBtn, mapBtn, applyBtn, uploadBtn, statusEl, modal, modalTitle, modalBody, modalFoot;
	var current = null;      // {executionId, data(목록)}
	var requestKey = null;   // 같은 상태를 다시 묻지 않는다
	var refresh = null;      // 결과 목록을 다시 읽는 함수
	var uploaded = null;     // 올린 뒤에 부를 함수(show의 options.onUploaded)
	var busy = false;

	function localBlockReason() {
		if (!window.isSecureContext) {
			return "로컬 폴더에 반영하려면 https 또는 localhost 주소로 접속해야 합니다. 지금은 ZIP 다운로드만 됩니다.";
		}
		if (!window.showDirectoryPicker) {
			return "이 브라우저는 로컬 폴더 쓰기를 지원하지 않습니다(Chrome·Edge 필요). ZIP 다운로드를 쓰세요.";
		}
		return "";
	}

	function element(tag, className, text) {
		var node = document.createElement(tag);
		if (className) {
			node.className = className;
		}
		if (text !== undefined) {
			node.textContent = text;
		}
		return node;
	}

	function button(label, onClick, plain) {
		var node = element("button", plain ? "kn-plain" : "", label);
		node.type = "button";
		node.addEventListener("click", onClick);
		return node;
	}

	function setup() {
		if (panel) {
			return !!panel;
		}
		panel = document.getElementById("wa-deliverable");
		if (!panel) {
			return false;
		}
		summaryEl = element("div", "wa-dl-summary");
		var buttons = element("div", "wa-dl-buttons");
		zipBtn = button("ZIP으로 다운로드", downloadZip, true);
		mapBtn = button("로컬 맵핑", function () { openMapping(); }, true);
		applyBtn = button("로컬에 반영", openApply);
		buttons.appendChild(zipBtn);
		buttons.appendChild(mapBtn);
		buttons.appendChild(applyBtn);
		uploadBtn = button("로컬에서 고친 것 올리기", openUpload, true);
		buttons.appendChild(uploadBtn);
		noticeEl = element("div", "wa-dl-notice");
		statusEl = element("div", "wa-dl-status");
		statusEl.setAttribute("role", "status");
		panel.appendChild(summaryEl);
		panel.appendChild(buttons);
		panel.appendChild(noticeEl);
		panel.appendChild(statusEl);

		modal = element("div", "wa-dl-modal");
		modal.hidden = true;
		var box = element("div", "wa-dl-box");
		box.setAttribute("role", "dialog");
		box.setAttribute("aria-modal", "true");
		modalTitle = element("div", "wa-dl-title");
		modalBody = element("div", "wa-dl-body");
		modalFoot = element("div", "wa-dl-foot");
		box.appendChild(modalTitle);
		box.appendChild(modalBody);
		box.appendChild(modalFoot);
		modal.appendChild(box);
		document.body.appendChild(modal);
		return true;
	}

	// 실행 상세를 그릴 때마다 부른다. options.onUploaded(경로 목록): 로컬에서 고친 것을 올린 뒤에 부른다
	function show(detail, options) {
		if (!setup()) {
			return;
		}
		uploaded = options && options.onUploaded || null;
		refresh = function () { show(detail, options); };
		var key = detail.executionId + "|" + detail.status + "|" + detail.updatedAt;
		if (key === requestKey) {
			return;
		}
		requestKey = key;
		if (!current || current.executionId !== detail.executionId) {
			panel.hidden = true;
			statusEl.textContent = "";
			closeModal();
		}
		if (detail.status === "RUNNING" || detail.status === "QUEUED") {
			panel.hidden = true;
			return;
		}
		DstoneAi.api("GET", DstoneAi.executionUrl(detail.executionId, "/deliverable"))
			.then(function (data) {
				if (requestKey !== key) {
					return;
				}
				current = { executionId: detail.executionId, data: data };
				// 올리기는 결정을 기다리는 동안만 받는다(그 밖에는 AI가 같은 파일을 쓰고 있을 수 있다)
				uploadBtn.hidden = detail.status !== "WAITING_APPROVAL" || !data.available;
				// 아직 승인 step에 오지 않았으면 숨긴다. 왔는데 줄 수 없으면 이유를 보여 준다
				panel.hidden = !data.available && !data.stepId;
				var reason = localBlockReason();
				summaryEl.textContent = data.available
					? "개발 결과 받기 — 파일 " + data.files.length + "개, 삭제 " + data.deletes.length + "개, 문서 " + data.documentCount + "개"
					: "개발 결과 받기 — " + data.reason;
				zipBtn.disabled = !data.available;
				mapBtn.disabled = applyBtn.disabled = uploadBtn.disabled = !data.available || reason !== "";
				mapBtn.title = applyBtn.title = uploadBtn.title = reason;
				noticeEl.textContent = reason;
			})
			.catch(function (err) {
				// 남의 실행(403) 등
				requestKey = null;
				panel.hidden = false;
				summaryEl.textContent = "개발 결과 받기 — " + err.message;
				zipBtn.disabled = mapBtn.disabled = applyBtn.disabled = uploadBtn.disabled = true;
				noticeEl.textContent = "";
			});
	}

	function saveBlob(parts, name) {
		var url = URL.createObjectURL(new Blob(parts, { type: "application/zip" }));
		var anchor = element("a");
		anchor.href = url;
		anchor.download = name;
		document.body.appendChild(anchor);
		anchor.click();
		anchor.remove();
		setTimeout(function () { URL.revokeObjectURL(url); }, 60000);
	}

	function downloadZip() {
		var executionId = current.executionId;
		statusEl.textContent = "ZIP을 만드는 중...";
		fetch(DstoneAi.executionUrl(executionId, "/deliverable/zip"))
			.then(function (response) {
				if (!response.ok) {
					return response.json().catch(function () { return {}; }).then(function (body) {
						throw new Error(body.message || "HTTP " + response.status);
					});
				}
				return response.blob();
			})
			.then(function (blob) {
				saveBlob([blob], "deliverable-" + executionId + ".zip");
				statusEl.textContent = "ZIP을 내려받았습니다.";
			})
			.catch(function (err) { statusEl.textContent = "다운로드 실패: " + err.message; });
	}

	function openModal(title) {
		modalTitle.textContent = title;
		modalBody.innerHTML = "";
		modalFoot.innerHTML = "";
		modal.hidden = false;
	}

	function closeModal() {
		if (modal && !busy) {
			modal.hidden = true;
		}
	}

	/* ---------- 로컬 맵핑 ---------- */

	// 결과 파일이 있는 모든 폴더(기준 폴더를 바꿀 때 고른다)
	function foldersOf(paths) {
		var seen = {};
		paths.forEach(function (path) {
			for (var folder = folderOf(path); folder !== ""; folder = folderOf(folder)) {
				seen[folder] = true;
			}
		});
		return Object.keys(seen).sort();
	}

	function pickFolder(onPicked) {
		window.showDirectoryPicker({ mode: "readwrite" }).then(onPicked).catch(function (err) {
			if (err.name !== "AbortError") {
				alert("폴더를 고르지 못했습니다: " + err.message);
			}
		});
	}

	// "'src' 폴더가 바로 아래에 보이는 폴더"처럼, 하나로 반영할 때 무엇을 골라야 하는지
	function rootHint(paths) {
		var seen = {};
		paths.forEach(function (path) {
			if (path.indexOf("/") > 0) {
				seen["'" + path.substring(0, path.indexOf("/")) + "'"] = true;
			}
		});
		var tops = Object.keys(seen).sort();
		if (tops.length === 0) {
			return "파일이 바로 들어갈 폴더를 고르세요.";
		}
		return tops.slice(0, 3).join(", ") + (tops.length > 3 ? " …" : "") + " 폴더가 바로 아래에 보이는 폴더를 고르세요.";
	}

	// 저장해 둔 맵핑으로 처음 화면을 만든다. 저장한 줄이 못 담는 파일은 빈 줄로 더한다
	function mappingState(saved, paths) {
		var rows = (saved || []).map(function (row) { return { prefix: normalizePrefix(row.prefix), handle: row.handle }; });
		var single = rows.length === 1 && rows[0].prefix === "";
		// split에 줄을 더하기 전에 정한다(split은 rows와 같은 배열이다)
		var mode = single || rows.length === 0 ? "one" : "split";
		var split = single ? [] : rows;
		var uncovered = paths.filter(function (path) {
			return !split.some(function (row) { return covers(row.prefix, path); });
		});
		groupsOf(uncovered).forEach(function (prefix) {
			split.push({ prefix: prefix, handle: null });
		});
		return {
			mode: mode,
			one: { prefix: "", handle: single ? rows[0].handle : null },
			split: split
		};
	}

	// onSaved: 저장한 뒤에 이어서 할 일(없어도 된다)
	function openMapping(onSaved) {
		var key = current.data.key;
		statusEl.textContent = "생성된 파일을 읽는 중...";
		// 고른 폴더가 맞는지 보려면 원본에 있던 파일인지(baseHash) 알아야 해서 content=true로 읽는다
		Promise.all([
			DstoneAi.api("GET", DstoneAi.executionUrl(current.executionId, "/deliverable?content=true")),
			dbGet(STORE_MAPPINGS, key)
		]).then(function (results) {
			var data = results[0];
			if (!data.available) {
				throw new Error(data.reason);
			}
			statusEl.textContent = "";
			drawMapping(key, data.files.concat(data.deletes, data.watch || []), results[1], onSaved);
		}).catch(function (err) { statusEl.textContent = "맵핑을 열지 못했습니다: " + err.message; });
	}

	function drawMapping(key, files, saved, onSaved) {
		var paths = files.map(function (file) { return file.path; }).filter(isSafePath);
		var modified = {};
		files.forEach(function (file) { modified[file.path] = !!file.baseHash; });
		var state = mappingState(saved, paths);
		var drawn = 0;

		function activeRows() {
			return state.mode === "one" ? [state.one] : state.split;
		}

		// 줄마다 그 줄로 가는 파일
		function filesByRow(rows) {
			// 아직 폴더를 안 고른 줄도 몇 개가 해당하는지 보여 줘야 해서 자리만 채운다
			var all = rows.map(function (row) { return { prefix: row.prefix, handle: row.handle || true }; });
			var result = rows.map(function () { return []; });
			var unmapped = [];
			paths.forEach(function (path) {
				var mapped = mapPath(path, all);
				if (mapped) {
					result[mapped.index].push({ path: path, rest: mapped.rest, modified: modified[path] });
				} else {
					unmapped.push(path);
				}
			});
			return { rows: result, unmapped: unmapped };
		}

		// 고른 폴더 이름과 확인 결과, 단추
		function folderPart(parent, row, rowFiles) {
			var line = element("div", "wa-dl-pick");
			line.appendChild(button(row.handle ? "폴더 바꾸기" : "폴더 선택", function () {
				pickFolder(function (handle) {
					row.handle = handle;
					draw();
				});
			}, !!row.handle));
			line.appendChild(element("span", "wa-dl-folder", row.handle ? row.handle.name : "아직 고르지 않음"));
			parent.appendChild(line);
			if (!row.handle || rowFiles.length === 0) {
				return;
			}
			var check = element("div", "wa-dl-check");
			parent.appendChild(check);
			var version = drawn;
			row.handle.queryPermission({ mode: "readwrite" }).then(function (permission) {
				if (permission !== "granted") {
					check.textContent = "저장해 둔 폴더입니다. 반영할 때 권한을 다시 묻습니다.";
					return null;
				}
				return inspectFolder(row.handle, rowFiles).then(function (result) {
					if (version === drawn) {
						check.textContent = result.text;
						check.className = "wa-dl-check " + (result.ok ? "wa-dl-ok" : "wa-dl-warning");
					}
				});
			}).catch(function (err) { check.textContent = "폴더를 확인하지 못했습니다: " + err.message; });
		}

		function modeChoice(value, title, note) {
			var label = element("label", "wa-dl-mode");
			var radio = element("input");
			radio.type = "radio";
			radio.name = "wa-dl-mode";
			radio.checked = state.mode === value;
			radio.addEventListener("change", function () {
				state.mode = value;
				draw();
			});
			label.appendChild(radio);
			label.appendChild(element("strong", "", title));
			label.appendChild(element("span", "wa-dl-note", note));
			modalBody.appendChild(label);
		}

		function drawSplit(grouped) {
			modalBody.appendChild(element("p", "wa-dl-help",
				"왼쪽의 생성된 폴더에 해당하는 내 PC의 폴더를 고르세요. 그 아래 경로가 고른 폴더에 그대로 이어집니다."));
			var table = element("table", "wa-dl-table");
			var head = table.insertRow();
			["생성된 폴더", "파일", "내 PC의 폴더", ""].forEach(function (name) { head.appendChild(element("th", "", name)); });
			var folders = foldersOf(paths);
			state.split.forEach(function (row, index) {
				var tr = table.insertRow();
				var select = element("select");
				select.setAttribute("aria-label", "생성된 폴더");
				// 저장해 둔 폴더가 이번 결과에 없어도 지워지지 않게 목록에 남긴다
				var options = [""].concat(folders);
				if (options.indexOf(row.prefix) < 0) {
					options.push(row.prefix);
				}
				options.forEach(function (folder) {
					var option = element("option", "", folder === "" ? "(나머지 전부)" : folder);
					option.value = folder;
					select.appendChild(option);
				});
				select.value = row.prefix;
				select.addEventListener("change", function () {
					row.prefix = select.value;
					draw();
				});
				tr.insertCell().appendChild(select);
				tr.insertCell().textContent = grouped.rows[index].length + "개";
				folderPart(tr.insertCell(), row, grouped.rows[index]);
				tr.insertCell().appendChild(button("줄 삭제", function () {
					state.split.splice(index, 1);
					draw();
				}, true));
			});
			modalBody.appendChild(table);
			modalBody.appendChild(button("줄 추가", function () {
				state.split.push({ prefix: "", handle: null });
				draw();
			}, true));
		}

		function drawPreview(rows, grouped) {
			// 폴더마다 한 파일씩, 많으면 앞의 몇 개만
			var lines = [];
			var seen = {};
			rows.forEach(function (row, index) {
				grouped.rows[index].forEach(function (file) {
					if (row.handle && !seen[folderOf(file.path)]) {
						seen[folderOf(file.path)] = true;
						lines.push(file.path + "  →  " + row.handle.name + "/" + file.rest);
					}
				});
			});
			var more = lines.length - 6;
			if (more > 0) {
				lines = lines.slice(0, 6).concat("… 폴더 " + more + "곳 더");
			}
			var chosen = 0;
			rows.forEach(function (row, index) { chosen += row.handle ? grouped.rows[index].length : 0; });
			modalBody.appendChild(element("p", "wa-dl-count", "파일 " + paths.length + "개 중 " + chosen + "개의 위치를 정했습니다."
				+ (chosen < paths.length ? " 폴더를 고르지 않은 파일은 반영하거나 올리지 않습니다." : "")));
			if (lines.length === 0) {
				return;
			}
			modalBody.appendChild(element("p", "wa-dl-help", "미리보기 (생성된 파일 → 쓰는 위치)"));
			var ul = element("ul", "wa-dl-preview");
			lines.forEach(function (line) { ul.appendChild(element("li", "", line)); });
			modalBody.appendChild(ul);
		}

		function draw() {
			drawn++;
			modalBody.innerHTML = "";
			var rows = activeRows();
			var grouped = filesByRow(rows);
			modeChoice("one", "프로젝트 폴더 하나에 반영", "생성된 폴더 구조 그대로 씁니다.");
			if (state.mode === "one") {
				var block = element("div", "wa-dl-sub");
				block.appendChild(element("p", "wa-dl-help", rootHint(paths)));
				folderPart(block, state.one, grouped.rows[0]);
				modalBody.appendChild(block);
			}
			modeChoice("split", "폴더별로 따로 반영", "WAS와 Web처럼 위치가 나뉜 경우에 씁니다.");
			if (state.mode === "split") {
				drawSplit(grouped);
			}
			drawPreview(rows, grouped);
		}

		openModal("로컬 맵핑 — " + key);
		draw();
		modalFoot.appendChild(element("span", "wa-dl-spacer"));
		modalFoot.appendChild(button("취소", closeModal, true));
		modalFoot.appendChild(button("저장", function () {
			var kept = activeRows().filter(function (row) { return row.handle; }).map(function (row) {
				return { prefix: row.prefix, handle: row.handle };
			});
			if (kept.length === 0) {
				alert("반영할 폴더를 고르세요.");
				return;
			}
			var prefixes = kept.map(function (row) { return row.prefix; });
			if (prefixes.some(function (p, i) { return prefixes.indexOf(p) !== i; })) {
				alert("같은 '생성된 폴더'가 두 줄 있습니다.");
				return;
			}
			// 폴더가 바뀌었을 수 있으니 다음 반영은 목록부터 보인다
			dbPut(STORE_MAPPINGS, key + CONFIRMED, false).then(function () {
				return dbPut(STORE_MAPPINGS, key, kept);
			}).then(function () {
				closeModal();
				statusEl.textContent = "로컬 맵핑을 저장했습니다.";
				if (onSaved) {
					onSaved();
				}
			}).catch(function (err) { alert("저장하지 못했습니다: " + err.message); });
		}));
	}

	/* ---------- 로컬에 반영 ---------- */

	// 저장해 둔 폴더의 쓰기 권한을 받는다. 브라우저는 클릭 직후에만 권한 창을 띄운다
	function ensurePermission(rows) {
		var options = { mode: "readwrite" };
		return inOrder(rows, function (row) {
			return row.handle.queryPermission(options).then(function (state) {
				if (state === "granted") {
					return null;
				}
				return row.handle.requestPermission(options).then(function (answer) {
					if (answer !== "granted") {
						throw new Error("'" + row.handle.name + "' 폴더의 쓰기 권한이 없습니다. 다시 누르거나 [로컬 맵핑]에서 폴더를 다시 고르세요.");
					}
				});
			});
		});
	}

	function fromBase64(text) {
		var raw = atob(text);
		var bytes = new Uint8Array(raw.length);
		for (var i = 0; i < raw.length; i++) {
			bytes[i] = raw.charCodeAt(i);
		}
		return bytes;
	}

	function toBase64(bytes) {
		var text = "";
		for (var i = 0; i < bytes.length; i += 8192) {
			text += String.fromCharCode.apply(null, bytes.subarray(i, i + 8192));
		}
		return btoa(text);
	}

	// 맵핑한 폴더와 지난 반영 기록, 서버의 결과를 읽어 onReady({executionId, key, rows, applied, data})를 부른다. 맵핑이 없으면 맵핑부터 연다
	function withLocal(failText, onReady) {
		var found = { executionId: current.executionId, key: current.data.key };
		statusEl.textContent = "";
		dbGet(STORE_MAPPINGS, found.key).then(function (saved) {
			found.rows = saved || [];
			if (found.rows.length === 0) {
				// 폴더를 정하면 하려던 일을 이어서 한다
				openMapping(function () { withLocal(failText, onReady); });
				return null;
			}
			return ensurePermission(found.rows).then(function () {
				statusEl.textContent = "로컬 파일과 비교하는 중...";
				return dbGet(STORE_APPLIED, found.key);
			}).then(function (record) {
				found.applied = record || {};
				return DstoneAi.api("GET", DstoneAi.executionUrl(found.executionId, "/deliverable?content=true"));
			}).then(function (data) {
				if (!data.available) {
					throw new Error(data.reason);
				}
				found.data = data;
				return onReady(found);
			}).then(function (text) { statusEl.textContent = text || ""; });
		}).catch(function (err) { statusEl.textContent = failText + ": " + (err.message || err); });
	}

	function openApply() {
		withLocal("반영하지 못했습니다", function (found) {
			return buildPlan(found.data, found.rows, found.applied).then(function (items) {
				items.forEach(function (item) {
					item.selected = STATES[item.state].checked;
					if (!item.deletion) {
						item.bytes = fromBase64(item.source.content);
					}
				});
				return dbGet(STORE_MAPPINGS, found.key + CONFIRMED).then(function (confirmed) {
					if (!confirmed || items.some(function (item) { return needsPerson(item, found.applied); })) {
						showPlan(items, found.key, found.applied);
						return null;
					}
					return applyNow(items, found);
				});
			});
		});
	}

	// 폴더를 이미 확인했고 사람이 정할 것이 없을 때: 바뀐 파일을 바로 쓰고 무엇을 썼는지 알린다
	function applyNow(items, found) {
		var chosen = items.filter(function (item) { return item.selected; });
		applyBtn.disabled = true;
		return applyPlan(items, found.applied).then(function (report) {
			return saveApplied(found.key, found.applied, report).then(function () {
				if (report.failed.length > 0) {
					showReport(items, report);
					return "일부를 반영하지 못했습니다.";
				}
				return chosen.length === 0 ? "내 PC가 이미 최신입니다. 새로 바뀐 파일이 없습니다."
					: "바뀐 파일 " + chosen.length + "개를 내 PC에 반영했습니다: " + chosen.map(function (item) { return item.path; }).join(", ");
			});
		}).then(function (text) {
			applyBtn.disabled = false;
			return text;
		}, function (err) {
			applyBtn.disabled = false;
			throw err;
		});
	}

	// 무엇을 썼는지 남긴다. 남기지 못하면 다음 비교에서 그 파일이 충돌로 보이므로 알린다
	function saveApplied(key, applied, report) {
		return dbPut(STORE_APPLIED, key, applied).catch(function (err) {
			report.failed.push("반영 기록 저장: " + err.message);
		});
	}

	/* ---------- 로컬에서 고친 것 올리기 ---------- */

	function openUpload() {
		withLocal("올리지 못했습니다", function (found) {
			return buildUploadPlan(found.data, found.rows, found.applied).then(function (items) {
				items.forEach(function (item) { item.selected = UPLOAD_STATES[item.state].checked; });
				showUpload(items, found);
			});
		});
	}

	function showUpload(items, found) {
		openModal("로컬에서 고친 것 올리기 — " + found.key);
		var ready = items.some(function (item) { return UPLOAD_STATES[item.state].selectable; });
		modalBody.appendChild(element("p", "wa-dl-help", ready
			? "체크한 파일의 내 PC 내용이 서버의 개발 결과를 덮어씁니다. 다음 개발은 올린 내용에서 이어집니다."
			: "내 PC에서 고친 파일이 없습니다. 다른 파일을 고쳤거나 파일을 지웠다면 의견에 적어 주세요."));
		if (countOf(items, "both") > 0) {
			modalBody.appendChild(element("p", "wa-dl-warning",
				"'서버와 내 PC가 다름'은 이 브라우저로 반영한 기록이 없거나, 반영한 뒤 서버도 바뀐 파일입니다. 내 PC 것이 맞을 때만 체크하세요."));
		}
		var run = button("", function () {
			var chosen = items.filter(function (item) { return item.selected; });
			busy = true;
			run.disabled = cancel.disabled = true;
			DstoneAi.api("POST", DstoneAi.executionUrl(found.executionId, "/deliverable/files"), { files: chosen.map(function (item) {
				return { path: item.path, content: toBase64(item.local), hash: item.source.hash || null };
			}) }).then(function (result) {
				chosen.forEach(function (item) { found.applied[item.path] = item.localHash; });
				// 기록을 남기지 못해도 올린 것은 그대로다. 다음 비교에서 사람에게 한 번 더 물을 뿐이다
				return dbPut(STORE_APPLIED, found.key, found.applied).catch(function () { return null; }).then(function () { return result.saved; });
			}).then(function (saved) {
				busy = false;
				closeModal();
				statusEl.textContent = "파일 " + saved.length + "개를 올렸습니다. 이어서 결정을 보내 주세요.";
				requestKey = null;
				refresh();
				if (uploaded) {
					uploaded(saved);
				}
			}).catch(function (err) {
				busy = false;
				cancel.disabled = false;
				run.disabled = false;
				alert("올리지 못했습니다. 서버의 파일은 그대로입니다.\n" + err.message);
			});
		});
		var cancel = button("취소", closeModal, true);
		planTable(items, UPLOAD_STATES, Object.keys(UPLOAD_STATES), ["", "상태", "파일", "로컬 위치"], function (count) {
			run.textContent = "선택한 " + count + "개 올리기";
			run.disabled = count === 0;
		});
		modalFoot.appendChild(element("span", "wa-dl-spacer"));
		modalFoot.appendChild(cancel);
		modalFoot.appendChild(run);
	}

	function countOf(items, state) {
		return items.filter(function (item) { return item.state === state; }).length;
	}

	// 비교 목록 표를 그린다. onCount(고른 수)는 그릴 때와 체크가 바뀔 때마다 부른다
	function planTable(items, states, order, columns, onCount) {
		var table = element("table", "wa-dl-table");
		var head = table.insertRow();
		columns.forEach(function (name) { head.appendChild(element("th", "", name)); });
		function count() {
			onCount(items.filter(function (item) { return item.selected; }).length);
		}
		order.forEach(function (state) {
			items.filter(function (item) { return item.state === state; }).forEach(function (item) {
				var tr = table.insertRow();
				tr.className = "wa-dl-" + state;
				var check = element("input");
				check.type = "checkbox";
				check.checked = item.selected;
				check.disabled = !states[state].selectable;
				check.setAttribute("aria-label", item.path);
				check.addEventListener("change", function () {
					item.selected = check.checked;
					count();
				});
				tr.insertCell().appendChild(check);
				tr.insertCell().textContent = states[state].label;
				tr.insertCell().textContent = item.path;
				tr.insertCell().textContent = item.error || item.target || "-";
			});
		});
		modalBody.appendChild(table);
		count();
	}

	function showPlan(items, key, applied) {
		openModal("로컬에 반영 — " + key);
		var modified = items.filter(function (item) { return !item.deletion && item.source.baseHash; });
		if (modified.length > 0 && countOf(modified, "missing") * 2 > modified.length) {
			modalBody.appendChild(element("p", "wa-dl-warning",
				"원본에 있던 파일 대부분이 로컬에 없습니다. [로컬 맵핑]에서 폴더를 한 단계 위나 아래로 잘못 고르지 않았는지 확인하세요."));
		}
		var summary = Object.keys(STATES).filter(function (state) { return countOf(items, state) > 0; })
			.map(function (state) { return STATES[state].label + " " + countOf(items, state); }).join(" · ");
		modalBody.appendChild(element("p", "wa-dl-help", summary + " — 체크한 것만 반영합니다."));
		var backupLabel = element("label", "wa-dl-backup");
		var backup = element("input");
		backup.type = "checkbox";
		backup.checked = false;
		backupLabel.appendChild(backup);
		backupLabel.appendChild(document.createTextNode(" 덮어쓰거나 지우는 파일을 백업 ZIP으로 받기"));
		modalFoot.appendChild(backupLabel);
		modalFoot.appendChild(element("span", "wa-dl-spacer"));
		var cancel = button("취소", closeModal, true);
		modalFoot.appendChild(cancel);
		var run = button("", function () {
			busy = true;
			run.disabled = cancel.disabled = true;
			if (backup.checked) {
				var entries = items.filter(function (item) { return item.selected && item.local; })
					.map(function (item) { return { name: item.path, bytes: item.local }; });
				if (entries.length > 0) {
					saveBlob(zipParts(entries), "backup-" + new Date().toISOString().replace(/[:.]/g, "-") + ".zip");
				}
			}
			applyPlan(items, applied).then(function (report) {
				return saveApplied(key, applied, report).then(function () {
					return dbPut(STORE_MAPPINGS, key + CONFIRMED, true).catch(function () { return null; });
				}).then(function () {
					busy = false;
					showReport(items, report);
				});
			}).catch(function (err) {
				busy = false;
				cancel.disabled = false;
				alert("반영하지 못했습니다: " + err.message);
			});
		});
		modalFoot.appendChild(run);
		planTable(items, STATES, APPLY_ORDER, ["", "상태", "생성된 파일", "로컬 위치"], function (count) {
			run.textContent = "선택한 " + count + "개 반영";
			run.disabled = count === 0;
		});
	}

	function showReport(items, report) {
		var skipped = items.filter(function (item) { return !item.selected && STATES[item.state].selectable; });
		var text = "반영 " + report.written + "개, 삭제 " + report.removed + "개, 같아서 건너뜀 " + countOf(items, "same") + "개, "
			+ "선택하지 않음 " + skipped.length + "개, 맵핑 없음 " + countOf(items, "unmapped") + "개, 실패 " + report.failed.length + "개";
		openModal(report.failed.length === 0 ? "로컬 반영 완료" : "로컬 반영 완료(일부 실패)");
		modalBody.appendChild(element("p", "", text));
		function list(title, lines) {
			if (lines.length === 0) {
				return;
			}
			modalBody.appendChild(element("p", "wa-dl-help", title));
			var ul = element("ul", "wa-dl-list");
			lines.forEach(function (line) { ul.appendChild(element("li", "", line)); });
			modalBody.appendChild(ul);
		}
		list("실패", report.failed);
		list("선택하지 않아 로컬이 예전 상태인 파일", skipped.map(function (item) { return STATES[item.state].label + " — " + item.path; }));
		modalFoot.appendChild(element("span", "wa-dl-spacer"));
		modalFoot.appendChild(button("닫기", closeModal));
		statusEl.textContent = "로컬 반영: " + text;
	}

	return {
		show: show,
		// 시험에서 화면 없이 계산을 확인한다
		logic: {
			toLf: toLf, toCrlf: toCrlf, contentToWrite: contentToWrite, comparableHash: comparableHash, mapPath: mapPath,
			classifyFile: classifyFile, classifyDeletion: classifyDeletion, classifyUpload: classifyUpload, needsPerson: needsPerson, groupsOf: groupsOf, mappingState: mappingState,
			inspectFolder: inspectFolder, buildPlan: buildPlan, buildUploadPlan: buildUploadPlan, toBase64: toBase64, applyPlan: applyPlan, zipParts: zipParts
		}
	};
})();
