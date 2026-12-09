# 웹 대시보드 (`http://175.45.201.150:8082`)

안드로이드 앱이 WebView 첫 화면으로 여는 웹 레이더 페이지의 **배포본 사본**입니다.

- 운영 위치: `175.45.201.150:/root/ai-call-radar/index.html` (`ai-call-radar.service`, 8082)
- 편집 원본: `/workspace/ai-call-radar/index.html` — 고친 뒤 서버로 올리고, 그 파일을 이 폴더에 복사해 커밋합니다.
  (페이지는 서버에서 정적으로 서빙되고 앱은 URL 로 열기 때문에, 이 사본은 기록·백업용입니다.)
- 지도: 카카오맵 JavaScript SDK (도메인 `http://175.45.201.150:8082` 등록 필요)
- 데이터: `/api/summary`(내 반경 + 동·서·남·북 4방향 `ring`), `/api/recent-calls`
  — 서버 코드는 `175.45.201.150:/root/ai-call-radar/server.py` 에 있고 이 저장소에는 없습니다.
