# localcommandcaveatTh

> 생성일시: 2026-12-29 10:13

## 질문

<local-command-caveat>The command below was run directly in Claude Code, not sent to you as a request, and its output goes straight to the user. It's recorded here as context for later messages.</local-command-caveat>

---

## 질문

<command-name>/clear</command-name>
            <command-message>clear</command-message>
            <command-args></command-args>

---

## 질문

finding-remediation-workflow 에서
Fortify의 점검결과를 PDF, XML, CSV 등으로 변환 해서 수정 작업을 할 수 있나?

---

## 답변

계획서에서 입력 형식 부분을 확인하겠습니다.

---

## 답변

네, XML과 CSV는 가능합니다. PDF는 지원하지 않습니다.

## 지원하는 것

**XML, CSV, JSON, JSONL**은 "처음 보는 형식" 경로로 읽습니다. 소스는 `format/MappedFormat.java`입니다.
- 지원하는 종류는 `kind: json | jsonl | csv | xml` 네 가지입니다.
- 흐름은 이렇습니다.
  1. 점검 결과 파일을 넣습니다.
  2. `finding-format-agent`(변환 규칙 Agent)가 표본을 보고 변환 규칙 YAML 초안을 씁니다. 규칙 YAML은 rule, file, line 같은 칸을 파일의 어느 항목에 대응시킬지 적은 파일입니다.
  3. 규칙을 시험해 봅니다.
  4. 사람이 규칙을 승인합니다. 이 규칙이 수천 건에 적용되기 때문입니다.
  5. 승인한 규칙으로 변환합니다.
  6. 이후는 SARIF와 같은 경로로 수정 작업을 합니다.
- 실제로 SpotBugs XML 67건을 이 경로로 변환해 전체 실행을 마친 기록이 있습니다(계획서 12-25, DONE).
- 변환 규칙은 한 번 승인하면 파일로 남습니다. 같은 형식을 다시 넣으면 규칙을 새로 만들 필요가 없습니다.

**SARIF 2.1.0**과 **SonarQube issues JSON**은 규칙 없이 바로 읽습니다.

## 지원하지 않는 것

- **PDF**는 읽는 부품이 없습니다. 표 구조가 없는 보고서 형식이라 건수와 위치를 정확히 뽑기 어렵습니다. 변환 규칙의 `kind`에도 없습니다.
- **Fortify 전용 형식**(FPR, FVDL)도 지원 목록에 없습니다. 아직 시도한 기록이 없고, 계획서에도 Fortify는 언급이 없습니다.

## 현실적인 권장

1. Fortify에서 **XML 또는 CSV**로 내보냅니다. Fortify는 보통 FPR을 `FPRUtility`나 Audit Workbench에서 XML 보고서나 CSV로 낼 수 있습니다. 내보낼 때 규칙 ID, 파일 경로, 줄 번호, 심각도 칸이 들어가게 하세요.
2. 이 파일을 넣으면 변환 규칙 Agent가 규칙을 만듭니다. 규칙 승인 단계에서 칸 대응이 맞는지 확인하시면 됩니다.
3. PDF만 있다면 먼저 Fortify에서 다시 내보내는 것이 가장 낫습니다.

## 알아둘 점

- 심각도 칸은 Agent가 위험 정도 대신 확신도 칸을 고르는 경우가 있습니다(SpotBugs 67건 중 6건이 달랐습니다). 보고서 정렬에만 쓰이므로 수정 작업에는 영향이 없습니다.
- 경로는 도구가 찍은 경로와 소스 폴더를 끝에서부터 맞춥니다. Fortify는 빌드 서버 절대 경로를 찍는 경우가 많습니다. 그래서 첫 변환 때 경로를 못 맞춘 건이 있는지 꼭 확인하세요.

실제 Fortify XML이나 CSV 표본이 있으면 변환 규칙이 잘 만들어지는지 시험해 볼 수 있습니다. 표본에서 실제 경로나 업무 낱말은 지우고 구조만 남겨도 됩니다.
