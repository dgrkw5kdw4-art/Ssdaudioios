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
