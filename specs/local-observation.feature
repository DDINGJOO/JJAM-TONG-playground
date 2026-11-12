@local_target @not_platform_support
Feature: 별도 MSA에서 관측 도구를 검증할 실행 조건을 재현한다
  Scenario: 글 작성과 캐시 조회 및 비동기 활동 투영
    Given 격리된 로컬 Kafka Redis PostgreSQL과 두 서비스가 준비된다
    When 합성 게시글을 작성하고 두 번 조회한다
    Then 같은 게시글이 반환되고 두 번째 조회는 Redis에서 읽는다
    And 워커에서 같은 게시글의 활동 기록을 조회한다

  Scenario: Redis 장애가 게시글 조회를 중단하지 않는다
    When 이 프로젝트의 Redis 컨테이너만 중지한다
    Then API는 DB fallback으로 같은 게시글을 반환한다
    And API readiness는 준비 상태다

  Scenario: 브로커 장애 중 글과 outbox를 보존한다
    When Kafka가 중지된 동안 글을 작성한다
    Then 글과 미발행 outbox가 함께 DB에 남는다
    When Kafka를 복구한다
    Then 해당 활동이 결국 한 번 반영된다

  Scenario: 동일 이벤트 재전달이 중복 효과를 만들지 않는다
    When 같은 event ID를 다시 발행한다
    Then 활동 레코드 수는 증가하지 않는다

  Scenario: DB 지연과 트랜잭션 오류를 구분한다
    When 로컬 전용 fault 설정으로 DB 읽기 지연을 주입한다
    Then 응답 값은 유지되며 지연이 측정된다
    When 글 작성 트랜잭션 중 SQL 오류를 주입한다
    Then 글과 outbox가 모두 롤백된다
    And API는 다음 정상 글 작성을 처리한다

  Scenario: 실제 배포 JAR과 별도 버전 근거를 검증한다
    Then 각 서비스 sidecar의 SHA256이 실행 JAR과 같다
    And 분석 인덱스가 없으므로 연결 상태는 UNRESOLVED다
    And 서로 다른 빌드의 최종 JAR digest를 구분한다

  Scenario: 활동 DB 장애 중 소비한 기록을 버리지 않는다
    Given 소비자의 미처리 메시지가 없다
    When 활동 DB의 연결을 차단하고 기존 연결을 종료한다
    And 게시판에 새 글을 저장하고 outbox를 Kafka에 발행한다
    Then 12회 이상 실패해도 해당 메시지의 소비 offset은 진행하지 않는다
    When 활동 DB 연결을 복구한다
    Then 같은 이벤트의 활동이 한 번 반영되고 미처리 메시지가 없어진다
