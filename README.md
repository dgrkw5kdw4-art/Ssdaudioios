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
- **캐시 우선 연결**: 실행·재연결 시에는 저장된 인덱스 캐시만 백그라운드에서 읽어 목록·폴더 트리를 즉시 복원합니다. 자동 전체 스캔을 하지 않으므로 2TB SSD에서도 연결 직후 SSD I/O 부하가 0에 가깝고 UI가 멈추지 않습니다. 상태 표시는 `SSD 이름 연결됨 · N곡 (캐시)` 입니다.
- **수동 재스캔 분리**: 전체 스캔(`scanFolder`)은 ① 캐시가 아예 없을 때 ② **폴더 연결**로 새 폴더를 골랐을 때 ③ 상단 바 **재스캔** 버튼을 눌렀을 때만 실행됩니다.
- **마운트 지연 대비 1회 자동 재시도**: 앱 시작 시 SSD가 아직 마운트 중이라 접근에 실패하면 2초 뒤 자동으로 한 번만 다시 연결을 시도합니다(무한 재시도 없음).
- **재생 로딩 백그라운드 처리**: `.lrc` 파싱과 `AVAudioPlayer` 생성·`prepareToPlay()`를 `Task.detached(priority: .userInitiated)`에서 수행해, 외장 SSD 절전 해제나 대용량 FLAC/WAV 로딩 중에도 메인 스레드(UI)가 멈추지 않습니다. 곡을 연달아 탭하면 이전 로딩이 늦게 끝나도 `playGeneration` 토큰으로 최신 곡만 재생됩니다.

## 대용량(2TB) 라이브러리 최적화
- **로컬 인덱스 캐시**: 스캔 결과의 가벼운 메타데이터(`id`, `name`, `title`, `folderPath`, `ext`, `lrcRelPath`)를 `Application Support/SSDAudioIndex/library_index_v1.json`에 저장합니다. 재실행 시 캐시를 즉시 복원해 바로 재생할 수 있고, SSD 재스캔은 사용자가 필요할 때만 실행합니다(스캔 중 0.5초 간격으로 발견 곡 수 표시).
- **O(1) 조회 인덱스**: `tracksById` / `tracksByFolder` 딕셔너리로 다음/이전 곡 이동과 폴더 열기가 전체 배열을 선형 탐색하지 않습니다. 폴더 트리는 고유 폴더 경로 기준 참조 빌더로 O(N)에 가깝게 생성하며, 각 노드에 직속 곡 수(`directTrackCount`)와 하위 포함 총 곡 수(`trackCount`)를 표시합니다.
- **대용량 UI**: 첫 화면은 `폴더 구조`와 `루트 직속 곡`만 표시하고, 상단 검색창에서 제목·폴더명으로 검색합니다(최대 200곡 표시 + 안내 문구). 폴더를 열면 하위 폴더와 해당 폴더 직속 곡만 바로 보여줍니다.

## 참고
- 무료 Apple 계정으로 직접 설치 시 7일마다 재서명이 필요하며, 유료 Apple Developer 계정($99/년)은 1년간 유지됩니다.
- `AVAudioPlayer`는 iOS 기본 포맷(MP3, M4A, AAC, WAV, ALAC, AIFF, FLAC)을 하드웨어 디코딩으로 재생합니다.
