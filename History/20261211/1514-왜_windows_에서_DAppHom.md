# 왜_windows_에서_DAppHom

> 생성일시: 2026-12-11 15:14

## 질문

왜 windows 에서 D:\AppHome\testReactApp 를 수행하면 http://localhost:7105/ 로 접근할 때 찾을 수 없는 주소 라고 나오지?

---

## 답변

React 화면이 **빌드되지 않은 채로 서버만 떠 있어서** 그렇습니다.

**확인한 내용**
- 서버는 정상입니다. Windows에서 7105 포트를 잡고 있고(PID 97780), 15:02에 기동에 성공했습니다.
- `http://localhost:7105/`를 호출하면 `404 {"message":"찾을 수 없는 주소입니다."}`가 옵니다. 이 문구는 앱이 직접 돌려주는 응답입니다.
- `frontend/dist`가 없고 `target/classes/static`도 없습니다. 보여 줄 `index.html`이 서버에 없다는 뜻입니다.

`pom.xml`은 `frontend/dist`를 `static/`으로 복사하는데, 이 폴더는 `npm run build`를 해야 생깁니다. `bin/startApp.sh`는 이 빌드까지 해 줍니다. 지금처럼 IDE에서 `target\classes`로 바로 실행하면 화면 빌드가 빠집니다.

**해결 방법** (Windows cmd)

```bat
cd /d D:\AppHome\testReactApp\frontend
npm ci
npm run build
```

그다음 서버를 다시 빌드하고 재기동합니다.
- **IDE(Eclipse)에서 실행할 때:** 프로젝트를 Refresh(F5)한 뒤 `Maven > Update Project`나 `Project > Clean`을 하고 재기동합니다. `target\classes\static\index.html`이 생겼으면 된 것입니다.
- **jar로 실행할 때:** 프로젝트 루트에서 `mvn clean package -DskipTests`를 하고 `java -jar target\testReact.jar`를 실행합니다.

재기동하기 전에 기존 프로세스를 먼저 내려야 합니다. 로그를 보면 15:01에 `Port 7105 was already in use`로 한 번 실패했습니다.

화면을 고치면서 볼 때는 서버를 그대로 두고 `frontend`에서 `npm run dev`를 실행한 뒤 **http://localhost:5174/** 로 접속해도 됩니다.

원하시면 화면 빌드는 제가 대신 해 드릴 수 있습니다.

---

## 질문

화면이 수정되면 빌드를 계속 해줘야 하는거야?

---

## 답변

**어떻게 띄우느냐에 따라 다릅니다.**

| 상황 | 화면을 고친 뒤 할 일 |
|---|---|
| 개발 중: `npm run dev`, **http://localhost:5174/** | 아무것도 안 해도 됩니다. 저장하면 바로 반영됩니다. |
| **http://localhost:7105/** 로 확인하거나 배포 | `npm run build` → 서버 다시 빌드(`mvn package`) → 재기동 |

7105의 화면은 빌드할 때 jar(또는 `target\classes\static`)에 복사해 둔 결과물입니다. 그래서 소스를 고쳐도 다시 빌드하기 전에는 바뀌지 않습니다.

개발할 때는 두 개를 같이 띄워 두면 편합니다.

1. 서버(7105)는 IDE에서 지금처럼 실행합니다.
2. 화면은 별도 창에서 실행합니다.

```bat
cd /d D:\AppHome\testReactApp\frontend
npm ci          (처음 한 번만)
npm run dev
```

접속은 **5174**로 합니다. `/api` 요청은 개발 서버가 7105로 넘겨 주고, Java 코드를 고쳤을 때만 서버를 재기동하면 됩니다.

`npm run dev`는 TypeScript 타입 검사를 하지 않습니다. 타입 오류는 `npm run build`에서 드러나니, 작업을 마칠 때 한 번은 빌드해 보는 것이 좋습니다.

---

## 질문

npm ci 에서 ci 는 무슨 뜻이야?

---

## 답변

`npm ci`의 `ci`는 **clean install**의 줄임말입니다. CI(지속적 통합) 서버처럼 항상 같은 결과가 나와야 하는 곳에 쓰려고 만든 명령이기도 합니다.

| | `npm install` | `npm ci` |
|---|---|---|
| 기준 파일 | `package.json` | `package-lock.json` |
| lock 파일 | 필요하면 고칩니다 | 고치지 않습니다. `package.json`과 어긋나면 오류를 냅니다 |
| `node_modules` | 있는 것에 더하거나 바꿉니다 | 통째로 지우고 새로 설치합니다 |
| 용도 | 라이브러리를 추가하거나 업데이트할 때 | 정해진 버전 그대로 설치할 때 |

이 프로젝트에는 `package-lock.json`이 있으니 처음 설치할 때는 `npm ci`가 알맞습니다. 라이브러리를 새로 넣을 때는 `npm install <이름>`을 씁니다.

---

## 질문

npm 은 어떤 프로그램인가?

---

## 답변

**npm은 JavaScript 라이브러리를 내려받고 관리하는 프로그램**입니다. Node.js를 설치하면 같이 설치됩니다. Java의 Maven과 역할이 비슷합니다.

| npm | Maven |
|---|---|
| `package.json` | `pom.xml` |
| `node_modules` 폴더 | 로컬 저장소(`.m2`) |
| npm 레지스트리(registry.npmjs.org) | Maven Central |
| `npm run build` | `mvn package` |

하는 일은 크게 두 가지입니다.

- **라이브러리 설치:** `package.json`에 적힌 React, Vite 같은 것을 내려받아 `node_modules`에 둡니다.
- **스크립트 실행:** `package.json`의 `scripts`에 정해 둔 명령을 실행합니다. 이 프로젝트에서 `npm run dev`는 `vite`를, `npm run build`는 `tsc --noEmit && vite build`를 실행합니다.

함께 나오는 **Node.js**는 브라우저 밖에서 JavaScript를 실행하는 환경이고, Java로 치면 JVM에 해당합니다. Vite와 TypeScript 컴파일러가 이 위에서 돌아갑니다. 둘은 화면을 개발하고 빌드할 때만 필요하며, 빌드한 jar를 실행할 때는 없어도 됩니다.
