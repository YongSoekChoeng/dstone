# 왜_windows_에서_DAppHom

> 생성일시: 2026-12-11 15:05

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
