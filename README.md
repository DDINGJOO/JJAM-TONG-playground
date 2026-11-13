# JJAM-TONG Playground

[JJAM-TONG](https://github.com/DDINGJOO/JJAM-TONG)의 관측성 라이브러리와 연동 도구를 시험하는 별도 MSA 프로젝트다. 게시판 API와 활동 기록 워커가 실제 Kafka·Redis·PostgreSQL을 사용한다. 대상 앱은 이 저장소에서, 관측 플랫폼과 라이브러리는 JJAM-TONG 저장소에서 개발한다.

| 저장소 | 역할 |
| --- | --- |
| [JJAM-TONG](https://github.com/DDINGJOO/JJAM-TONG) | 관측 라이브러리·분석기 연동·버전별 근거 저장·조회 |
| [JJAM-TONG-playground](https://github.com/DDINGJOO/JJAM-TONG-playground) | 라이브러리를 적용할 테스트 앱·로컬 인프라·장애 재현 |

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

Docker Compose v2·Python 3·JDK 17 이상이 필요하다. Docker 엔진을 먼저 실행한다. JDK의 `java`, `javac`, `jar` 명령을 PATH에서 찾거나 `JAVA_HOME`으로 지정할 수 있어야 한다. 호스트 Maven 설치 없이 Maven 컨테이너로 빌드한다. 아래 명령은 공개 저장소 두 개를 내려받아 계약 라이브러리를 만든 뒤 테스트 앱을 빌드한다. 플랫폼 코드는 Git에서 제외한 `.local/platform`에 둔다.

```sh
git clone https://github.com/DDINGJOO/JJAM-TONG-playground.git
cd JJAM-TONG-playground
git clone https://github.com/DDINGJOO/JJAM-TONG.git .local/platform
git -C .local/platform checkout --detach da7921926eb106512a52668442d3d8d3cb3fbc96
python3 .local/platform/libraries/evidence-contract-java/build.py
python3 scripts/build.py --library .local/platform/libraries/evidence-contract-java/build/evidence-contract.jar
docker compose config --quiet
python3 scripts/verify.py
```

이미 두 저장소가 있다면 기존 JJAM-TONG 경로의 계약 JAR을 `--library`로 지정해도 된다. 위 커밋은 재현을 위한 계약 라이브러리 기준이며, 플랫폼의 최신 구현을 뜻하지 않는다. `verify.py`는 앱과 인프라를 실제로 띄우고 Redis·Kafka 중지, 활동 DB 연결 차단을 포함한 9개 시나리오를 실행한다. 합성 게시글·이벤트와 로컬 볼륨은 실행 후에도 남는다.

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

## GitHub에서 자동으로 검사하는 범위

[Playground CI](.github/workflows/ci.yml)는 `main` push·Pull Request·수동 실행에서 계약 라이브러리를 고정 커밋으로 빌드하고 앱의 두 빌드를 만든다. Java 테스트, JAR·sidecar 검증의 반례 검사, Kafka 출력 파서 검사, 로컬 MSA의 9개 통합 시나리오를 실행한다. Actions는 커밋 해시로, 외부 컨테이너 이미지는 digest로 고정하고 CI의 계약 라이브러리 빌드에는 Temurin `21.0.13+9`를 사용한다.

빌드 결과에는 저장소 URL·Git 커밋·빌드 ID·모듈·최종 JAR SHA-256을 남긴다. 각 JAR의 실제 해시와 내부 manifest의 빌드 ID를 외부 sidecar·빌드 보고서와 대조한다. CI는 빌드·통합 검사 보고서와 sidecar를 Actions artifact에 7일간 보관한다. CI 로그와 artifact는 공개 저장소의 합성 검증 자료이므로 실제 요청·자격증명·개인정보를 입력하지 않는다. CI는 완료 후 자기 Compose 리소스를 중지한다.

CI는 같은 커밋의 `method-fixture`도 빌드하고 JavaParser·WALA로 전체 재분석한다. 메서드 색인과 GitHub 실행 정보를 담은 두 JSON 파일을 `jjamtong-method-index-실행ID-회차` artifact로 발행한다. 코드 본문과 실행 JAR은 이 artifact에 넣지 않는다. 분석에 실패하면 새 메서드 근거를 발행하지 않는다.

JJAM-TONG의 로컬 수집기가 이 artifact를 가져와 저장소·커밋·실행 회차·해시를 검사한 뒤 PostgreSQL에 버전별로 저장한다. 수집기와 DB는 로컬에서 별도로 실행해야 하며, Actions가 로컬 DB에 직접 접속하지는 않는다. 분석 범위는 외부 의존성이 없는 **`method-fixture`의 Java 17 plain JAR**이다. 게시판·활동 서비스의 Spring Boot 실행 JAR 분석, 지속적인 Trace 수집과 화면 갱신은 이 연결에 포함하지 않는다.

Kubernetes·AWS 배포도 이 workflow에서 수행하지 않는다. workflow에는 저장소 읽기 권한만 주며 배포용 secret을 요구하지 않는다. 권한과 이벤트 설정은 [GitHub의 토큰 권한 문서](https://docs.github.com/en/actions/tutorials/authenticate-with-github_token)와 [실행 이벤트 문서](https://docs.github.com/en/actions/reference/workflows-and-actions/events-that-trigger-workflows)를 따른다.

## 추가 실험 모듈

- [실행 모델 실험](EXECUTION-FIXTURE.md): MVC 일반 스레드·가상 스레드·Netty와 이벤트 문맥 전달을 비교한다. 기본 게시판 서비스와 별도 포트·테이블을 사용하며 기본 CI에서 이 실험을 실행하지는 않는다.
- [메서드 관측 fixture](method-fixture/README.md): 외부 의존성 없는 Java 코드와 A/B 소스 변형을 제공한다. 두 변형은 같은 Git 커밋에서 빌드할 수 있으며, 서로 다른 소스·JAR 해시로 구분한다.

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

로컬 PostgreSQL은 PostgreSQL 호환 JDBC 설정과 트랜잭션 경로만 검증한다. RDS PostgreSQL 연결, IAM 인증·TLS·장애 전환·AWS 네트워크·실제 저장소 I/O는 검증하지 않았다. Kubernetes manifest 적용이나 실제 클러스터 기동도 이번 범위에서 수행하지 않았다.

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
