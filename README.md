# SSDAudioiOS (USB-C 외장 SSD 자동 재연결 음악 플레이어)

## 포함된 파일
- `SSDAudioApp.swift`: 앱 진입점 및 `AVAudioSession(.playback)` 백그라운드 재생 설정
- `Models.swift`: 곡, 폴더 트리, LRC 가사, 플레이리스트 데이터 모델
- `BookmarkManager.swift`: `Security-Scoped Bookmark` 저장·복원 및 최초 1회 폴더 선택기(`UIDocumentPickerViewController`)
- `LrcParser.swift`: UTF-8 / EUC-KR(CP949) 자동 지원 `.lrc` 싱크 파서 (`[offset:ms]` 및 다중 타임스탬프 지원)
- `AudioPlayerStore.swift`: 재귀 폴더 스캔, 자동 LRC 매칭, `AVAudioPlayer`, 잠금 화면 제어(`MPNowPlayingInfoCenter`), 즐겨찾기·플레이리스트 영구 저장
- `ContentView.swift`: 폴더 탐색, 싱크 가사 탭(탭하여 이동 · ±0.5s 미세 조절), 보관함, 미니 플레이어 UI

## Xcode 설정 방법
1. Xcode에서 **File → New → Project → iOS App (SwiftUI)** 선택 (`Deployment Target: iOS 16.0 이상`).
2. 프로젝트에 위 `.swift` 6개 파일을 드래그해서 추가합니다. (기존 `ContentView.swift` / `*App.swift`는 교체)
3. **Signing & Capabilities** 탭에서:
   - **+ Capability → Background Modes** 추가 후 **`Audio, AirPlay, and Picture in Picture`** 체크
4. `Info.plist`에 아래 항목을 추가하면 '파일' 앱과 연동 및 파일 접근이 원활합니다.
   - `Supports opening documents in place` (`LSSupportsOpeningDocumentsInPlace`) = `YES`
   - `Application supports iTunes file sharing` (`UIFileSharingEnabled`) = `YES`
5. 실제 iPhone을 Mac에 연결하고 **Run(⌘R)**으로 설치합니다.

## 사용 흐름
1. 외장 SSD(exFAT/FAT32 권장)를 iPhone에 연결하고 앱을 엽니다.
2. 오른쪽 위 **폴더 연결** 버튼으로 최초 1회만 SSD 음악 루트 폴더를 선택합니다.
3. 이후에는 SSD를 꽂고 앱을 열면 **파일 앱을 거치지 않고 자동으로 폴더·음원·LRC·즐겨찾기·플레이리스트가 복원**됩니다.
4. 곡을 SSD에 **추가하거나 삭제했을 때만** 상단 바의 **재스캔** 버튼을 한 번 눌러 주세요(평소 연결은 캐시만 사용하므로 SSD를 읽지 않습니다).

## 연결이 멈추지 않게 하는 장치
- **캐시 선표시 + 빠른 마운트 감지**: 앱 시작·**재연결** 시 저장된 인덱스 캐시가 있으면 SSD 마운트 여부와 상관없이 먼저 화면에 목록을 올립니다. SSD 접근이 아직 안 잡힌 경우에는 0.5초 간격으로 최대 10회(약 5초) 빠르게 연결을 감지해 마운트되는 즉시 재생 가능 상태로 전환합니다. 상태 표시는 `SSD 이름 연결됨 · N곡 (캐시)` 입니다.
- **수동 재스캔 + 증분 재스캔**: 전체 스캔은 ① 캐시가 아예 없을 때 ② **폴더 연결**로 새 폴더를 골랐을 때만 실행됩니다. 상단 바 **재스캔**은 인덱스 캐시에 저장된 폴더별 수정 시각(`folderMtimes`)을 비교해 수정 시각이 같은 폴더는 캐시를 그대로 재사용하고 바뀐/새 폴더만 다시 읽으며 삭제된 폴더는 자동 정리합니다.
- **불량 파일 스킵**: 0바이트 파일·접근 불가·심볼릭 링크·정보 조회 실패 파일은 스캔을 중단하지 않고 건너뛰며 `(상대 경로, 사유)`를 `불량 N` 목록에 기록합니다.
- **재생 로딩 백그라운드 처리**: `.lrc` 파싱과 `AVAudioPlayer` 생성·`prepareToPlay()`를 `Task.detached(priority: .userInitiated)`에서 수행해, 외장 SSD 절전 해제나 대용량 FLAC/WAV 로딩 중에도 메인 스레드(UI)가 멈추지 않습니다. 곡을 연달아 탭하면 이전 로딩이 늦게 끝나도 `playGeneration` 토큰으로 최신 곡만 재생됩니다.

## 가수 검색·폴더 검색·앨범 커버·불량 파일 안내
- **가수(아티스트) 검색/모아보기**: `TrackItem.artist` 를 추가하고 파일명 `가수 - 제목.ext` 에서 가수를 1차 추론합니다. 가수가 없는 곡만 백그라운드 저우선순위로 `AVURLAsset` 태그(Artist/AlbumArtist)를 배치 단위로 읽어 `artist` 를 채우고 주기적으로 `library_index_v1.json` 에 저장합니다(기존 캐시 JSON과 하위 호환). 검색 결과에 **폴더 (N개)·가수 (N명)·곡** 섹션이 함께 나오고, 가수를 탭하면 가수 전체 곡 화면(전체/셔플 재생·즐겨찾기·플레이리스트 담기)으로 이동합니다. `폴더` 탭의 `가수별로 보기` 로 전체 가수 목록도 볼 수 있습니다.
- **앨범 커버**: 곡을 재생할 때 **현재 곡 1곡만** 백그라운드로 `.commonKeyArtwork` 를 추출해 미니 플레이어 왼쪽·가사 탭 상단 헤더에 둥근 썸네일로 보여 주고, 잠금화면/제어센터(`MPNowPlayingInfoPropertyArtwork`)에도 반영합니다. 캐시 JSON 에는 이미지 데이터를 저장하지 않습니다.
- **불량 파일 스캔 스킵 & 경로 안내**: 스캔 시 0바이트 파일·접근 불가·심볼릭 링크·정보 조회 실패 파일은 건너뛰고 `(상대 경로, 사유)`를 기록합니다. 상태 메시지에 `· 불량 N건 스킵` 이 표시되고 상단 `불량 N` 배지를 누르면 경로·사유 목록 시트가 열립니다(항목/전체 경로 복사). 태그 인덱싱 실패(`메타데이터 손상`)와 재생 실패(`재생 실패`)도 같은 목록에 기록하며, 재생 실패 시 다음 곡으로 자동 스킵합니다(연속 실패 8곡 상한).
- **플레이리스트 순서 변경**: 별도 편집 모드 없이 `≡` 핸들을 길게 눌러 끌어다 놓거나(드래그, `.draggable`/`.dropDestination`), 곡 행의 ▲ ▼ 버튼으로 바로 순서를 바꿉니다(스와이프 삭제 유지).
- **풀스크린 플레이어**: 미니 플레이어의 앨범커버·제목 영역을 탭하면 `FullPlayerView`(fullScreenCover)가 열립니다. 큰 앨범커버(없으면 음표), 제목·가수·폴더, 시크바·현재/전체 시간, 큰 셔플·이전·재생/일시정지·다음·반복 버튼, ♥ 즐겨찾기·+ 플레이리스트 담기·가사 보기(현재 가사 미리보기, 줄 탭 시크)를 제공합니다.
- **검색 결과 순서/기준**: 검색 결과는 **① 가수 → ② 매칭 폴더 → ③ 곡 제목** 순서입니다. 곡 검색(`searchTracks`)은 `track.title`에만 반영해 폴더·아티스트명만 맞는 곡은 곡 섹션에 섞이지 않습니다.
- **블루투스 이어버드 제어**: `setupRemoteCommands()`에서 `nextTrackCommand`·`previousTrackCommand`·`playCommand`·`pauseCommand`·`togglePlayPauseCommand`·`changePlaybackPositionCommand`를 항상 `isEnabled = true`로 두고 호출 시 `.success`를 반환합니다.
- **불량 파일 공지**: 불량 파일이 1건 이상이면 상단 바 아래 배너 `불량 파일 N건을 건너뛰었습니다` + `경로 확인` 버튼이 눈에 띄게 나타납니다(건수가 새로 바뀌면 다시 표시).

## 대용량(2TB) 라이브러리 최적화
- **로컬 인덱스 캐시**: 스캔 결과의 가벼운 메타데이터(`id`, `name`, `title`, `folderPath`, `ext`, `lrcRelPath`)를 `Application Support/SSDAudioIndex/library_index_v1.json`에 저장합니다. 재실행 시 캐시를 즉시 복원해 바로 재생할 수 있고, SSD 재스캔은 사용자가 필요할 때만 실행합니다(스캔 중 0.5초 간격으로 발견 곡 수 표시).
- **O(1) 조회 인덱스**: `tracksById` / `tracksByFolder` 딕셔너리로 다음/이전 곡 이동과 폴더 열기가 전체 배열을 선형 탐색하지 않습니다. 폴더 트리는 고유 폴더 경로 기준 참조 빌더로 O(N)에 가깝게 생성하며, 각 노드에 직속 곡 수(`directTrackCount`)와 하위 포함 총 곡 수(`trackCount`)를 표시합니다.
- **대용량 UI**: 첫 화면은 `폴더 구조`와 `루트 직속 곡`만 표시하고, 상단 검색창에서 제목·가수·폴더명으로 검색합니다(곡 최대 200곡, 폴더/가수 최대 50개 + 안내 문구). 폴더를 열면 하위 폴더와 해당 폴더 직속 곡만 바로 보여줍니다.
- **전체 셔플/전체 재생 멈춤 방지**: 재생 큐는 곡 id 배열을 복사하거나 인덱스 사전을 만들지 않고 `tracks` 를 그대로 참조합니다(`.library` 소스). `shufflePlay`/`playAll` 은 O(1) 로 시작하고(10만 곡: 셔플 시작 0.1ms, `playNext` 200회 3ms), 셔플 다음 곡도 `Int.random` O(1) 인덱스 접근입니다. 스캔·캐시 복원 인덱스 생성은 백그라운드에서 끝내 메인 스레드에는 한 번에 적용합니다.

## 참고
- 무료 Apple 계정으로 직접 설치 시 7일마다 재서명이 필요하며, 유료 Apple Developer 계정($99/년)은 1년간 유지됩니다.
- `AVAudioPlayer`는 iOS 기본 포맷(MP3, M4A, AAC, WAV, ALAC, AIFF, FLAC)을 하드웨어 디코딩으로 재생합니다.

## v4 추가 기능 (Hi-Fi 오디오 기기 스타일 UI 포함)
- **SSD 보관함 동기화 (`SSDAudio_library.json`)**: SSD 루트에 플레이리스트·즐겨찾기를 공통 JSON(`version`, `updatedAt`, `favorites`, `playlists[{id,name,trackIds}]`)으로 저장해 아이폰·안드로이드가 같은 파일을 공유합니다. 보관함 상단의 `SSD 동기화` 카드에서 `SSD에 저장`/`SSD에서 불러오기`와 최근 동기화 시각을 확인할 수 있고, SSD 연결/스캔 완료 시 SSD 파일이 로컬보다 최신이거나 로컬이 비어 있으면 자동으로 합집합 병합합니다. 즐겨찾기·플레이리스트를 바꾸면 SSD가 연결된 동안 백그라운드에서 자동 저장하며, 읽기 전용 SSD 는 조용히 건너뛰고 안내 문구를 표시합니다.
- **음량 평준화 · 크로스페이드**: `음량 평준화` 토글(안정화 기본 볼륨 0.90)과 `크로스페이드` (끔/2/4/6초)를 보관함·풀스크린 플레이어에서 바로 조절합니다. 크로스페이드가 켜져 있으면 곡 끝 N초 전부터 부드럽게 페이드아웃하고 다음 곡은 페이드인하며, 수동 다음/이전 곡은 즉시 전환합니다. 설정은 UserDefaults 에 저장됩니다.
- **라이브러리 정리 도우미**: 백그라운드 O(N) 분석으로 제목을 정규화(소문자·공백/특수문자 제거)한 중복 의심 곡 그룹(상위 100개 표시 + 전체 그룹/곡 수)과 가사(.lrc) 없는 곡·아티스트 정보 없는 곡·불량 스킵 파일 통계를 보여 줍니다. 그룹을 누르면 각 파일의 폴더 경로·확장자를 확인하고 바로 재생할 수 있습니다.
- **드라이브 모드 + 스마트 믹스**: 상단 바·풀스크린 플레이어의 🚗 버튼으로 운전 중 초대형 `이전 / 재생·일시정지 / 다음` 버튼, 큰 제목·가수·현재 가사 1~2줄, 셔플·반복 토글을 제공하는 전용 화면을 열며 화면 꺼짐을 방지합니다(`isIdleTimerDisabled`, 닫으면 원복). 폴더 탭 상단 `스마트 믹스`에서 `무손실(FLAC/WAV)` · `가사 있는 곡` · `아티스트 있는 곡` · `MP3`/`FLAC`/`M4A` 조건으로 전체 재생·셔플 재생을 할 수 있습니다.
- **Hi-Fi 오디오 기기 스타일**: 딥 매트 차콜(#121214) · 건메탈(#1A1B1E) · 브러시드 다크 그레이(#222328) · 메탈릭 보더(#33353C) · 샴페인 골드(#D4AF37/#C9A96E) · 아이보리 텍스트(#F2EFE9)로 전체 UI를 통일했습니다. 풀스크린 플레이어에는 골드 베젤 앨범 커버 프레임, 오디오 포맷 뱃지(FLAC/WAV/MP3/M4A + HI-RES/무손실), 골드 시크바·재생 버튼 링을 적용했습니다.

## v5 추가 기능 (SSD 공용 라이브러리 인덱스)
- **SSD 공용 라이브러리 인덱스 (`SSDAudio_index.json`)**: SSD 루트에 전체 곡 목록(`version`, `updatedAt`, `tracks[{id, name, title, artist, ext, folderPath, hasLrc, lrcPath}]`, `skippedFiles`, `folderMtimes`)을 공통 JSON으로 저장해 아이폰·안드로이드가 같은 파일을 공유합니다. 모든 경로는 SSD 루트 기준 상대 경로입니다. (`Sources/SSDIndexSync.swift`, Android `core/SsdIndex.kt`)
- **아이폰: 폴더 스캔 생략**: `connectAndScan`/`restoreSavedSSD`(그리고 새 폴더 연결)는 재귀 폴더 스캔에 들어가기 전에 SSD 루트의 `SSDAudio_index.json`을 먼저 확인해, 있으면 인덱스 파일 1개만 디코딩해 `tracks`·`folderTree`·`artists`·로컬 캐시를 즉시 구성합니다. 각 곡 URL 은 `rootURL.appendingPathComponent(track.id)` 로 바로 만들어 재생·가사·앨범커버가 그대로 동작하고, 상태 메시지에 `SSD 인덱스(N곡) 불러옴 — 스캔 생략` 이 표시됩니다. 실제 폴더 스캔은 상단 바·보관함 카드의 **전체 재스캔**을 눌렀을 때만 수행하며, 스캔 완료 시 SSD가 쓰기 가능하면 `SSDAudio_index.json`도 갱신합니다.
- **보관함 `SSD 동기화` 카드**: `인덱스 SSD 저장` / `SSD 인덱스 불러오기` / `전체 재스캔` 버튼과 인덱스 곡 수·시각·안내 문구를 추가했습니다. 읽기 전용 SSD 는 예외 없이 건너뛰고 안내만 표시합니다.
- **Android**: 전체/증분 스캔 완료 시 로컬 캐시와 함께 SSD 루트에 `SSDAudio_index.json`을 백그라운드로 저장하고, 카드의 `인덱스 SSD 저장` 버튼으로 수동 저장할 수 있습니다. 로컬 캐시가 없고 SSD 인덱스가 있으면 인덱스만 읽어 바로 복원하며, 재생 시점에 상대 경로로 `DocumentFile` URI 를 찾아 캐싱하는 안전 폴백(`SafLibrary.resolveDocumentId`)을 사용합니다.
