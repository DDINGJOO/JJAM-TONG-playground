# JJAM-TONG MSA 관측 대상

JJAM-TONG 라이브러리를 로컬에서 적용할 별도 합성 프로젝트다. 게시판 API와 활동 기록 워커가 실제 Kafka·Redis·PostgreSQL을 사용한다. 업무 코드는 이 저장소에 두고, 관측 플랫폼과 라이브러리는 JJAM-TONG 저장소에서 개발한다.

이 앱은 운영 서비스가 아니다. 인증과 권한 모델은 구현하지 않았으며, 호스트에는 `127.0.0.1` 포트만 연다. 예제 데이터와 로컬 DB 자격증명은 모두 합성 값이다.

## 요청과 이벤트 흐름

```mermaid
flowchart LR
  Client --> API[board-api :28180]
  API --> Cache[(Redis)]
  API --> Board[(PostgreSQL board DB)]
  Board --> Outbox[단일 outbox publisher]
  Outbox --> Kafka[Kafka board.events]
  Kafka --> Worker[activity-worker :28181]
  Worker --> Activity[(PostgreSQL activity DB)]
```

API는 게시글과 outbox를 같은 DB 트랜잭션에 저장한다. outbox는 아직 Kafka에 전달하지 못한 이벤트를 보관하는 테이블이다. 별도 주기 작업이 Kafka의 응답을 확인한 뒤 발행 상태를 바꾼다. DB와 Kafka 사이의 전송은 최소 한 번(at-least-once)이므로 같은 이벤트가 다시 도착할 수 있다.

워커는 소비 실패를 1초 간격으로 계속 재시도한다. Spring Kafka의 기본 오류 처리기는 기본 재시도를 소진한 레코드를 기록하고 넘어갈 수 있으므로, 이 대상은 무제한 재시도와 모든 예외의 재시도를 명시하고 실패 레코드를 건너뛰지 않는다. 잘못된 이벤트가 계속 실패하면 해당 파티션과 같은 소비 작업의 진행이 막힐 수 있다. 실패 이벤트를 별도 큐로 옮기는 정책은 아직 정하지 않았다. [Spring Kafka 4.1.2 오류 처리](https://docs.spring.io/spring-kafka/reference/kafka/annotation-error-handling.html)를 기준으로 구현했다.

워커는 이벤트 ID를 중복 방지 키로 사용한다. 처리한 ID와 활동 기록을 같은 트랜잭션에 저장하며, 같은 ID를 다시 받으면 활동 기록을 추가하지 않는다. 단일 PostgreSQL 서버에 서비스별 DB를 두되 상대 서비스 테이블을 직접 조회하지 않는다. 로컬 계정은 공유하므로 DB 권한 격리 검증을 대신하지 않는다.

Redis는 게시글 조회용 캐시다. Redis 장애 시 DB에서 읽고 `X-Cache: FALLBACK`을 반환한다. 업데이트·삭제 후 캐시를 지우지만 DB와 Redis를 원자적으로 갱신하지는 않는다. 캐시 유효시간(TTL)은 30초이며, 동시 요청과 무효화 실패가 겹칠 때의 오래된 값은 후속 관측 시나리오로 남긴다.

API readiness는 DB를 확인한다. Redis와 Kafka 장애만으로 글 저장이나 DB 조회를 막지 않는다. 최초 Compose 기동은 인프라가 준비될 때까지 기다리며, 실행 중 장애는 별도 검증한다.

## 로컬 실행

Docker·Python 3·JDK 17 이상이 필요하다. 아래 명령은 이 대상 저장소의 루트에서 실행한다. 호스트 Maven 설치 없이 Maven 컨테이너로 빌드한다. 먼저 JJAM-TONG 저장소에서 버전 계약 라이브러리 JAR을 만든다. 아래 변수에는 각자 실제 위치를 넣는다.

```sh
export JJAM_PLATFORM_DIR=/path/to/JJAM-TONG
python3 "$JJAM_PLATFORM_DIR/libraries/evidence-contract-java/build.py" --java-home /path/to/jdk-17
python3 scripts/build.py --library "$JJAM_PLATFORM_DIR/libraries/evidence-contract-java/build/evidence-contract.jar"
docker compose config --quiet
python3 scripts/verify.py
```

`scripts/build.py`는 라이브러리를 대상 저장소의 `.local/m2`에만 설치한다. `sandbox-b1`과 `sandbox-b2` 빌드를 각각 만들며, 빌드 ID를 JAR manifest에 넣어 최종 파일 내용과 해시값(digest)이 다르게 만들어지는지 확인한다. 두 빌드는 같은 소스 revision을 사용할 수 있다. 소스 변경 전후 비교와 자동 메서드 분석을 검증했다는 뜻은 아니다.

`python3 scripts/verify.py --check-parser`는 Docker를 호출하지 않고 Kafka CLI의 미사용 파티션·최초 메시지 미커밋·정상 커밋 세 입력을 검사한다. CLI의 `-`는 수치 0으로 바꾸지 않고 미확인 값으로 보존한다. 통합 검사도 이 사전 검사를 먼저 실행한다.

`scripts/verify.py`는 이 프로젝트의 Compose 리소스를 기동하고 아래 시나리오를 실행한다. 이미 실행 중이면 `--no-start`로 빌드를 생략한다. Redis·Kafka 중지는 `jjamtong-sandbox` 프로젝트 안에서만 수행하며, 검사 후 `finally` 절에서 다시 시작한다. 검증 전후에 기존 다른 컨테이너 ID와 이름이 유지되는지도 확인한다.

```sh
curl http://127.0.0.1:28180/actuator/health/readiness
curl http://127.0.0.1:28180/evidence/build
curl http://127.0.0.1:28181/evidence/build
# 사용을 마치면 이 프로젝트만 중지한다. DB와 Kafka volume은 유지한다.
docker compose down
```

로그, Maven 캐시, 빌드 JAR, 외부 빌드 식별 정보 파일(sidecar)과 원시 검증 보고서는 `.local/`에 저장하며 Git에서 제외한다. 다른 프로젝트를 정리하거나 volume을 지우는 명령은 사용하지 않는다.

## 검사할 시나리오

| 시나리오 | 판정할 결과 |
| --- | --- |
| 글 작성·두 번 조회·비동기 소비 | 같은 글을 반환하고 두 번째 조회가 캐시 HIT이며 활동이 생성된다. |
| Redis 중지 | DB fallback으로 같은 글을 반환하고 readiness가 UP이다. |
| Kafka 중지·복구 | 글과 미발행 outbox가 남고, 복구 후 해당 활동이 생성된다. |
| 동일 이벤트 재전달 | 소비자의 미처리 메시지 수(lag)가 0으로 돌아와도 활동 건수가 늘지 않는다. |
| DB 읽기 지연 | PostgreSQL `pg_sleep`으로 지연을 주입해도 응답 값이 유지된다. |
| DB 쓰기 오류 | 게시글과 outbox를 모두 삽입한 뒤 SQL 오류를 주입하면 두 테이블의 쓰기가 모두 롤백된다. 다음 정상 쓰기는 성공한다. |
| 수정·삭제 | 갱신된 글을 읽고 삭제 후 404를 받으며 세 종류의 활동이 남는다. |
| 활동 DB 연결 차단·복구 | outbox 발행 후 12회 이상 소비 실패해도 소비 위치(offset)를 넘기지 않으며, DB 복구 후 활동이 한 번 반영된다. |
| 최종 JAR·별도 버전 근거 | 두 서비스가 실제 JAR hash를 검사하고 서로 다른 두 빌드 digest를 유지한다. 분석 지도는 없으므로 UNRESOLVED다. |

대응 시나리오는 [로컬 요구사항](specs/local-observation.feature)에 있다. Python 통합 검사는 위 결과를 실제로 검사하며, Gherkin 자체를 실행하는 BDD runner는 추가하지 않았다. `.local/verification-results.json`에 실행 시각·결과·지연·이미지 식별을 기록한다. 실패 시 통과 보고서를 새로 만들지 않는다.

`/_test/*` 경로는 Compose의 `JJAM_TEST_FAULTS=true`일 때만 사용한다. DB 지연은 최대 2초로 제한하고, 오류 주입은 다음 쓰기 한 건에만 적용한다. Kubernetes로 옮길 때 이 설정은 끈다.

## 버전 근거와 현재 한계

각 최종 JAR을 패키징한 뒤 외부 빌드 식별 정보 파일(sidecar)인 `*.properties`를 만든다. repository·revision·build·module·artifact SHA256과 소스의 clean/dirty 상태를 남긴다. 최종 artifact hash를 그 JAR 안에 다시 넣는 순환 구조는 만들지 않는다.

시작할 때 JJAM-TONG의 `BuildIdentity`와 `ArtifactDigests`로 sidecar와 실제 `/app/app.jar`의 digest를 비교한다. 다르면 앱 기동이 실패한다. `/evidence/build`는 이 값을 반환하고, 분석 인덱스가 없으므로 `EvidenceLinker`의 `UNRESOLVED`를 반환한다. 공급한 metadata가 실제 소스에서 왔다는 서명 검증은 수행하지 않는다.

라이브러리의 외부 앱 적용과 버전 확인은 준비하지만, 메서드 자동 분석·private/self-call 자동 계측·분산 trace 수집은 아직 없다. 호출 관계를 시험할 수 있도록 API에 private 메서드·오버로드·인터페이스 구현과 비동기 이벤트 경로를 두었다. 다음 단계는 분석기와 런타임 계측 방식 선택 및 [정적·실행 분석의 12개 검증 조건(C01~C12)](https://github.com/DDINGJOO/JJAM-TONG/blob/main/docs/experiments/CODE-ANALYSIS-COMPARISON.md#같은-게시판-입력과-독립-기대값)의 실행이다.

## Kubernetes와 RDS로 옮길 때

두 앱은 상태를 외부 DB·Redis·Kafka에 두고 컨테이너 이미지로 실행한다. 설정은 `JDBC_URL`, `DB_USER`, `DB_PASSWORD`, `KAFKA_BOOTSTRAP`, `REDIS_HOST`, `REDIS_PORT` 환경변수로 받는다. `JJAM_BUILD_MANIFEST`와 `JJAM_ARTIFACT_PATH`로 버전 근거 위치도 바꿀 수 있다.

향후 Deployment는 앱별로 나누고 환경 설정은 ConfigMap·Secret으로 공급한다. liveness와 readiness에는 `/actuator/health/liveness`, `/actuator/health/readiness`를 사용한다. Compose는 앱별 512MiB, Redis 128MiB, PostgreSQL 384MiB, Kafka 1GiB의 상한을 둔다. 현재 outbox publisher는 단일 인스턴스이며 다중 Pod의 claim·잠금·이벤트 순서 보장은 검증하지 않았다.

로컬 PostgreSQL은 RDS PostgreSQL과 연결할 JDBC 설정과 트랜잭션 경로를 준비하는 용도다. RDS IAM 인증·TLS·장애 전환·AWS 네트워크·실제 저장소 I/O는 검증하지 않았다. Kubernetes manifest 적용이나 실제 클러스터 기동도 이번 범위에서 수행하지 않았다.

## 고정한 의존성

| 용도 | 버전 |
| --- | --- |
| Java 빌드 | `maven:3.9.9-eclipse-temurin-21` |
| Java 실행 | `eclipse-temurin:21.0.13_9-jre-noble` 및 Dockerfile의 고정 digest |
| 프레임워크 | Spring Boot `4.1.2`, BOM이 관리하는 클라이언트 사용 |
| Kafka | `apache/kafka:4.3.2` |
| Redis | `redis:8.10.3-alpine` |
| PostgreSQL | `postgres:17.11-alpine` |

버전과 배포물의 존재를 공식 [Boot BOM](https://repo.maven.apache.org/maven2/org/springframework/boot/spring-boot-dependencies/4.1.2/spring-boot-dependencies-4.1.2.pom), [Kafka Docker 문서](https://kafka.apache.org/43/getting-started/docker/), [Maven](https://hub.docker.com/_/maven), [Redis](https://hub.docker.com/_/redis), [PostgreSQL](https://hub.docker.com/_/postgres), [Temurin](https://hub.docker.com/_/eclipse-temurin)에서 확인했다. 태그 변경 가능성을 구분하기 위해 실제 실행 이미지 ID도 결과에 기록한다. 컨테이너 취약점과 전이 의존성 전체 라이선스 검사는 별도다.

Spring Boot·Kafka는 Apache-2.0, PostgreSQL은 PostgreSQL License다. Redis 8은 RSALv2·SSPLv1·AGPLv3 선택 구조이며 BSD로 취급하지 않는다. 로컬 검증에서는 수정하지 않은 별도 Redis 서버 이미지를 사용한다. [Redis 라이선스](https://redis.io/legal/licenses/)와 [PostgreSQL 라이선스](https://www.postgresql.org/about/licence/)를 기준으로 향후 재배포·서비스 제공 형태를 별도 검토한다.
