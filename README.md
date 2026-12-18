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

## 참고
- 무료 Apple 계정으로 직접 설치 시 7일마다 재서명이 필요하며, 유료 Apple Developer 계정($99/년)은 1년간 유지됩니다.
- `AVAudioPlayer`는 iOS 기본 포맷(MP3, M4A, AAC, WAV, ALAC, AIFF, FLAC)을 하드웨어 디코딩으로 재생합니다.
