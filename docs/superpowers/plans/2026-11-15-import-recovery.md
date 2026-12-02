# Import recovery implementation plan

Goal: 승인한 복구안에 따라 DB를 백업하고 수집 경로/기록을 교정한 뒤 시작 직후 및 매시간 자동 갱신과 상태 표시를 복구한다.
Architecture: 기존 Spring scheduler와 provider 연결을 유지한다. provider별 수집은 각 연결의 루트를 사용하며 실패 기록은 import 트랜잭션 롤백과 분리한다. 웹은 자동 수집 설정과 기존 lastImportAt/lastErrorMessage를 표시한다.
Tech stack: Java 17/Spring, PostgreSQL, Next.js/TypeScript, Node bridge. 추가 의존성 없음.
Spec: 이 채팅에서 승인한 5단계 복구안.

## Constraints and decisions
- 원본 세션, 수동 메모, 핸드오프 보존. DB 전체 초기화 금지.
- 기존 미커밋 작업이 있는 현재 실행 checkout에서 작업하고 해당 변경은 보존한다. 자동 커밋하지 않는다.
- 운영 DB는 백업/목록 확인 후에만 변경하며 실제 import는 복구 단계에서만 실행한다. 테스트는 H2/fixture/mock 사용.
- .env/비밀값을 출력하거나 복제하지 않는다. 로컬 자동 수집 활성화는 LaunchAgent의 비밀이 아닌 환경 설정으로 영속화한다.
- 코드 기본 자동 수집은 opt-in(false)을 유지하고 이 컴퓨터에서만 활성화한다.

## Tasks
1. [x] DB custom-format 백업 및 pg_restore 목록 검사. 경로별 오염/중복 및 보존할 작업 정보 집계.
2. [x] 실패 테스트 후 provider별 bridge 루트 전달, 연결별 자동 수집, 시작 지연 10초/확인 주기 1시간, 실패 기록/재시도 구현. API 테스트 전체 통과.
3. [x] 실패 UI 테스트 후 자동 수집 상태/시각/오류 표시 및 경로 도움말 수정. 웹 테스트/typecheck/lint 통과.
4. [x] 백업 후 안전한 DB 교정: 경로 수정, provider 연결 재배치, 명백한 테스트/OpenClaw 오염 중 수동 작업 흔적 없는 항목만 삭제. 이력은 백업 디렉토리에 저장.
5. [x] LaunchAgent 자동 수집 활성화, API 재빌드/재시작, 시작 시 수집 성공 및 최신 활동/중복 없음/보존 데이터 검증. bridge 전체 테스트. 문서 현재 계약 갱신.
6. [x] 독립 코드 리뷰 후 필요한 수정 및 최종 검증.

## Review focus
- 한 provider의 실패가 다른 provider 수집을 막지 않으며 실패 후 재시도 가능.
- Claude 경로를 Codex 루트로 넘기지 않음; 혼합 target에 연결 루트를 오적용하지 않음.
- 재수집이 수동 다음 행동/최근 활동을 과거 값으로 덮어쓰지 않음.
- 오염 항목에 연결된 수동 기록/핸드오프는 삭제하지 않음.
- 자동 수집 상태 로딩 실패를 꺼짐으로 표시하지 않음.

## Progress

- DB backup restored into threadkeeper_recovery_verify; cleanup safety tests preserve handoff/manual snapshot/manual action and 502 historical sessions. Live repair removed 28 polluted/duplicate sessions, 22 auto threads, 910 auto snapshots; remaining polluted sessions and duplicate keys = 0.
- Web: 105 tests pass; typecheck and lint pass. Bridge: 75 tests pass.
- Review fixes: validate actual provider roots before reading; preserve original intent/manual next action/recent activity when linking new source to an existing thread; persist/log safe error diagnostics without raw bridge output.
- Operational decision: historical backup/tmp sessions are real chat history and retained. Local opt-in settings persisted in API LaunchAgent, original plist saved with DB backup.

- Complete: API 166 tests / Web 105 tests / Bridge 75 tests pass. Web typecheck/lint and git diff --check pass.
- Startup automatic import verified on live DB: CODEX 2026-11-15 10:30:02 +08, CLAUDE 10:30:03 +08; enabled=true, checkDelayMs=3600000, both ACTIVE/no error. Source rows 693→731 (+38), historical rows 502 retained, duplicate provider/key pairs 0.
- Chrome headless/CDP smoke verified live dashboard and provider settings status, both provider timestamps, no delay/failure warning and no JavaScript exceptions. Initial dump-dom attempt ended before hydration; real-time CDP wait verified rendered UI.
- Independent review completed; all three findings addressed with passing coverage: unreadable roots rejected; newly linked sources preserve existing manual work; process diagnostics sanitized and persisted/logged. No deferred findings.
- Recovery evidence: ~/Library/Application Support/ThreadKeeper/backups/20261115-101541 (custom dump, original LaunchAgent plist, exact cleanup SQL, safety verification, live cleanup log and final status JSON). Temporary restored DB removed. No source session files changed; existing uncommitted changes preserved; no commit/push.
