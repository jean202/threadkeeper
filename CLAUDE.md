<!-- AGENTS.md와 CLAUDE.md는 같은 내용으로 유지한다. -->
# threadkeeper — 에이전트 가이드

AI 세션의 원래 의도·현재 상태·다음 행동을 모아 작업 재개와 핸드오프를 돕는 개인용 로컬 도구다.

## 먼저 읽기

1. [README](README.md): 목적, 저장소 구성, 확인 명령
2. [문서 지도](docs/README.md): 현재 구현과 과거 설계 구분
3. 수집 변경: [provider 임포트](docs/reference/provider-import.md)
4. portfolio 연동: [스캔 JSON](../../portfolio-tracker/docs/contracts/portfolio-scan-result.md), [threads API](../../portfolio-tracker/docs/contracts/threadkeeper-threads.md)
5. 실행 절차: [로컬 런북](docs/07-local-runbook.md)

## 코드 지도

- `threadkeeper-api/`: Java 17, Spring Boot, PostgreSQL, Flyway
- `threadkeeper-web/`: Next.js, React, TypeScript
- `agent-state-migrator-bridge/`: Node.js 세션 수집·정규화·재개 패킷
- `scripts/`: 로컬 시작·로그·세션 정리 도구

## 변경 규칙

- Codex는 `~/.codex/sessions`, Claude는 `~/.claude/projects`에서 직접 읽는다. 두 provider는 migrator가 필요하지 않다.
- `--codex-home`은 세션 루트, `--claude-home`은 projects 루트다. 사용자 홈 전체와 혼동하지 않는다.
- API는 연결별 provider만 수집하고 homePath를 해당 provider 루트로 전달한다. CLI의 혼합 target 수집과 구분한다. 자동 수집 기본값은 opt-in이며 실제 상태는 `/api/v1/import-status`로 확인한다.
- API provider enum과 실제 수집 지원 범위는 다르다. 외부 migrator가 맡는 provider의 동작을 확인 없이 보장하지 않는다.
- bridge 프로젝트 키, tracker 키 매칭, 준비도 API 키 변환 규칙을 각각 확인한다.
- portfolio 준비도는 설정된 JSON 파일에서 읽는다. 이 API가 tracker 스캔을 실행한다고 가정하지 않는다.
- 기존 설계/계획은 의도 기록이다. 현재 동작은 소스·테스트를 기준으로 계약과 런북에 반영한다.
- 실제 임포트·알림 발송·정리 스크립트는 로컬 상태를 바꿀 수 있다. 검증에는 fixture와 mock 기반 테스트를 사용한다.

## 실행과 확인

- API: `cd threadkeeper-api && ./gradlew test` (JDK 17)
- Web: `cd threadkeeper-web && npm test`; `npm run typecheck`; `npm run lint`
- Bridge: `cd agent-state-migrator-bridge && npm test`
- API 실행: `./gradlew bootRun`; 웹: `npm run dev` — DB·환경 준비는 런북 참고
- `.env`, 키·credentials·토큰 파일 및 `application-*.yml`의 비밀값은 읽거나 문서에 복제하지 않는다.
