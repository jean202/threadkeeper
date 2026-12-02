---
id: threadkeeper-provider-import
type: reference
project: threadkeeper
status: current
checked_on: 2026-11-15
verification: source-reviewed
related: [threadkeeper-threads]
---


# Provider 임포트의 현재 동작

## 수집 경로

| target | 구현 | 루트 |
| --- | --- | --- |
| codex | [Codex 열거기](../../agent-state-migrator-bridge/src/codex-enumerator.js) 직접 수집 | ~/.codex/sessions; --codex-home |
| claude | [Claude 열거기](../../agent-state-migrator-bridge/src/claude-enumerator.js) 직접 수집 | ~/.claude/projects; --claude-home |
| 그 외 | [bridge](../../agent-state-migrator-bridge/src/index.js)가 외부 migrator inspect에 전달 | --migrator-path 필요 |

API enum은 CLAUDE/CODEX/GEMINI/GROK다. enum과 외부 migrator의 실제 지원은 구분한다.
Gemini·Grok의 수집 성공은 이번 작업에서 확인하지 않았다.
includeSensitive=false는 모든 세션 내용을 비밀값 없이 만든다는 보장이 아니다. 직접 수집은 본문에서 의도·다음 행동을 추출한다.
개인 원문 세션·환경 파일·토큰을 문서화용으로 읽거나 복제하지 않는다.

## 키와 세션 단위

키는 cwd에서 .claude/worktrees/<이름> 접미사를 제거한 폴더명으로 만들고 소문자화·문자 치환·길이 제한을 한다.
tracker와 준비도 파일 API의 다른 규칙은 [연동 계약](../../../../portfolio-tracker/docs/contracts/threadkeeper-threads.md)에 기록되어 있다.

제목은 사용자 rename 또는 최초 직접 입력 prompt에서 얻는다.
Codex 위임 하위 세션과 외부에서 재생된 Claude turn을 건너뛰는 규칙이 있다.
같은 provider·projectKey·제목(80자 기반)으로 반복되는 세션은 기본 3개 이상이면 repeat-<hash>로 합친다.
원래 세션 단위 결과와 반복 실행 집계 결과를 혼동하지 않는다. metadata.repeatCount로 집계 횟수를 기록한다.
자세한 규칙과 재개 패킷은 [bridge README](../../agent-state-migrator-bridge/README.md)를 참고한다.

## API 프로세스와 스케줄러

[ProcessBridgeImportClient](../../threadkeeper-api/src/main/java/com/jean325/threadkeeper/provider/application/ProcessBridgeImportClient.java)는
node src/cli.js에 profile/target/includeSensitive와 provider별 세션 루트를 전달한다.
Codex·Claude만 요청할 때 migratorPath는 불필요하다.
각 연결은 자신의 provider만 수집한다. target을 생략하면 연결의 provider를 사용하고, 다른 provider 또는 혼합 target은 거절한다.
Codex 연결의 homePath는 --codex-home, Claude 연결의 homePath는 --claude-home으로 전달한다. 비어 있으면 각 provider의 기본 루트를 사용한다.
직접 수집 연결에 사용자 홈 전체 또는 상대 경로를 지정하면 실행 전에 거절한다. 실제 루트가 읽을 수 있는 디렉터리인지도 확인하며, 없는 경로·일반 파일·provider 설정 상위 폴더를 빈 수집 성공으로 기록하지 않는다.
bridgePath를 생략하면 API 실행 디렉토리의 형제 agent-state-migrator-bridge를 찾는다. 다른 위치에서 실행할 때는 절대 경로를 명시한다.

[ImportSchedulerProperties](../../threadkeeper-api/src/main/java/com/jean325/threadkeeper/provider/application/ImportSchedulerProperties.java)의 코드 기본값:
enabled=false, connectionId=0 (선택한 provider의 모든 연결), target=codex,claude, profile=full, includeSensitive=false,
initialDelayMs=10,000, checkDelayMs=3,600,000, stalenessThresholdHours=1.
이는 코드 기본값이다. 실제 설정과 대상 연결은 GET /api/v1/import-status에서 확인한다.
프로세스 시작 후 첫 확인에서는 대상 연결을 한 번씩 수집한다. 이후에는 연결별 마지막 시도와 성공 시각으로 중복 실행을 억제한다.
ACTIVE와 ERROR 연결을 수집하며 DISCONNECTED 연결은 제외한다. 실패는 별도 트랜잭션으로 기록하고, 다른 연결의 수집은 계속한다.
같은 세션의 활동 시각·제목이 변하지 않았으면 진행 스냅샷을 추가하지 않는다. 직접 지정한 다음 행동과 더 최근의 스레드 활동 시각은 재수집으로 덮어쓰지 않는다.
기존 백업 디렉토리에서 수집된 정상 과거 대화는 자동으로 삭제하지 않는다.
알림 평가·발송 스케줄러와 임포트 스케줄러는 별개다.

## 확인과 변경

- bridge: `cd agent-state-migrator-bridge && npm test` — 합성 세션 fixture 사용
- API: JDK 17에서 `cd threadkeeper-api && ./gradlew test`
- [Codex 테스트](../../agent-state-migrator-bridge/test/codex-enumerator.test.js), [Claude 테스트](../../agent-state-migrator-bridge/test/claude-enumerator.test.js)
- [프로세스 명령 테스트](../../threadkeeper-api/src/test/java/com/jean325/threadkeeper/provider/application/ProcessBridgeImportClientTest.java)
- [스케줄러 테스트](../../threadkeeper-api/src/test/java/com/jean325/threadkeeper/provider/application/AutomaticImportSchedulerTest.java)

실제 임포트 POST는 DB를 변경하고 개인 세션을 읽는다. 문서 검증으로 실행하지 않는다.
세션 삭제·반복 정리 스크립트와 알림 발송도 별도 실행 작업이다.
수집 경로·target 지원·키 규칙을 변경하면 이 문서와 루트 AGENTS.md/CLAUDE.md, bridge README를 함께 갱신한다.
