# SSDAudioAndroid (USB-C 외장 SSD 자동 재연결 음악 플레이어)

iOS 버전(`SSDAudioiOS`)과 동등한 기능을 Android 에 맞게 구현한 앱입니다.
Kotlin + Jetpack Compose + Material 3 + Media3(ExoPlayer) 기반이며 `minSdk = 26`, `targetSdk = 35`, `compileSdk = 35` 입니다.

## 주요 기능

### 1. 외장 SSD 연결 (SAF) 및 2TB 대용량 최적화
- `ACTION_OPEN_DOCUMENT_TREE` 로 최초 1회 SSD 음악 루트 폴더를 선택하면 `takePersistableUriPermission` 으로 읽기 권한을 저장합니다.
- 다음 실행부터는 파일 앱을 거치지 않고 저장된 tree URI 로 자동 연결됩니다.
- **캐시 우선 연결**: `filesDir/SSDAudioIndex/library_index_v1.json` 에 저장된 로컬 인덱스 캐시를 먼저 복원합니다.
  자동 전체 스캔은 하지 않으므로 2TB·수십만 곡 환경에서도 연결 직후 UI 가 멈추지 않습니다. (`SSD 이름 연결됨 · N곡 (캐시)`)
- **전체 스캔은 다음 경우에만 실행**: ① 캐시가 없을 때 ② `폴더 연결`로 새 폴더를 골랐을 때 ③ 상단 `재스캔` 버튼을 눌렀을 때
- **연결 실패 시 1회 자동 재시도**: 앱 시작 시 SSD 가 아직 마운트되지 않아 루트에 접근하지 못하면 2초 뒤 한 번만 다시 시도합니다.
- 스캔은 `DocumentsContract.buildChildDocumentsUriUsingTree` 로 폴더별 자식을 직접 조회하는 빠른 백그라운드 스캔입니다.
  - 지원 오디오: `mp3`, `m4a`, `wav`, `flac`, `aac`, `ogg`, `opus` (ExoPlayer 기본 디코더 기준)
  - 같은 폴더의 동일 파일명 `.lrc` 우선 매칭, 없으면 다른 폴더의 동일 base 이름 `.lrc` 로 폴백
  - 스캔 중 0.5초 간격으로 `N곡 발견` 진행 표시, 숨김 파일 제외

### 2. 백그라운드 재생 & 잠금화면 컨트롤
- `androidx.media3:media3-exoplayer` + `media3-session` (`MediaSessionService` / `PlaybackService`) 사용
- 화면이 꺼지거나 다른 앱을 사용해도 재생이 유지되며, 알림창·잠금화면·블루투스 이어폰의 재생/일시정지/이전/다음 컨트롤이 동작합니다.
- 오디오 포커스 처리, 헤드폰 연결 해제 시 자동 일시정지(`setHandleAudioBecomingNoisy`), 재생 중 절전 방지(`WAKE_MODE_LOCAL`) 포함

### 3. 3개 탭 UI + 미니 플레이어 (Jetpack Compose, 다크 테마)
- **상단 바**: `SSD Audio` 제목, 상태 메시지, `재연결`, `재스캔`, `폴더 연결` 버튼
- **폴더 탭**
  - 디바운스(250ms) 백그라운드 검색, 제목·폴더 경로·파일 이름 검색, 상위 200곡 제한 및 안내 문구
  - `전체 재생` / `셔플 재생` 버튼
  - 계층형 폴더 탐색(폴더 상세에서도 하위 포함 전체/셔플 재생), `직속 N곡 · 하위 포함 M곡` 표시
  - 곡 행: `LRC` 뱃지, 즐겨찾기 하트, `+` 플레이리스트 담기
- **가사 탭**
  - UTF-8 `.lrc` 파서(CP949/EUC-KR 자동 폴백, 다중 타임스탬프, `[offset:ms]` 지원)
  - `-0.5s` / `+0.5s` 싱크 조절(곡별 저장, 0.1초 단위)
  - 가사 터치 시 해당 구간으로 시크, 활성 가사 자동 스크롤
- **보관함 탭**
  - 즐겨찾기 목록(`전체/셔플 재생`)
  - 플레이리스트 CRUD: `+ 새 목록`, 상세에서 이름 변경, 곡 순서 위/아래 이동, 곡 삭제, `전체/셔플 재생`
  - 곡 담기 바텀시트에서 바로 새 플레이리스트를 만들며 담기 가능
- **하단 미니 플레이어**: 시크바, 시간 표시, 곡 제목/폴더, 이전·재생/일시정지·다음·셔플 토글·반복 모드(`끔/전체/한곡`)

## 프로젝트 구조

```
android/
├── settings.gradle.kts / build.gradle.kts / gradle.properties
├── gradlew / gradlew.bat / gradle/wrapper/          # Gradle 8.11.1 wrapper
└── app/
    ├── build.gradle.kts
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── java/com/ssdaudio/android/
        │   │   ├── core/       # Android 의존 없는 순수 로직 (단위 테스트 대상)
        │   │   │   ├── Models.kt / LrcParser.kt / FolderTree.kt
        │   │   │   ├── LibraryOps.kt / PlaybackQueue.kt
        │   │   │   ├── ScanBuilder.kt / IndexCacheCodec.kt
        │   │   ├── data/SafLibrary.kt        # SAF 권한·스캔·캐시 파일 I/O
        │   │   ├── player/PlaybackService.kt # Media3 MediaSessionService
        │   │   ├── player/PlayerViewModel.kt # 앱 상태·재생 제어
        │   │   ├── ui/         # Theme, AppRoot, FoldersTab, LyricsTab, LibraryTab, MiniPlayer, Components, AddToPlaylistSheet
        │   │   └── MainActivity.kt
        │   └── res/            # strings, themes, adaptive launcher icon
        └── test/java/com/ssdaudio/android/core/
            ├── LrcParserTest.kt
            ├── ScanBuilderTest.kt
            ├── FolderTree100kTest.kt
            ├── SearchAndQueueTest.kt
            └── LibraryOpsTest.kt
```

## 로컬 빌드·테스트

JDK 17 과 Android SDK(platform 35, build-tools 35.0.0)가 필요합니다.

```bash
cd android
export ANDROID_HOME=/path/to/Android/Sdk
./gradlew testDebugUnitTest assembleDebug
```

- 단위 테스트 결과: `app/build/reports/tests/testDebugUnitTest/index.html`
- 디버그 APK: `app/build/outputs/apk/debug/app-debug.apk` (서명된 디버그 키로 바로 설치 가능)

## GitHub Actions 빌드

`main` 브랜치의 `android/**` 변경 시 단위 테스트와 디버그 APK 빌드를 실행하려면
GitHub 웹에서 `.github/workflows/build-android.yml` 파일을 추가해 아래 내용을 그대로 커밋하면 됩니다.

```yaml
name: Build Android Debug APK

on:
  push:
    branches: [ main ]
    paths:
      - 'android/**'
      - '.github/workflows/build-android.yml'
  pull_request:
    branches: [ main ]
    paths:
      - 'android/**'
      - '.github/workflows/build-android.yml'
  workflow_dispatch:

permissions:
  contents: read

jobs:
  build-android:
    runs-on: ubuntu-latest

    defaults:
      run:
        working-directory: android

    steps:
      - name: Checkout
        uses: actions/checkout@v4

      - name: Set up JDK 17
        uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '17'

      - name: Set up Android SDK
        uses: android-actions/setup-android@v3

      - name: Install Android SDK packages
        run: |
          yes | sdkmanager --licenses > /dev/null || true
          sdkmanager "platforms;android-35" "build-tools;35.0.0" "platform-tools"

      - name: Make gradlew executable
        run: chmod +x ./gradlew

      - name: Run unit tests
        run: ./gradlew testDebugUnitTest --no-daemon --stacktrace

      - name: Build debug APK
        run: ./gradlew assembleDebug --no-daemon --stacktrace

      - name: Upload debug APK artifact
        uses: actions/upload-artifact@v4
        with:
          name: SSDAudioAndroid-apk
          path: android/app/build/outputs/apk/debug/app-debug.apk
          if-no-files-found: error
          retention-days: 30
```

## 사용 흐름
1. USB-C 외장 SSD(ExFAT/FAT32/일반 파일시스템)를 안드로이드 기기에 OTG/USB-C 로 연결하고 앱을 엽니다.
2. 오른쪽 위 **폴더 연결** 버튼으로 최초 1회만 SSD 음악 루트 폴더를 선택합니다.
3. 이후에는 SSD 를 꽂고 앱을 열면 저장된 접근 권한으로 자동 연결되고, 캐시에서 곡·폴더·즐겨찾기·플레이리스트가 바로 복원됩니다.
4. 곡을 SSD 에 **추가하거나 삭제했을 때만** 상단 바 **재스캔** 버튼을 한 번 눌러 주세요. (평소 연결은 캐시만 사용)
5. Android 13 이상에서는 알림 권한을 허용하면 잠금화면·알림창 미디어 컨트롤이 더 안정적으로 표시됩니다.

## 참고
- iOS 버전과의 차이: iOS 는 AVFoundation 형식(`alac`, `aiff`, `caf` 포함)을 재생했지만, Android 는 ExoPlayer 가 기본 지원하는 `mp3/m4a/wav/flac/aac/ogg/opus` 를 스캔 대상으로 합니다.
- 셔플 재생은 목록을 무작위 순서로 한 번 섞어 같은 곡이 중복 재생되지 않도록 하며, 재생 중 셔플을 켜거나 끄면 현재 곡을 유지한 채 순서만 다시 정렬합니다.
- `library_index_v1.json` 캐시에는 SAF 문서를 다시 열기 위한 `docId`/`lrcDocId` 가 함께 저장됩니다.
