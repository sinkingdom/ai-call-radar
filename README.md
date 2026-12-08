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
| 500m 스팟 | 강남 7개 세부 스팟까지의 거리와 최근 30분 수신 콜 수 표시 (GPS 로 최신 좌표를 계속 받아 갱신) |
| 플로팅 바 | 지도·기사 앱 위에 얇은 바 (`📍 내 구역 · 🔥 500m 최근 15분 N건`), 드래그 이동, ✕ 로 닫기 |
| 웹 대시보드 | 앱 안에서 공유 서버 페이지(예: `http://175.45.201.150:8082`)를 WebView 로 열기. 내 GPS 좌표를 `?lat=&lng=` 로 넘겨 지도가 내 위치에서 열린다 |
| 근처 콜 알림 | 내 1km 안에서 다른 기사가 잡은 콜을 7초 간격으로 확인해 **음성 없이** 알림 (PRO) |
| 운행일지(가계부) | 배정 완료 화면을 읽어 콜을 자동 기록, **낮 12시 기준 하루**로 묶어 수수료·보험·교통비를 뺀 **진짜 순수익** 계산 |
| 월별 달력·앱별 비교 | 날짜별 콜수·순수익 달력, 카카오T·티맵·콜마너·로지 앱별 수익 비교, 3초 수정(팁·경유·교통비) |
| PRO 이용권 | 설치 후 **7일 무료 체험(PRO 무료 체험 D-7 ~ D-1)**, 지인 무료 코드 등록 시 영구 PRO |

## 근처 콜 알림 (음성 없음)

앱이 콜 카드를 읽으면 `POST /api/call-ping` 으로 출발지·도착지·요금·콜 종류·내 좌표를 함께 보냅니다.
서버는 이 값을 **메모리에 15분만** 들고 있다가 `GET /api/recent-calls` 로 돌려줍니다. 앱은 7초마다
내 주변 1km 안, **다른 기기**가 잡은 콜을 받아 일반 알림으로 띄웁니다(TTS·음성 안내 없음).

- 카드가 뜨면 `seen`, 10초 안에 사라지면 `vanished` 로 한 번 더 알립니다. 서버는 둘을 한 건으로 합칩니다.
- 같은 콜(지문 `fp`)은 한 번만 알리고, 앱에서 켜 둔 콜 종류·콜 앱만 알립니다.
- 알림 제목 `320m 근방 · 프리미엄 콜 포착`, 본문 `역삼 → 판교 · 45,000P` — **이모지 없이** 콜 종류 이름 글자에만 색을 입힙니다(`ForegroundColorSpan`).

| 콜 종류 | 앱 화면 색 | 알림 글자 색 |
|---|---|---|
| 프리미엄 | `#F59E0B` | `#D97706` |
| 일반 | `#22C55E` | `#16A34A` |
| 추천가 | `#EF4444` | `#DC2626` |
| 귀가지원 | `#06B6D4` | `#0891B2` |
| 제휴 | 기본 글자색 | 기본 글자색 |
| 저단가 | 기본 글자색 | 기본 글자색 |

## 운행일지(가계부)

앱 두 번째 탭입니다. 기사 앱에서 **콜을 수락하면** 배정 완료 화면(`배정 완료`, `카드 | 확정`, `현금`, `무료보험` …)을
읽어 운행 1건을 기기 안 `driving_log.jsonl` 에 자동으로 남깁니다. 같은 콜의 화면이 다시 그려져도 지문이 같으면
**2시간 안에는 한 건만** 저장합니다. 콜 제안(수락/거절) 화면은 잡지 않은 콜이라 넣지 않습니다.

- **낮 12시 기준 하루**: 자정이 아니라 `12:00 ~ 다음날 11:59` 를 한 근무일로 묶습니다(`ShiftClock.shiftDate`).
  밤 10시 콜과 새벽 3시 콜이 같은 일지에 남습니다.
- **진짜 순수익** = 요금 − 수수료 − 건당 보험료 − 교통비(셔틀·택시·버스) + 팁 + 경유비
  - 수수료: 카카오T **P 0%** · **현금 20%** · 티맵 **P 0%** · 로지·콜마너 **20%**
  - 건당 보험료는 설정에서 직접 넣습니다(기본 0원).
- **3초 수정**: 목록에서 `팁 +` · `경유 +` · `교통 +` 를 누르면 금액만 넣으면 끝. 배정취소·중복은 `제외` 로 순수익에서 뺍니다.
- **월별 달력**: 날짜 칸에 `콜수·순수익`(예: `3·12만`)이 뜨고, 날짜를 누르면 그날 운행만 아래에 보입니다.
- **앱별 비교**: 이번 근무일 기준 카카오T·티맵·콜마너·로지의 콜수와 순수익을 막대로 비교합니다.
- **직접 입력**: 자동으로 안 잡힌 콜은 `+ 직접 입력` 으로 출발지·도착지·요금·결제·팁·교통비를 넣습니다.
- 웹 대시보드(`index.html`)의 **운행일지** 탭은 같은 계산을 브라우저 `localStorage` 로 합니다(아이폰 Safari에서도 사용 가능).
  웹은 서버로 아무 것도 보내지 않습니다.

## PRO 이용권 (7일 체험 · 지인 무료 코드)

- 앱을 처음 열면 `trial_start_at` 이 기기에 기록되고, 그때부터 **7일간 PRO 기능**(실시간 순위·플로팅 바·500m 빈 스팟 알림)이 열립니다.
  배지가 `PRO 무료 체험 D-7` → `D-1` 로 줄고, 8일째부터 자동으로 `BASIC (무료)` 로 바뀝니다.
- 사장님이 지인에게 주는 **무료 코드**를 넣으면 기간 제한 없이 `PRO (지인 무료)` 가 됩니다.
  - 앱은 `POST {서버}/api/redeem-code` 로 `{"code":"...","device_id":"<ANDROID_ID>"}` 를 보내고
    `{"ok":true}` 를 받으면 등록, `{"ok":false,"reason":"already_used"|"invalid"}` 면 사유를 보여 줍니다.
    → **1코드 = 1기기** 제한은 서버가 코드별 사용 기기를 기억해야 실제로 강제됩니다.
  - 서버가 아직 `/api/redeem-code` 를 지원하지 않거나 꺼져 있으면, 기본 코드 `ZERO-VIP` · `SINKINGDOM-PRO`
    에 한해 기기에만 등록하고 화면에 "서버 미연결 · 기기에만 등록" 이라고 표시합니다.
- 무료 코드 목록은 `TrialManager.LOCAL_CODES` 에서, PRO 전용 기능 검사는 `TrialManager.isPro()` 에서 바꿉니다.

## 내 위치(GPS) 갱신 — v1.0.2

예전에는 `LocationManager.getLastKnownLocation()` 만 읽어서, 기기에 남은 옛 캐시 좌표가 그대로 쓰이거나
캐시가 비어 있으면 영영 "위치 확인 중" 에 머물렀다. 지금은 `ZoneLocator` 가 직접 위치를 요청한다.

| 상황 | 동작 |
|---|---|
| 화면이 보이는 동안(`MainActivity`·`WebDashboardActivity` `onResume`) | GPS·NETWORK 로 **8초 간격** 위치 요청 |
| 콜이 잡힌 순간(`CallAccessibilityService`) | **4초 간격**으로 90초 동안 더 촘촘히 받아 핑에 최신 좌표를 싣는다 |
| 화면이 가려지면(`onPause`) | 위치 요청을 즉시 내린다(배터리) |
| 좌표가 들어오면 | 스팟 거리·내 구역·플로팅 바를 곧바로 다시 그린다(`ZoneLocator.addWatcher`) |

- 캐시 좌표만 있으면 그 좌표를 먼저 쓰고, 능동 요청으로 더 새 좌표가 오면 그쪽으로 바꿉니다.
- 정확도 2km 보다 나쁜 좌표는 최근 좌표가 있을 때 버립니다.
- 내 구역 카드에는 `방금 위치` · `12분 전 위치` 처럼 **좌표가 언제 잡힌 것인지** 함께 표시합니다.
- 강남 7개 스팟에서 3km 넘게 떨어져 있으면 "강남 스팟 밖" 으로 표시하고 가장 가까운 스팟까지의 거리를 보여 줍니다.
- 웹 지도(`index.html`)는 `?lat=&lng=` 또는 `window.aicallSetMyLocation(lat, lng)` 로 받은 좌표에
  **내 위치 마커 + 반경 500m 원**을 그리고 그 자리로 중심을 옮깁니다. 좌표가 없으면 브라우저 GPS
  (`navigator.geolocation`)를 쓰고, 그것도 막혀 있으면 강남 7개 스팟 기준으로 보여 줍니다.
- 앱의 웹 대시보드는 `WebSettings.setGeolocationEnabled(true)` + `onGeolocationPermissionsShowPrompt`
  허용으로, 페이지가 직접 GPS 를 물어도 동작합니다.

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

### 갤럭시에서 꼭 필요한 두 가지 (사이트로드 설치)

- **제한된 설정 허용**: 안드로이드 13+ 에서는 APK 로 직접 설치한 앱이 접근성 서비스를 바로 켜지 못합니다.
  `설정 → 애플리케이션 → AI 콜레이더 → 오른쪽 위 ⋮ → 제한된 설정 허용` 을 먼저 눌러 주세요.
- **배터리 최적화 제외**: `설정 → 배터리 → 백그라운드 사용 제한 → AI 콜레이더 → 제한 없음`.
  삼성은 절전이 강해서 이걸 안 하면 레이더가 조용히 꺼질 수 있습니다.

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

### 릴리즈 AAB (Google Play 내부 테스트)

업로드 키는 `ai-call-radar-release.jks` (별칭 `ai_call_radar`, RSA 2048-bit, 2054-04-26까지 유효)이고,
비밀번호는 저장소 밖 `/workspace/.secrets/ai-call-radar-keystore.env` (chmod 600)에만 있습니다.
키와 비밀번호 파일은 `.gitignore` 로 커밋에서 빠집니다. **키를 잃으면 같은 앱으로 다시 올릴 수 없으니 따로 백업하세요.**

```bash
export JAVA_HOME=/workspace/.toolchain/jdk-17.0.21.1+2
export GRADLE_USER_HOME=/workspace/.toolchain/gradle-home
/workspace/.toolchain/gradle-8.7/bin/gradle --no-daemon :app:testDebugUnitTest :app:bundleRelease
# 결과: app/build/outputs/bundle/release/app-release.aab (versionCode 3 · versionName 1.0.2)
```

- 서명 정보는 환경변수(`AICALL_KEYSTORE_FILE`·`AICALL_KEYSTORE_PASSWORD`·`AICALL_KEY_ALIAS`·`AICALL_KEY_PASSWORD`)
  → `AICALL_KEYSTORE_ENV`(기본 `../.secrets/ai-call-radar-keystore.env`) → `app/keystore.properties` 순으로 읽습니다.
  키가 없으면 release 빌드는 서명 없이 나오고 경고만 띄웁니다.
- 플레이 콘솔 이미지(아이콘 512×512, 그래픽 1024×500)는 `python3 tools/make_play_images.py` 로 다시 만듭니다
  (결과: `downloads/ai-call-radar-512.png`, `downloads/ai-call-radar-feature.png`).

## 알려진 한계 (v0.1)

- **순위는 서버가 집계한 추정치입니다.** 8082 서버에 `POST /api/call-ping`·`GET /api/summary` 가 붙어
  스팟별 15/30분 콜 수와 기기 수, 최근 수신 순서(`rank_est`, 1=가장 최근)를 계산합니다. 앱 화면의 순위
  표시를 이 값으로 바꾸는 일은 아직 남아 있습니다(서버 운영 문서: `ai-call-radar/server-README.md`).
- 스팟 좌표는 근사값이며, 위치는 마지막으로 알려진 위치만 사용합니다(배터리 절약).
- 콜 종류·주소 추출은 기사 앱 화면 문구에 의존합니다. 앱 UI 가 바뀌면 규칙 조정이 필요합니다.
- 티맵·콜마너·로지 패키지명은 기본값에 없습니다(확인 후 설정에서 추가).
