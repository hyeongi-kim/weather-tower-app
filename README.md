# 날씨 관제탑 (Weather Tower) — Android 앱

라이딩·일상을 위한 개인 날씨 앱입니다. 전국 어디서나 쓸 수 있도록 위치는 앱을 열 때 기기의
마지막 알려진 위치를 읽고, 위치 권한이 없으면 공개 기준점(수원시청)으로 동작합니다.

- 패키지: `com.weathertower.app` · 최소 Android 8.0(API 26) · targetSdk 34
- 현재 버전: **v2.3** (`versionCode 5`)

## 주요 기능

| 영역 | 내용 |
|---|---|
| 예보 | Open-Meteo 8개 모델(ECMWF·UKMO·JMA·ICON·GEM·GFS·MeteoFrance·KNMI) 가중 평균 + ECMWF 앙상블 51멤버 50:50 혼합, 48시간·10일 예보 |
| 대기 | 미세먼지 PM2.5, 자외선, 풍향·돌풍, 일출·일몰, 60km/h 주행 체감온도, 어제 대비 |
| 활동 모드 | 일상 · 라이딩 · 캠핑 · 낚시 · 러닝 맞춤 조언 |
| 특보 | 한파·강풍·블랙아이스·호우·대설 배지와 인앱 배너 |
| 레이더 | ① **Windy 미래 강수 예보 지도**(embed.windy.com 비·눈 레이어, 자동재생 OFF · 지금/+3/+6/+9/+12/+24시간 칩 · 타임라인 드래그 · 크게 보기/브라우저 열기, 무료 예보는 3시간 단위) ② **과거~미래 통합 30km 컴퍼스**(실측 −1h/−30m/지금 RainViewer + 예보 +1h/+2h/+3h Open-Meteo 25점 배치) |
| 알림 | 로컬 푸시 4종(특보·레이더·3시간 비눈·21시 브리핑), 방해금지 시간, 기준 조절(설정) |
| 위젯 | 4×2 홈 화면 위젯 |
| 업데이트 | **앱 안에서 원클릭 자동 업데이트**(GitHub Releases 기반) |

## 앱 내 자동 업데이트

1. 앱이 `https://api.github.com/repos/hyeongi-kim/weather-tower-app/releases/latest` 를 조회합니다(공개 저장소, 토큰 불필요).
2. 릴리스 본문의 `versionCode: N`(없으면 태그 `vX.Y`)을 현재 `BuildConfig.VERSION_CODE`·`VERSION_NAME`과 비교합니다.
3. 새 버전이면 상단 배너 → 업데이트 창에서 변경 사항·진행률 바를 보며 APK를 내려받습니다.
4. 내려받은 APK는 FileProvider URI로 시스템 설치 화면(`ACTION_VIEW` + `application/vnd.android.package-archive`)에 전달합니다.
   "알 수 없는 앱 설치" 권한이 없으면 설정 화면(`ACTION_MANAGE_UNKNOWN_APP_SOURCES`)으로 안내합니다.

## Windy 미래 강수 예보 지도

- `https://embed.windy.com/embed.html?...&overlay=rain&product=ecmwf&calendar=now&lang=ko` 를 앱 안 WebView로 엽니다.
- 자동재생 없이 현재 시각에 고정된 상태로 시작하며(`play=1` 미사용), 앱의 ▶ 재생/⏸ 일시정지 버튼이 임베드의 `#playpause` 를 누릅니다.
- 시간대 칩은 `지금 / +3시간 / +6시간 / +9시간 / +12시간 / +24시간`. Windy 무료 예보는 시간대별 데이터가 **3시간 간격**으로만 갱신되어(ECMWF minifest step 3h) 칩도 3시간 단위입니다. 임베드의 하단 타임라인 막대를 드래그하면 1시간 단위 라벨로 아무 시각이나 고를 수 있습니다.
- 지도 드래그·타임라인 조작 중에는 상위 ScrollView가 터치를 가로채지 않습니다.

## 새 버전 배포 방법

```bash
# 1) app/build.gradle.kts 의 versionCode(+1), versionName 갱신
# 2) 릴리스 노트 작성 (마지막 줄에 versionCode: N 포함)
echo "..." > release-notes/v2.3.md
git commit -am "release: v2.3" && git tag v2.3 && git push origin main v2.3
```

`v*` 태그를 푸시하면 GitHub Actions(`.github/workflows/release.yml`)가
**단위 테스트 → APK 빌드 → 서명 인증서 검증 → GitHub Release 업로드**를 자동으로 수행합니다.
태그 이름은 `versionName`과 같아야 합니다(`v2.3` ↔ `2.3`).

## 서명 키

모든 APK는 같은 키로 서명해야 기존 설치 위에 덮어쓰기 업데이트가 됩니다.

- 저장소에는 키를 **커밋하지 않습니다**(`.gitignore`에 `*.jks`, `*.keystore`).
- GitHub Actions는 저장소 Secret **`DEBUG_KEYSTORE_BASE64`**(debug keystore의 base64)를 임시 파일로 복원해
  `WEATHERTOWER_KEYSTORE_FILE` 환경변수로 Gradle에 넘깁니다.
- 로컬 빌드는 `~/.android/debug.keystore`를 자동으로 사용합니다(필요하면 `WEATHERTOWER_KEYSTORE_FILE`로 지정).
- CI의 "Verify APK" 단계가 패키지명·versionCode·서명 인증서 SHA-256(끝 `…108874e`)을 검사합니다.

## 빌드

요구 사항: JDK 17, Android SDK platform 34 / build-tools 34.0.0

```bash
./gradlew testDebugUnitTest      # JVM 단위 테스트
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
```

## 데이터 출처 · 라이선스 표기

- 예보·앙상블·대기질: [Open-Meteo](https://open-meteo.com/) (CC BY 4.0) · ECMWF 앙상블 · AirKorea
- 레이더: [RainViewer](https://www.rainviewer.com/) 공개 타일 API (최대 지원 줌 z=7, 미지원 줌은 오류 타일 → z=6 폴백)
- 베이스 지도·지명: Esri World Dark Gray Base / Reference (`© Esri, HERE, Garmin, © OpenStreetMap contributors`)
- 역지오코딩·지명 검색: OpenStreetMap Nominatim · Open-Meteo Geocoding
- 앱 아이콘·UI: 이 저장소의 리소스

## 개인정보

- API 키·토큰·비밀번호를 코드에 담지 않습니다(모든 데이터 소스가 무인증 공개 API).
- 위치는 기기 안에서만 날씨·레이더 조회에 쓰이며 어디에도 저장·전송되지 않습니다.
- 즐겨찾기·설정·캐시는 기기의 앱 내부 저장소(SharedPreferences)에만 있습니다.
- 기본 좌표는 개인 위치가 아닌 공개 기준점(수원시청 37.2636, 127.0286)입니다.
