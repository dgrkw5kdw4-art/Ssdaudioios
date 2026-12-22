# SSDAudioAndroid (USB-C 외장 SSD 자동 재연결 음악 플레이어)

iOS 버전(`SSDAudioiOS`)과 동등한 기능을 Android 에 맞게 구현한 앱입니다.
Kotlin + Jetpack Compose + Material 3 + Media3(ExoPlayer) 기반이며 `minSdk = 26`, `targetSdk = 35`, `compileSdk = 35` 입니다.

## 주요 기능

### 1. 외장 SSD 연결 (SAF) 및 2TB 대용량 최적화
- `ACTION_OPEN_DOCUMENT_TREE` 로 최초 1회 SSD 음악 루트 폴더를 선택하면 `takePersistableUriPermission` 으로 읽기 권한을 저장합니다.
- 다음 실행부터는 파일 앱을 거치지 않고 저장된 tree URI 로 자동 연결됩니다.
- **캐시 선표시 + 빠른 마운트 감지**: `filesDir/SSDAudioIndex/library_index_v1.json` 캐시가 있으면 SSD 마운트 여부와 상관없이 먼저 화면에 목록을 올립니다. SSD 접근이 아직 안 잡힌 경우 0.5초 간격으로 최대 10회(약 5초) 빠르게 마운트를 감지해 연결되는 즉시 재생 가능 상태로 전환합니다. (`SSD 이름 연결됨 · N곡 (캐시)`)
- **전체 스캔/증분 재스캔**: 전체 스캔은 ① 캐시가 없을 때 ② `폴더 연결`로 새 폴더를 골랐을 때만 실행됩니다. 상단 `재스캔`은 캐시에 저장된 폴더별 수정 시각(`folderMtimes`)을 비교해 **수정 시각이 같은 폴더는 캐시된 곡 목록을 그대로 재사용**하고 바뀐/새 폴더만 다시 읽으며 삭제된 폴더는 자동 정리하는 증분 재스캔을 합니다 (`N곡 재스캔 완료 (재스캔 M폴더 · 재사용 K폴더)`).
- **대용량 셔플/전체 재생 멈춤 방지**: ExoPlayer(MediaController)에는 **현재 곡 1개만** `setMediaItems` 로 넘기고, 다음 곡 전환은 `STATE_ENDED`·수동 다음/이전·오류 스킵 때 직접 계산해 1곡씩 교체합니다. `PlaybackQueue` 는 목록을 복사하지 않고 참조만 보관하며 게으른 Fisher–Yates 순열로 셔플을 O(1) 에 시작합니다(10만 곡: 셔플 시작 <1ms, `playNext` 1,000회 ~1.6ms). 재생 오류(`onPlayerError`)가 나면 경로·사유를 기록하고 다음 곡으로 자동 스킵하며 연속 실패 8곡에서 멈춥니다.
- 스캔은 `DocumentsContract.buildChildDocumentsUriUsingTree` 로 폴더별 자식을 직접 조회하는 빠른 백그라운드 스캔입니다.
  - 지원 오디오: `mp3`, `m4a`, `wav`, `flac`, `aac`, `ogg`, `opus` (ExoPlayer 기본 디코더 기준)
  - 같은 폴더의 동일 파일명 `.lrc` 우선 매칭, 없으면 다른 폴더의 동일 base 이름 `.lrc` 로 폴백
  - 스캔 중 0.5초 간격으로 `N곡 발견` 진행 표시, 숨김 파일 제외
  - **불량 파일 스킵**: 0바이트(빈) 파일·접근 불가(권한 오류)·순환 참조 폴더가 나와도 스캔을 중단하지 않고 건너뛰며 `(상대 경로, 사유)`를 `skippedFiles` 에 기록합니다. 상태 메시지에 `· 불량 N건 스킵` 이 표시되고 상단 `불량 N` 배지를 누르면 경로·사유 목록 시트가 열립니다(항목/전체 경로 복사 지원).
  - **가수(아티스트) 인덱스**: 파일명 `가수 - 제목.ext` 이면 가수를 1차 추론하고, 가수가 없는 곡만 백그라운드 저우선순위로 `MediaMetadataRetriever`(Artist/AlbumArtist) 태그를 배치 단위로 읽어 `artist` 를 채우고 주기적으로 `library_index_v1.json` 캐시에 저장합니다(기존 캐시 JSON과 하위 호환).

### 2. 백그라운드 재생 & 잠금화면 컨트롤
- `androidx.media3:media3-exoplayer` + `media3-session` (`MediaSessionService` / `PlaybackService`) 사용
- 화면이 꺼지거나 다른 앱을 사용해도 재생이 유지되며, 알림창·잠금화면·블루투스 이어폰의 재생/일시정지/이전/다음 컨트롤이 동작합니다.
- 오디오 포커스 처리, 헤드폰 연결 해제 시 자동 일시정지(`setHandleAudioBecomingNoisy`), 재생 중 절전 방지(`WAKE_MODE_LOCAL`) 포함

### 3. 3개 탭 UI + 미니 플레이어 (Jetpack Compose, 다크 테마)
- **상단 바**: `SSD Audio` 제목, 상태 메시지, `불량 N` 배지(불량 파일 있을 때), `재연결`, `재스캔`, `폴더 연결` 버튼
- **폴더 탭**
  - 디바운스(250ms) 백그라운드 검색: 결과는 **① 가수(아티스트) → ② 매칭 폴더 → ③ 곡 제목** 순서로 표시됩니다. 곡 검색은 곡 제목(`track.title`)에만 반영하며(폴더·아티스트명만 맞는 곡은 곡 섹션에 섞이지 않음), 가석는 가수 섹션(탭하면 가수 전체 곡 화면), 폴더는 폴더 섹션(탭하면 해당 폴더 상세)에서 바로 들어갑니다.
  - `가수별로 보기`: 전체 가수 목록과 가수별 전체 곡 화면(전체/셔플 재생, 곡 목록 재생·즐겨찾기·플레이리스트 담기)
  - `전체 재생` / `셔플 재생` 버튼
  - 계층형 폴더 탐색(폴더 상세에서도 하위 포함 전체/셔플 재생), `직속 N곡 · 하위 포함 M곡` 표시
  - 곡 행: `LRC` 뱃지, 가수명, 즐겨찾기 하트, `+` 플레이리스트 담기
- **가사 탭**
  - 상단 앨범 커버 썸네일 + 곡 정보 헤더, UTF-8 `.lrc` 파서(CP949/EUC-KR 자동 폴백, 다중 타임스탬프, `[offset:ms]` 지원)
  - `-0.5s` / `+0.5s` 싱크 조절(곡별 저장, 0.1초 단위)
  - 가사 터치 시 해당 구간으로 시크, 활성 가사 자동 스크롤
- **보관함 탭**
  - 즐겨찾기 목록(`전체/셔플 재생`)
  - 플레이리스트 CRUD: `+ 새 목록`, 상세에서 이름 변경, **편집 모드 없이 `≡` 핸들을 끌어 바로 순서 변경** 및 원터치 위/아래(`▲`/`▼`) 이동, 곡 삭제, `전체/셔플 재생`
  - 곡 담기 바텀시트에서 바로 새 플레이리스트를 만들며 담기 가능
- **하단 미니 플레이어**: 앨범 커버 썸네일(없으면 음표 아이콘), 시크바, 시간 표시, 곡 제목/가수(또는 폴더), 이전·재생/일시정지·다음·셔플 토글·반복 모드(`끔/전체/한곡`). 앨범커버·제목 영역을 탭하면 **풀스크린 플레이어**가 열립니다(큰 앨범커버, 제목·가수·폴더, 시크바·시간, 큰 셔플·이전·재생/일시정지·다음·반복 버튼, ♥ 즐겨찾기·+ 플레이리스트 담기·가사 보기 미리보기).
  - 블루투스 이어버드/헤드셋·잠금화면의 다음/이전 곡 버튼은 `PlaybackService` 의 `ForwardingPlayer`가 명령을 항상 노출하고 `PlaybackCommandBridge`를 통해 ViewModel의 큐 이동(`playNext`/`playPrevious`)으로 연결됩니다.
  - 불량 파일이 1건 이상 발견되면 상단 바 아래 눈에 띄는 배너 `불량 파일 N건을 건너뛰었습니다` + `경로 확인` 버튼이 나타납니다(새 불량 건이 생기면 다시 표시).
  - 앨범 커버는 **현재 재생 중인 곡 1곡만** `Dispatchers.IO` 에서 백그라운드 추출하며, MediaItem `artworkData` 로도 넣어 알림창/잠금화면/제어센터에 표시합니다. 인덱스 JSON 캐시에는 이미지 데이터를 저장하지 않습니다.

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
        │   │   │   ├── ScanBuilder.kt / IndexCacheCodec.kt / ArtistIndex.kt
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
            ├── ArtistAndCacheTest.kt      # 가수 추론·그룹핑·이름 검색, 캐시 하위 호환, 증분 스캔, 불량 파일 스킵
            ├── PlaybackQueuePerfTest.kt   # 10만 곡 셔플/전체재생/연속 playNext 성능 상한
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
- 셔플 재생은 게으른 Fisher–Yates 순열로 같은 곡이 중복 재생되지 않도록 하며, 재생 중 셔플을 켜거나 끄면 현재 곡을 유지한 채 순서만 바꿉니다.
- `library_index_v1.json` 캐시에는 SAF 문서를 다시 열기 위한 `docId`/`lrcDocId`, 가수(`artist`/`artistChecked`), 불량 파일 목록(`skippedFiles`), 폴더별 수정 시각(`folderMtimes`)이 저장됩니다. (앨범 커버 이미지 데이터는 저장하지 않습니다)

## v4 추가 기능 (Hi-Fi 오디오 기기 스타일 UI 포함)
- **SSD 보관함 동기화 (`SSDAudio_library.json`)**: SSD 루트에 iOS 와 100% 호환되는 공통 JSON(`version`, `updatedAt`, `favorites`, `playlists`)을 읽고 씁니다. 보관함 상단 `SSD 동기화` 카드(`SSD에 저장`/`SSD에서 불러오기`, 최근 동기화 시각)와 SSD 연결/스캔 완료 시 자동 합집합 병합, 변경 시 0.4초 디바운스 자동 저장을 지원하며 읽기 전용 SSD 는 안내 문구만 표시하고 건너뜁니다. (`SafLibrary.readRootTextFile`/`writeRootTextFile`, `core/LibrarySync.kt`)
- **음량 평준화 · 크로스페이드**: ExoPlayer 의 `audioSessionId` 에 `LoudnessEnhancer` 를 연결하는 음량 평준화(미지원 기기는 예외를 무시하고 폴백)와 끔/2/4/6초 크로스페이드(곡 끝 페이드아웃 → 다음 곡 페이드인, 수동 전환은 즉시)를 보관함·풀스크린 플레이어에서 조절합니다. (`PlaybackFxBridge.kt`, `PlaybackService.kt`, `core/Crossfade.kt`)
- **라이브러리 정리 도우미**: `core/LibraryAnalyzer.kt` 가 `Dispatchers.Default` 에서 O(N) 한 번의 순회로 중복 의심 곡 그룹(상위 100개 표시 + 전체 건수)과 가사/아티스트 없는 곡·불량 파일 통계를 계산합니다. 보관함 상단 `라이브러리 정리 도우미`에서 확인하고 그룹을 펼쳐 폴더 경로·확장자 확인 및 바로 재생할 수 있습니다.
- **드라이브 모드 + 스마트 믹스**: 상단 바·풀스크린 플레이어의 🚗 버튼으로 초대형 버튼·큰 가사 1~2줄·셔플/반복 토글 화면을 열고 `FLAG_KEEP_SCREEN_ON` 으로 화면 꺼짐을 방지합니다. 폴더 탭 `스마트 믹스` 칩으로 무손실(FLAC/WAV)·가사 있는 곡·아티스트 있는 곡·MP3/FLAC/M4A 조건 전체/셔플 재생을 지원합니다. (`ui/Features.kt`, `core/SmartMix.kt`)
- **Hi-Fi 테마**: 딥 매트 차콜·건메탈·브러시드 다크 그레이·메탈릭 보더·샴페인 골드 팔레트를 `ui/Theme.kt` 에 정의해 상단 바·탭·미니플레이어·풀스크린 플레이어(골드 베젤 앨범 커버, 오디오 포맷 뱃지, 골드 시크바·재생 버튼 링)·드라이브 모드에 적용했습니다.

## v5 추가 기능 (SSD 공용 라이브러리 인덱스)
- **SSD 공용 라이브러리 인덱스 (`SSDAudio_index.json`)**: SSD 루트에 전체 곡 목록(`version`, `updatedAt`, `tracks[{id, name, title, artist, ext, folderPath, hasLrc, lrcPath}]`, `skippedFiles`, `folderMtimes` 초 단위)을 iOS 와 100% 호환되는 공통 JSON으로 저장합니다. (`core/SsdIndex.kt`)
- **자동·수동 저장**: 전체 스캔·증분 스캔이 끝나면 로컬 캐시(`library_index_v1.json`)와 함께 백그라운드로 SSD 루트에 `SSDAudio_index.json`을 씁니다(`SafLibrary.writeRootTextFile`, 쓰기 권한 없음·읽기 전용은 예외 없이 스킵). 보관함 상단 `SSD 동기화` 카드에는 인덱스 곡 수·마지막 저장 시각·안내와 `인덱스 SSD 저장` 버튼을 추가했습니다.
- **인덱스에서 복원 시 안전 폴백**: 로컬 캐시가 없고 SSD 루트에 `SSDAudio_index.json`이 있으면 폴더를 재귀 탐색하지 않고 인덱스만 읽어 라이브러리를 바로 띄웁니다(상태 `SSD 인덱스(N곡) 불러옴 — 스캔 생략`). SAF 문서 URI(`docId`)는 인덱스에 없으므로 재생·가사 로드 시점에 상대 경로로 `DocumentFile` URI 를 찾아 캐싱합니다(`SafLibrary.resolveDocumentId`/`documentUriString`, 곡별 `TrackItem.lrcRelPath`).

## v10 추가 기능 (초성 검색 · 하이파이 EQ · 블루투스/Auto · 취침 타이머 · 숨은 폴더)
- **초성 검색**: `core/KoreanChoseong.kt` 가 한글 음절에서 초성(ㄱㄲㄴㄷ…ㅎ)을 뽑고, 검색어가 초성으로만 이뤄져 있으면(예: `ㅇㅇ` → 아이유, `ㄱㄱ` → 김광석) 가수명·폴더명·곡 제목의 초성으로 매칭합니다. 일반/혼합 검색어(`IU`, `아이ㅇ`, `BTS 1`)는 기존 부분 문자열 검색을 그대로 유지합니다. `LibrarySearch`·`ArtistIndex.searchArtists`·`FolderTree.searchFolders/searchTracks` 에 통합했습니다.
- **하이파이 EQ & 프리셋**: `PlaybackService` 가 ExoPlayer `audioSessionId` 에 `android.media.audiofx.Equalizer` 를 연결하고, 5밴드(60Hz·230Hz·910Hz·3.6kHz·14kHz, -12~+12dB) 설정을 기기 밴드 수/범위로 매핑합니다(`core/EqPresets.kt`). 프리셋은 **Flat · 보컬 · 베이스 · 차량용(K8) · 재즈 · 락 · 사용자 커스텀**이며 `SharedPreferences` 에 저장·복원합니다. 상단 `⋮` 메뉴 또는 풀스크린 플레이어의 `🎛` 버튼으로 골드 메탈 세로 슬라이더 다이얼로그(`ui/V10Dialogs.kt`)를 엽니다. 기기 미지원·세션 미생성·예외는 모두 격리해 앱이 종료되지 않습니다.
- **블루투스 자동 이어 듣기 + Android Auto**: `player/BluetoothAutoResumeMonitor.kt` 가 `AudioDeviceCallback`(권한 불필요)과 `BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED`(권한 있을 때만)로 블루투스 오디오 연결을 감지하고, 토글(기본 ON, `⋮` 메뉴·재생 설정에서 변경)이 켜져 있으면 마지막 곡/위치(2초 간격으로 저장)에서 **2.5초 볼륨 페이드인**으로 이어 재생합니다. `PlaybackService` 를 `MediaLibraryService` 로 확장해 Android Auto 에서 **가수 · 즐겨찾기 · 플레이리스트 · 곡 검색/재생**을 브라우징할 수 있으며(`player/LibraryBridge.kt`, `res/xml/automotive_app_desc.xml`, 매니페스트 `com.google.android.gms.car.application` 메타데이터), `BLUETOOTH_CONNECT` 권한이 없어도 크래시 나지 않습니다.
- **취침 타이머 (페이드아웃)**: `⋮` 메뉴·풀스크린 플레이어 `🌙` 버튼에서 **15·30·45·60분 · 현재 곡 끝 · 해제**를 고르고 남은 시간을 카운트다운합니다. 종료 전 마지막 10초 동안 볼륨을 서서히 페이드아웃한 뒤 일시정지하고 원래 볼륨으로 복원합니다(`core/SleepTimer.kt`, `ui/V10Dialogs.kt`).
- **오늘의 숨은 폴더 (안 들어본 폴더 랜덤 추천)**: 폴더 탭 상단 SSD 요약 바 아래 `🎲 숨은 폴더` 카드가 폴더별 재생 기록(`core/FolderPlayStats.kt`, JSON 으로 `SharedPreferences` 저장)을 바탕으로 아직 재생 기록이 없는 폴더(모두 들었으면 가장 오래된 폴더) 하나를 랜덤으로 뽑아 해당 폴더로 이동합니다.
