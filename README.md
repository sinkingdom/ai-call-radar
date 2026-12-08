# 📡 AI 콜레이더 (Android)

대리운전 기사용 **500m 순번·공백 레이더** 앱입니다. 카카오T 드라이버 등 기사 앱 화면에 콜이 뜨면
화면 글자를 **읽기만 해서** 출발지·도착지·요금·콜 종류·수신 시각을 기록하고, 알림과 플로팅 바로 알려 줍니다.

> **중요 원칙** — 이 앱은 화면을 읽고 알려 주기만 합니다. 콜을 대신 눌러 주거나 자동으로 수락하는
> 기능(매크로·자동 클릭·제스처 주입)은 코드에 존재하지 않습니다.

## 무엇을 하나

| 기능 | 설명 |
|---|---|
| 콜 수신 감지 | 접근성 서비스가 기사 앱 화면 텍스트 변화를 읽어 콜 1건을 판별 (패키지 목록은 설정에서 변경) |
| 실수령 계산 | 표기 요금이 `현금`이면 -20%(수수료)로 실수령 환산, 선결제(P)는 그대로 |
| 콜 종류 분류 | 제휴(070) → 저단가(칼질) → 일반 → 추천가 → 프리미엄 → 귀가지원 |
| 배지 인식 | 추천가 · 귀가지원 콜 · 프로 단독배정 · 배정취소 가능 · 무료보험 |
| 로컬 기록 | 기기 안 `calls.jsonl` 에 최대 1,200건 저장 (서버 없이도 동작) |
| 익명 핑 | `스팟 · 시각 · 종류 · 실수령 · 앱` 만 서버로 전송. 출발지/도착지 원문은 보내지 않음 |
| 500m 스팟 | 강남 7개 세부 스팟까지의 거리와 최근 30분 수신 콜 수 표시 |
| 플로팅 바 | 지도·기사 앱 위에 얇은 바 (`📍 내 구역 · 🔥 500m 최근 15분 N건`), 드래그 이동, ✕ 로 닫기 |
| 웹 대시보드 | 앱 안에서 공유 서버 페이지(예: `http://175.45.201.150:8082`)를 WebView 로 열기 |
| PRO 이용권 | 설치 후 **7일 무료 체험(PRO 무료 체험 D-7 ~ D-1)**, 지인 무료 코드 등록 시 영구 PRO |

## PRO 이용권 (7일 체험 · 지인 무료 코드)

- 앱을 처음 열면 `trial_start_at` 이 기기에 기록되고, 그때부터 **7일간 PRO 기능**(실시간 순위·플로팅 바·500m 빈 스팟 알림)이 열립니다.
  배지가 `PRO 무료 체험 D-7` → `D-1` 로 줄고, 8일째부터 자동으로 `BASIC (무료)` 로 바뀝니다.
- 사장님이 지인에게 주는 **무료 코드**를 넣으면 기간 제한 없이 `PRO (지인 무료)` 가 됩니다.
  - 앱은 `POST {서버}/api/redeem-code` 로 `{"code":"...","device_id":"aid-<ANDROID_ID>"}` 를 보내고
    `{"ok":true}` 를 받으면 등록, `{"ok":false,"reason":"already_used"|"invalid"}` 면 사유를 보여 줍니다.
    → **1코드 = 1기기** 제한은 서버가 코드별 사용 기기를 기억해야 실제로 강제됩니다.
  - 서버가 아직 `/api/redeem-code` 를 지원하지 않거나 꺼져 있으면, 기본 코드 `ZERO-VIP` · `SINKINGDOM-PRO`
    에 한해 기기에만 등록하고 화면에 "서버 미연결 · 기기에만 등록" 이라고 표시합니다.
- 무료 코드 목록은 `TrialManager.LOCAL_CODES` 에서, PRO 전용 기능 검사는 `TrialManager.isPro()` 에서 바꿉니다.

## 설치 (갤럭시)

1. GitHub Releases 에서 `AI-Call-Radar-debug.apk` 다운로드
   (`https://github.com/sinkingdom/ai-call-radar/releases`)
2. 파일 앱에서 APK 실행 → "출처를 알 수 없는 앱 설치" 허용 → 설치
3. 앱 실행 후 위에서부터 4가지를 차례로 켭니다
   - 접근성 서비스 → `AI 콜레이더 콜 수신 감지` 켜기
   - 위치 권한 → 허용
   - 다른 앱 위에 표시 → 허용
   - 알림 → 허용 (안드로이드 13 이상)
4. 카카오T 드라이버 앱을 열어 두면, 콜이 뜰 때 자동으로 기록·알림됩니다.

> debug 빌드라 서명이 테스트용입니다. 정식 배포 전에는 release 키로 서명해야 합니다.

## 설정

- **공유 서버 주소**: 기본 `http://175.45.201.150:8082`. 비워 두면 로컬 저장만 합니다.
- **감시할 기사 앱 패키지**: 기본 `com.kakao.taxi.driver`.
  다른 앱(티맵·콜마너·로지)은 실제 패키지명을 확인해 쉼표로 추가하면 됩니다.
  (패키지명 확인: 설정 → 애플리케이션 → 해당 앱 → 앱 정보의 패키지, 또는 `adb shell pm list packages`)

## 빌드

**지금 받을 수 있는 APK**: [Releases · v0.1-test](https://github.com/sinkingdom/ai-call-radar/releases/download/v0.1-test/AI-Call-Radar-debug.apk)

GitHub Actions 워크플로는 `ci/build-apk.yml` 에 들어 있습니다. Pickle GitHub 앱에 `workflows` 쓰기 권한이 없어
`.github/workflows/` 로 직접 올리지 못했습니다. 아래처럼 옮기면 push 때마다 자동 빌드·Release 갱신이 켜집니다.

```bash
mkdir -p .github/workflows
cp ci/build-apk.yml .github/workflows/build-apk.yml
git add .github/workflows/build-apk.yml && git commit -m "CI: APK 빌드" && git push
```

```bash
gradle :app:assembleDebug
# 결과: app/build/outputs/apk/debug/app-debug.apk
```

- Kotlin 1.9.24 / AGP 8.5.2 / Gradle 8.7 / compileSdk 34 / minSdk 26 / targetSdk 34
- AndroidX 미사용(프레임워크 API 만) → 의존성 최소, APK 가 가볍습니다.

## 알려진 한계 (v0.1)

- **순위(내가 몇 순위인지)는 아직 서버 집계가 필요합니다.** 앱은 수신 시각·스팟을 익명 핑으로 보낼 준비가
  되어 있지만, 8082 서버는 현재 정적 페이지라 집계 API 가 없습니다. 서버에 `POST /api/call-ping`
  수신부를 붙이면 같은 스팟의 수신 시각 차이로 순위를 계산할 수 있습니다.
- 스팟 좌표는 근사값이며, 위치는 마지막으로 알려진 위치만 사용합니다(배터리 절약).
- 콜 종류·주소 추출은 기사 앱 화면 문구에 의존합니다. 앱 UI 가 바뀌면 규칙 조정이 필요합니다.
- 티맵·콜마너·로지 패키지명은 기본값에 없습니다(확인 후 설정에서 추가).
