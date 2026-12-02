---
id: threadkeeper-context
type: project
project: threadkeeper
status: current
checked_on: 2026-10-05
verification: source-reviewed
related: [portfolio-tracker-context, threadkeeper-threads]
---


# ThreadKeeper 문서 지도

현재 연결은 세션 파일 → bridge → API/DB → 웹·핸드오프이며, portfolio 준비도는 별도로 스캔 JSON에서 읽는다.

| 작업 | 현재 구현 안내 |
| --- | --- |
| Codex·Claude 수집, 키, 스케줄러 | [provider 임포트](reference/provider-import.md) |
| tracker가 읽는 API | [threads 계약](../../../portfolio-tracker/docs/contracts/threadkeeper-threads.md) |
| API가 읽는 tracker 파일 | [스캔 JSON 계약](../../../portfolio-tracker/docs/contracts/portfolio-scan-result.md) |
| 로컬 실행·알림 운영 | [런북](07-local-runbook.md) |
| 세션 재개 패킷 | [bridge README](../agent-state-migrator-bridge/README.md) |
| 개인 프로젝트 연결 | [tracker](../../../portfolio-tracker/docs/README.md), [pt-mobile](../../pt-mobile/docs/README.md) |

## 기존 문서 읽는 법

`01`~`06` 문서, `agent-state-migrator-bridge/bridge-spec.md`, `superpowers/`는 요구사항·설계·계획 이력을 포함한다.
특히 초기 수집 설계의 migrator 경유 방식은 Codex·Claude 직접 수집으로 달라졌다.
변경을 시작할 때 현재 계약 → 관련 소스·테스트 → 필요한 과거 설계 순서로 읽는다.

`checked_on`은 소스 대조일이다. `verification: source-reviewed`는 운영 DB·개인 세션을 사용한 검증을 뜻하지 않는다.
문서 변경 시 사실·설계 의도·미검증 항목을 구분한다. 새 설계 결정이 필요한 작업에서는 결정 이유와 영향을 별도 ADR에 기록한다.
